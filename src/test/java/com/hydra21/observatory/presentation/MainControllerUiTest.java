package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.application.ObservationHistoryService;
import com.hydra21.observatory.application.SpectrumComparisonService;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.AnalysisPackageTestSupport;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
import com.hydra21.observatory.infrastructure.LocalArtifactStore;
import com.hydra21.observatory.infrastructure.ObservatoryStorageConfig;
import com.hydra21.observatory.infrastructure.SqliteCatalogRepository;
import com.hydra21.observatory.infrastructure.SqliteConnectionFactory;
import com.hydra21.observatory.infrastructure.SqliteSchemaMigrator;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes reais da interface JavaFX (FXML + MainController) executados quando há ambiente gráfico (ex.: DISPLAY/Xvfb).
 */
class MainControllerUiTest {

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);
    private static boolean displayAvailable;

    private Stage stage;
    private MainController controller;

    @BeforeAll
    static void initJavaFxToolkit() throws Exception {
        String display = System.getenv("DISPLAY");
        String wayland = System.getenv("WAYLAND_DISPLAY");
        displayAvailable = (display != null && !display.isBlank()) || (wayland != null && !wayland.isBlank());
        if (!displayAvailable) {
            return;
        }
        if (TOOLKIT_STARTED.compareAndSet(false, true)) {
            CountDownLatch latch = new CountDownLatch(1);
            try {
                Platform.startup(latch::countDown);
            } catch (IllegalStateException alreadyStarted) {
                latch.countDown();
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS), "Timeout ao iniciar JavaFX toolkit");
            Platform.setImplicitExit(false);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        Assumptions.assumeTrue(displayAvailable, "Ambiente sem DISPLAY/WAYLAND_DISPLAY — teste de GUI ignorado.");

        runOnFxThreadAndWait(() -> {
            URL fxmlUrl = ObservatoryApp.class.getResource("/com/hydra21/observatory/presentation/main-view.fxml");
            assertNotNull(fxmlUrl);
            FXMLLoader loader = new FXMLLoader(fxmlUrl);
            Parent root = loader.load();
            controller = loader.getController();
            controller.setLoadSpectrumUseCase(new LoadSpectrumUseCase(new JsonSpectrumRepository()));
            controller.setLoadAnalysisPackageUseCase(new LoadAnalysisPackageUseCase(new AnalysisPackageReader()));

            stage = new Stage();
            stage.setScene(new Scene(root, 1280, 780));
            stage.show();
        });
    }

    @AfterEach
    void tearDown() throws Exception {
        if (!displayAvailable || controller == null) {
            return;
        }
        runOnFxThreadAndWait(() -> {
            controller.shutdown();
            if (stage != null) {
                stage.close();
            }
        });
    }

    @Test
    void shouldOpenSpectrumViaButtonForCandidateAndNoCandidate() throws Exception {
        Path withCandidate = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        Path withoutCandidate = Path.of("fixtures/synthetic-spectrum-no-candidate.json");

        Button openButton = getField(controller, "openSpectrumButton");
        LineChart<?, ?> chart = getField(controller, "spectrumChart");
        Label sessionLabel = getField(controller, "sessionIdValueLabel");
        Label candidateLabel = getField(controller, "candidateValueLabel");
        Label centerFreqLabel = getField(controller, "centerFrequencyValueLabel");
        Label sourceBadge = getField(controller, "sourceBadgeLabel");

        // 1) Abrir com candidato pelo botão "Abrir espectro"
        runOnFxThreadAndWait(() -> {
            controller.setFilePrompt(window -> Optional.of(withCandidate));
            openButton.fire();
        });
        waitUntil(() -> "SYN-IO001-DEMO-001".equals(readText(sessionLabel)));

        runOnFxThreadAndWait(() -> {
            assertEquals(2, chart.getData().size(), "Deve exibir série do espectro e marcador de candidato");
            assertEquals("SINTÉTICO · DADO SIMULADO", sourceBadge.getText());
            assertTrue(candidateLabel.getText().contains("+12.500 Hz"));
            assertFalse(candidateLabel.getText().toLowerCase().contains("hidrog"));
        });

        // 2) Abrir sem candidato pelo botão "Abrir espectro"
        runOnFxThreadAndWait(() -> {
            controller.setFilePrompt(window -> Optional.of(withoutCandidate));
            openButton.fire();
        });
        waitUntil(() -> "SYN-IO001-NO-CANDIDATE-002".equals(readText(sessionLabel)));

        runOnFxThreadAndWait(() -> {
            assertEquals(1, chart.getData().size(), "Sem candidato deve exibir apenas a série do espectro");
            assertEquals("Sem candidato", candidateLabel.getText());
            assertEquals("Não informada", centerFreqLabel.getText());
        });

        // 3) Abrir arquivo file_iq pelo botão "Abrir espectro"
        Path fileIq = Path.of("fixtures/file-iq-spectrum-sample.json");
        runOnFxThreadAndWait(() -> {
            controller.setFilePrompt(window -> Optional.of(fileIq));
            openButton.fire();
        });
        waitUntil(() -> "FILEIQ-IO001C-SAMPLE-001".equals(readText(sessionLabel)));

        runOnFxThreadAndWait(() -> {
            assertEquals(2, chart.getData().size());
            assertEquals("ARQUIVO I/Q PROCESSADO", sourceBadge.getText());
            assertTrue(candidateLabel.getText().contains("-2.000 Hz"));
            assertEquals("Não informada", centerFreqLabel.getText());
        });
    }

    @Test
    void shouldClearPreviousChartAndMetadataWhenOpeningInvalidFileAfterValid(@TempDir Path tempDir) throws Exception {
        Path valid = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        Path invalid = tempDir.resolve("malformed.json");
        Files.writeString(invalid, "{ \"schema_version\": \"spectrum/v1\", INVALID ");

        Button openButton = getField(controller, "openSpectrumButton");
        LineChart<?, ?> chart = getField(controller, "spectrumChart");
        Label sessionLabel = getField(controller, "sessionIdValueLabel");
        Label sourceBadge = getField(controller, "sourceBadgeLabel");
        HBox errorBanner = getField(controller, "errorBanner");
        Label errorMessage = getField(controller, "errorMessageLabel");
        VBox emptyOverlay = getField(controller, "emptyStateOverlay");

        // Carrega válido primeiro
        runOnFxThreadAndWait(() -> {
            controller.setFilePrompt(window -> Optional.of(valid));
            openButton.fire();
        });
        waitUntil(() -> "SYN-IO001-DEMO-001".equals(readText(sessionLabel)));

        // Agora abre inválido pelo botão "Abrir espectro"
        runOnFxThreadAndWait(() -> {
            controller.setFilePrompt(window -> Optional.of(invalid));
            openButton.fire();
        });
        waitUntil(() -> readBoolean(errorBanner::isVisible));

        runOnFxThreadAndWait(() -> {
            assertTrue(chart.getData().isEmpty(), "Gráfico anterior não pode permanecer após erro");
            assertEquals("—", sessionLabel.getText(), "Metadados anteriores devem ser limpos");
            assertEquals("SEM ESPECTRO CARREGADO", sourceBadge.getText());
            assertTrue(emptyOverlay.isVisible());
            assertTrue(errorBanner.isVisible());
            assertTrue(errorMessage.getText().contains("malformed.json"));
            assertFalse(openButton.isDisable());
        });
    }

    @Test
    void shouldNotLeakStaleResultDuringRapidFileSwitching(@TempDir Path tempDir) throws Exception {
        Path firstValid = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        Path secondValid = Path.of("fixtures/synthetic-spectrum-no-candidate.json");
        Path thirdInvalid = tempDir.resolve("bad-version.json");
        Files.writeString(thirdInvalid, """
                {
                  "schema_version": "spectrum/v99",
                  "session_id": "BAD",
                  "source_kind": "synthetic",
                  "sample_rate_hz": 16000.0,
                  "fft_size": 2,
                  "offset_hz": [-100.0, 100.0],
                  "power_db_relative": [0.0, 1.0],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": null
                }
                """);

        JsonSpectrumRepository realRepo = new JsonSpectrumRepository();
        LoadSpectrumUseCase slowFirstUseCase = new LoadSpectrumUseCase(path -> {
            if (path.equals(firstValid)) {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            return realRepo.loadFromFile(path);
        });

        Label sessionLabel = getField(controller, "sessionIdValueLabel");
        LineChart<?, ?> chart = getField(controller, "spectrumChart");
        HBox errorBanner = getField(controller, "errorBanner");

        runOnFxThreadAndWait(() -> {
            controller.setLoadSpectrumUseCase(slowFirstUseCase);
            // Troca rápida: firstValid (lento) -> secondValid (rápido)
            controller.loadSpectrumAsync(firstValid);
            controller.loadSpectrumAsync(secondValid);
        });
        waitUntil(() -> "SYN-IO001-NO-CANDIDATE-002".equals(readText(sessionLabel)));
        Thread.sleep(250); // Garante que nenhum callback atrasado de firstValid sobrescreva secondValid

        runOnFxThreadAndWait(() -> {
            assertEquals("SYN-IO001-NO-CANDIDATE-002", sessionLabel.getText());
            assertEquals(1, chart.getData().size());
            assertFalse(errorBanner.isVisible());
        });

        // Troca rápida terminando em arquivo inválido: firstValid -> thirdInvalid
        runOnFxThreadAndWait(() -> {
            controller.loadSpectrumAsync(firstValid);
            controller.loadSpectrumAsync(thirdInvalid);
        });
        waitUntil(() -> readBoolean(errorBanner::isVisible));
        Thread.sleep(250);

        runOnFxThreadAndWait(() -> {
            assertTrue(errorBanner.isVisible());
            assertTrue(chart.getData().isEmpty(), "Resultado anterior não pode vazar após troca rápida para inválido");
            assertEquals("—", sessionLabel.getText());
        });
    }

    @Test
    void shouldOpenAnalysisV1PackageRespectingMasksUnitsAndInconclusiveState(@TempDir Path tempDir) throws Exception {
        Path okPkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("ui-ok"),
                "ui-analysis-001",
                "OK",
                "CANDIDATE",
                true,
                true,
                false
        );
        Path incPkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("ui-inc"),
                "ui-analysis-inc",
                "FAILED",
                "INCONCLUSIVE",
                false,
                false,
                false
        );

        Button openAnalysisButton = getField(controller, "openAnalysisButton");
        LineChart<?, ?> chart = getField(controller, "spectrumChart");
        NumberAxis yAxis = getField(controller, "yAxis");
        Label analysisIdLabel = getField(controller, "analysisIdValueLabel");
        Label opStatusLabel = getField(controller, "operationalStatusValueLabel");
        Label sciOutcomeLabel = getField(controller, "scientificOutcomeValueLabel");
        Label candidateLabel = getField(controller, "candidateValueLabel");
        Label qualityLabel = getField(controller, "qualitySummaryValueLabel");

        // 1) Abrir pacote analysis/1 com candidato e máscara DC separando 2 segmentos válidos
        runOnFxThreadAndWait(() -> {
            controller.setAnalysisDirectoryPrompt(window -> Optional.of(okPkg));
            openAnalysisButton.fire();
        });
        waitUntil(() -> "ui-analysis-001".equals(readText(analysisIdLabel)));

        runOnFxThreadAndWait(() -> {
            // 2 segmentos contíguos válidos + 1 marcador de candidato = 3 séries (sem ligar região mascarada!)
            assertEquals(3, chart.getData().size());
            assertTrue(yAxis.getLabel().contains("normalized_iq_power_per_hz"));
            assertEquals("OK", opStatusLabel.getText());
            assertTrue(sciOutcomeLabel.getText().contains("CANDIDATE"));
            assertTrue(candidateLabel.getText().contains("cand-001"));
            assertFalse(candidateLabel.getText().toLowerCase().contains("hidrog"));
        });

        // 2) Abrir pacote analysis/1 INCONCLUSIVE
        runOnFxThreadAndWait(() -> {
            controller.setAnalysisDirectoryPrompt(window -> Optional.of(incPkg));
            openAnalysisButton.fire();
        });
        waitUntil(() -> "ui-analysis-inc".equals(readText(analysisIdLabel)));

        runOnFxThreadAndWait(() -> {
            assertEquals(2, chart.getData().size(), "Inconclusivo não deve exibir séries de candidato");
            assertEquals("FAILED", opStatusLabel.getText());
            assertTrue(sciOutcomeLabel.getText().contains("INCONCLUSIVE"));
            assertTrue(qualityLabel.getText().contains("Sinal degenerado"));
        });
    }

    @Test
    void shouldSwitchRapidlyBetweenSpectrumV1AndAnalysisV1WithoutStaleState(@TempDir Path tempDir) throws Exception {
        Path spectrumV1 = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        Path analysisV1 = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("ui-switch"),
                "ui-switch-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );

        JsonSpectrumRepository realSpectrumRepo = new JsonSpectrumRepository();
        LoadSpectrumUseCase slowSpectrumUseCase = new LoadSpectrumUseCase(path -> {
            try {
                Thread.sleep(150);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return realSpectrumRepo.loadFromFile(path);
        });

        Label analysisIdLabel = getField(controller, "analysisIdValueLabel");
        Label schemaLabel = getField(controller, "schemaVersionValueLabel");
        NumberAxis yAxis = getField(controller, "yAxis");

        runOnFxThreadAndWait(() -> {
            controller.setLoadSpectrumUseCase(slowSpectrumUseCase);
            // Troca rápida: spectrum/v1 (lento) -> analysis/1 (rápido)
            controller.loadSpectrumAsync(spectrumV1);
            controller.loadAnalysisPackageAsync(analysisV1);
        });
        waitUntil(() -> "ui-switch-001".equals(readText(analysisIdLabel)));
        Thread.sleep(250);

        runOnFxThreadAndWait(() -> {
            assertEquals("analysis/1", schemaLabel.getText());
            assertEquals("ui-switch-001", analysisIdLabel.getText());
            assertTrue(yAxis.getLabel().contains("normalized_iq_power_per_hz"));
        });

        // Volta rapidamente para spectrum/v1 e garante que campos de analysis/1 são limpos
        runOnFxThreadAndWait(() -> {
            controller.setLoadSpectrumUseCase(new LoadSpectrumUseCase(realSpectrumRepo));
            controller.loadAnalysisPackageAsync(analysisV1);
            controller.loadSpectrumAsync(spectrumV1);
        });
        waitUntil(() -> "spectrum/v1".equals(readText(schemaLabel)));
        Thread.sleep(150);

        runOnFxThreadAndWait(() -> {
            assertEquals("spectrum/v1", schemaLabel.getText());
            assertEquals("—", analysisIdLabel.getText());
            assertTrue(yAxis.getLabel().contains("dB"));
        });
    }

    @Test
    void shouldImportToCatalogListAndReopenCatalogedAnalysisInUi(@TempDir Path tempDir) throws Exception {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(tempDir.resolve("ui-storage"));
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        CatalogService catalogService = new CatalogService(
                new SqliteCatalogRepository(factory),
                new LocalArtifactStore(cfg.artifactsRoot()),
                reader,
                specRepo,
                new LoadAnalysisPackageUseCase(reader),
                new LoadSpectrumUseCase(specRepo)
        );

        Path analysisPkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("ui-cat-pkg"), "ui-cat-001", "OK", "CANDIDATE", true, true, false
        );

        ListView<CatalogModels.CatalogAnalysisEntry> catalogList = getField(controller, "catalogListView");
        Label catalogCount = getField(controller, "catalogCountLabel");
        Label analysisIdLabel = getField(controller, "analysisIdValueLabel");
        HBox infoBanner = getField(controller, "infoBanner");
        Label infoMessage = getField(controller, "infoMessageLabel");

        runOnFxThreadAndWait(() -> {
            controller.setCatalogService(catalogService);
            controller.importAnalysisToCatalogAsync(analysisPkg);
        });
        waitUntil(() -> "1".equals(readText(catalogCount)) && "ui-cat-001".equals(readText(analysisIdLabel)));

        runOnFxThreadAndWait(() -> {
            assertEquals(1, catalogList.getItems().size());
            assertTrue(infoBanner.isVisible());
            assertTrue(infoMessage.getText().contains("importada"));
        });

        // Reimportação idempotente informa duplicidade no banner informativo
        runOnFxThreadAndWait(() -> controller.importAnalysisToCatalogAsync(analysisPkg));
        waitUntil(() -> readText(infoMessage).contains("idempotente"));

        runOnFxThreadAndWait(() -> assertEquals(1, catalogList.getItems().size()));
    }

    @Test
    void shouldCompareSideBySideHandleIncompatibleScalesAndRapidSwitchingInUi(@TempDir Path tempDir) throws Exception {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(tempDir.resolve("ui-cmp-storage"));
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        SqliteCatalogRepository repo = new SqliteCatalogRepository(factory);
        LocalArtifactStore store = new LocalArtifactStore(cfg.artifactsRoot());
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        CatalogService catalogService = new CatalogService(
                repo, store, reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );
        ObservationHistoryService historyService = new ObservationHistoryService(repo, store);
        SpectrumComparisonService comparisonService = new SpectrumComparisonService(repo, catalogService);

        Path pA = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("c-a"), "ui-cmp-a", "OK", "CANDIDATE", true, true, false);
        Path pB = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("c-b"), "ui-cmp-b", "OK", "NO_CANDIDATE", true, false, false);
        catalogService.importAnalysisPackage(pA);
        catalogService.importAnalysisPackage(pB);
        CatalogModels.ImportResult v1 = catalogService.importSpectrumV1(Path.of("fixtures/synthetic-spectrum-with-candidate.json"));

        LineChart<?, ?> chartA = getField(controller, "comparisonChartA");
        LineChart<?, ?> chartB = getField(controller, "comparisonChartB");
        CheckBox syncY = getField(controller, "syncYAxisCheckBox");
        Label banner = getField(controller, "comparisonBannerLabel");

        runOnFxThreadAndWait(() -> {
            controller.setCatalogService(catalogService);
            controller.setObservationHistoryService(historyService);
            controller.setSpectrumComparisonService(comparisonService);
            // Troca rápida: dispara incompatível e imediatamente compatível
            controller.compareAnalysesAsync(v1.entry().analysisId(), "ui-cmp-b", true);
            controller.compareAnalysesAsync("ui-cmp-a", "ui-cmp-b", true);
        });
        waitUntil(() -> readText(banner).contains("Escalas compatíveis"));

        runOnFxThreadAndWait(() -> {
            // ui-cmp-a: 2 segmentos válidos + 1 candidato = 3 séries; ui-cmp-b: 2 segmentos válidos = 2 séries
            assertEquals(3, chartA.getData().size());
            assertEquals(2, chartB.getData().size());
            assertFalse(syncY.isDisable(), "Sincronização Y deve estar disponível para escalas compatíveis");
        });

        // Agora compara spectrum/v1 x analysis/1 -> incompatível, sincronização bloqueada
        runOnFxThreadAndWait(() -> controller.compareAnalysesAsync(v1.entry().analysisId(), "ui-cmp-a", true));
        waitUntil(() -> readText(banner).contains("incompatíveis"));

        runOnFxThreadAndWait(() -> {
            assertTrue(syncY.isDisable(), "Sincronização Y deve ser bloqueada para escalas incompatíveis");
            assertFalse(syncY.isSelected());
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object target, String fieldName) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return (T) field.get(target);
    }

    private static String readText(Label label) throws Exception {
        AtomicReference<String> ref = new AtomicReference<>();
        runOnFxThreadAndWait(() -> ref.set(label.getText()));
        return ref.get();
    }

    private static boolean readBoolean(java.util.function.BooleanSupplier supplier) throws Exception {
        AtomicBoolean ref = new AtomicBoolean();
        runOnFxThreadAndWait(() -> ref.set(supplier.getAsBoolean()));
        return ref.get();
    }

    private static void waitUntil(ThrowingBooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(30);
        }
        fail("Condição esperada na UI não foi satisfeita dentro do timeout.");
    }

    private static void runOnFxThreadAndWait(ThrowingRunnable action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            action.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.runLater(() -> {
            try {
                action.run();
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                latch.countDown();
            }
        });
        assertTrue(latch.await(10, TimeUnit.SECONDS), "Timeout aguardando JavaFX Application Thread");
        if (failure.get() != null) {
            if (failure.get() instanceof Exception e) {
                throw e;
            }
            throw new AssertionError(failure.get());
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @FunctionalInterface
    private interface ThrowingBooleanSupplier {
        boolean getAsBoolean() throws Exception;
    }
}

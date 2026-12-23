package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.application.LoadedDataset;
import com.hydra21.observatory.application.ObservationHistoryService;
import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.HistoryModels;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.Spectrum;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Controlador JavaFX da janela principal do Impossibles-Observatory.
 *
 * <p>Suporta tanto arquivos legados {@code spectrum/v1} quanto pacotes científicos
 * {@code analysis/1}. Toda leitura, verificação SHA-256 e validação ocorre fora da
 * JavaFX Application Thread, com proteção monotônica contra resultados obsoletos em
 * trocas rápidas entre arquivos/formatos e limpeza integral da tela em caso de erro.</p>
 */
public class MainController {

    private static final String EMPTY_PLACEHOLDER = "—";
    private static final String STYLE_BADGE_SYNTHETIC = "badge-synthetic";
    private static final String STYLE_BADGE_FILE_IQ = "badge-file-iq";
    private static final String STYLE_BADGE_NEUTRAL = "badge-neutral";
    private static final String STYLE_CANDIDATE_PRESENT = "candidate-present";
    private static final String STYLE_CANDIDATE_ABSENT = "candidate-absent";
    private static final String STYLE_STATUS_OK = "status-ok";
    private static final String STYLE_STATUS_WARNING = "status-warning";
    private static final String STYLE_STATUS_ERROR = "status-error";

    @FXML
    private Button openSpectrumButton;

    @FXML
    private Button openAnalysisButton;

    @FXML
    private MenuButton importCatalogMenuButton;

    @FXML
    private Label sourceBadgeLabel;

    @FXML
    private Label statusLabel;

    @FXML
    private HBox infoBanner;

    @FXML
    private Label infoMessageLabel;

    @FXML
    private HBox errorBanner;

    @FXML
    private Label errorMessageLabel;

    @FXML
    private Label catalogCountLabel;

    @FXML
    private ListView<CatalogModels.CatalogAnalysisEntry> catalogListView;

    @FXML
    private TextField historySessionFilterField;

    @FXML
    private TextField historyAnalysisFilterField;

    @FXML
    private ComboBox<String> historyOriginFilter;

    @FXML
    private ComboBox<String> historyModalityFilter;

    @FXML
    private ComboBox<String> historyContractFilter;

    @FXML
    private ComboBox<String> historyOpStatusFilter;

    @FXML
    private ComboBox<String> historyOutcomeFilter;

    @FXML
    private ComboBox<String> historySortCombo;

    @FXML
    private TextField historyFromFilterField;

    @FXML
    private TextField historyToFilterField;

    @FXML
    private Button historyPrevButton;

    @FXML
    private Label historyPageLabel;

    @FXML
    private Button historyNextButton;

    @FXML
    private Button reopenHistoryButton;

    @FXML
    private Label historyDetailLabel;

    @FXML
    private LineChart<Number, Number> spectrumChart;

    @FXML
    private NumberAxis xAxis;

    @FXML
    private NumberAxis yAxis;

    @FXML
    private VBox emptyStateOverlay;

    @FXML
    private Label sessionIdValueLabel;

    @FXML
    private Label analysisIdValueLabel;

    @FXML
    private Label sourceKindValueLabel;

    @FXML
    private Label operationalStatusValueLabel;

    @FXML
    private Label scientificOutcomeValueLabel;

    @FXML
    private Label candidateValueLabel;

    @FXML
    private Label candidateNoteLabel;

    @FXML
    private Label qualitySummaryValueLabel;

    @FXML
    private Label unitsValueLabel;

    @FXML
    private Label sampleRateValueLabel;

    @FXML
    private Label fftSizeValueLabel;

    @FXML
    private Label centerFrequencyValueLabel;

    @FXML
    private Label processingParamsValueLabel;

    @FXML
    private Label pointCountValueLabel;

    @FXML
    private Label offsetRangeValueLabel;

    @FXML
    private Label schemaVersionValueLabel;

    @FXML
    private Label fileNameValueLabel;

    private LoadSpectrumUseCase loadSpectrumUseCase;
    private LoadAnalysisPackageUseCase loadAnalysisPackageUseCase;
    private CatalogService catalogService;
    private ObservationHistoryService observationHistoryService;
    private boolean updatingCatalogSelection = false;
    private int currentHistoryPageIndex = 0;
    private int historyPageSize = 15;
    private long activeDetailRequestId = 0L;

    // Executor dedicado em thread daemon para I/O, cálculo SHA-256 e validação sem travar a UI.
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "observatory-dataset-loader");
        thread.setDaemon(true);
        return thread;
    });

    private Path lastDirectory;
    // Sequência monotônica compartilhada entre spectrum/v1 e analysis/1 para descartar resultados obsoletos.
    private long activeRequestId = 0L;
    private Task<LoadedDataset> activeTask;
    private Function<Window, Optional<Path>> filePrompt = this::showNativeFileChooser;
    private Function<Window, Optional<Path>> analysisDirectoryPrompt = this::showNativeDirectoryChooser;

    public void setLoadSpectrumUseCase(LoadSpectrumUseCase loadSpectrumUseCase) {
        this.loadSpectrumUseCase = Objects.requireNonNull(loadSpectrumUseCase, "loadSpectrumUseCase não pode ser nulo");
    }

    public void setLoadAnalysisPackageUseCase(LoadAnalysisPackageUseCase loadAnalysisPackageUseCase) {
        this.loadAnalysisPackageUseCase = Objects.requireNonNull(
                loadAnalysisPackageUseCase,
                "loadAnalysisPackageUseCase não pode ser nulo"
        );
    }

    public void setCatalogService(CatalogService catalogService) {
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService não pode ser nulo");
    }

    public void setObservationHistoryService(ObservationHistoryService observationHistoryService) {
        this.observationHistoryService = Objects.requireNonNull(
                observationHistoryService,
                "observationHistoryService não pode ser nulo"
        );
    }

    /**
     * Permite substituir o seletor de arquivo JSON em testes automatizados da interface.
     */
    void setFilePrompt(Function<Window, Optional<Path>> filePrompt) {
        this.filePrompt = Objects.requireNonNull(filePrompt, "filePrompt não pode ser nulo");
    }

    /**
     * Permite substituir o seletor de diretório de pacote {@code analysis/1} em testes automatizados.
     */
    void setAnalysisDirectoryPrompt(Function<Window, Optional<Path>> analysisDirectoryPrompt) {
        this.analysisDirectoryPrompt = Objects.requireNonNull(
                analysisDirectoryPrompt,
                "analysisDirectoryPrompt não pode ser nulo"
        );
    }

    @FXML
    public void initialize() {
        spectrumChart.setAnimated(false);
        spectrumChart.setCreateSymbols(false);
        xAxis.setForceZeroInRange(false);
        yAxis.setForceZeroInRange(false);
        yAxis.setTickLabelFormatter(new StringConverter<>() {
            @Override
            public String toString(Number value) {
                if (value == null) {
                    return "";
                }
                double v = value.doubleValue();
                double abs = Math.abs(v);
                if (abs > 0.0 && (abs < 1e-3 || abs >= 1e6)) {
                    return String.format(java.util.Locale.US, "%.2e", v);
                }
                return String.format(java.util.Locale.of("pt", "BR"), "%.4g", v);
            }

            @Override
            public Number fromString(String s) {
                return Double.parseDouble(s);
            }
        });

        Path defaultFixturesDir = Path.of("fixtures").toAbsolutePath().normalize();
        if (Files.isDirectory(defaultFixturesDir)) {
            lastDirectory = defaultFixturesDir;
        }

        configureCatalogListView();
        clearDisplayedDataset("Pronto. Selecione um espectro spectrum/v1, pacote analysis/1 ou item do catálogo.");
        hideInfo();
        hideError();
    }

    private void configureCatalogListView() {
        initializeHistoryFilterControls();
        catalogListView.setPlaceholder(new Label("Nenhuma análise no histórico."));
        catalogListView.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(CatalogModels.CatalogAnalysisEntry item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    String statusLine = item.operationalStatus().isPresent()
                            ? item.operationalStatus().get().contractValue() + " / " + item.scientificOutcome().contractValue()
                            : item.scientificOutcome().contractValue();
                    String modality = item.ingestionModality().orElse("indisponível");
                    String importedShort = item.importedAtUtc().length() >= 19
                            ? item.importedAtUtc().substring(0, 19).replace('T', ' ') + "Z"
                            : item.importedAtUtc();
                    setText(item.sessionId() + "\n"
                            + item.analysisId() + " (" + item.contractVersion() + ")\n"
                            + item.scientificOrigin().displayLabel() + " [" + modality + "] · " + statusLine + "\n"
                            + "Importado: " + importedShort);
                }
            }
        });
        catalogListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            reopenHistoryButton.setDisable(newVal == null);
            if (!updatingCatalogSelection && newVal != null) {
                if (observationHistoryService != null) {
                    loadHistoryDetailAsync(newVal.analysisId());
                }
                if (catalogService != null) {
                    openCatalogedAnalysisAsync(newVal.analysisId());
                }
            }
        });
    }

    private void initializeHistoryFilterControls() {
        historyOriginFilter.getItems().setAll("Origem: Todas", "synthetic", "file_iq");
        historyOriginFilter.getSelectionModel().selectFirst();

        historyModalityFilter.getItems().setAll("Modalidade: Todas", "synthetic", "file_iq");
        historyModalityFilter.getSelectionModel().selectFirst();

        historyContractFilter.getItems().setAll("Contrato: Todos", "analysis/1", "spectrum/v1");
        historyContractFilter.getSelectionModel().selectFirst();

        historyOpStatusFilter.getItems().setAll("Operacional: Todos", "OK", "DEGRADED", "FAILED");
        historyOpStatusFilter.getSelectionModel().selectFirst();

        historyOutcomeFilter.getItems().setAll("Científico: Todos", "CANDIDATE", "NO_CANDIDATE", "INCONCLUSIVE");
        historyOutcomeFilter.getSelectionModel().selectFirst();

        historySortCombo.getItems().setAll("Importação ↓", "Importação ↑", "Sessão A-Z", "Análise A-Z", "Resultado A-Z");
        historySortCombo.getSelectionModel().selectFirst();

        historyPrevButton.setDisable(true);
        historyNextButton.setDisable(true);
    }

    @FXML
    private void handleApplyHistoryFilter() {
        currentHistoryPageIndex = 0;
        refreshCatalogAsync();
    }

    @FXML
    private void handleClearHistoryFilter() {
        historySessionFilterField.clear();
        historyAnalysisFilterField.clear();
        historyOriginFilter.getSelectionModel().selectFirst();
        historyModalityFilter.getSelectionModel().selectFirst();
        historyContractFilter.getSelectionModel().selectFirst();
        historyOpStatusFilter.getSelectionModel().selectFirst();
        historyOutcomeFilter.getSelectionModel().selectFirst();
        historySortCombo.getSelectionModel().selectFirst();
        historyFromFilterField.clear();
        historyToFilterField.clear();
        currentHistoryPageIndex = 0;
        refreshCatalogAsync();
    }

    @FXML
    private void handleHistoryPrevPage() {
        if (currentHistoryPageIndex > 0) {
            currentHistoryPageIndex--;
            refreshCatalogAsync();
        }
    }

    @FXML
    private void handleHistoryNextPage() {
        currentHistoryPageIndex++;
        refreshCatalogAsync();
    }

    @FXML
    private void handleReopenSelectedHistory() {
        CatalogModels.CatalogAnalysisEntry selected = catalogListView.getSelectionModel().getSelectedItem();
        if (selected != null && catalogService != null) {
            openCatalogedAnalysisAsync(selected.analysisId());
        }
    }

    private HistoryModels.HistoryFilter buildCurrentHistoryFilter() {
        String sessionQ = historySessionFilterField.getText();
        String analysisQ = historyAnalysisFilterField.getText();
        String originSel = historyOriginFilter.getValue();
        String modSel = historyModalityFilter.getValue();
        String contractSel = historyContractFilter.getValue();
        String opSel = historyOpStatusFilter.getValue();
        String outSel = historyOutcomeFilter.getValue();
        String fromQ = historyFromFilterField.getText();
        String toQ = historyToFilterField.getText();

        return new HistoryModels.HistoryFilter(
                (sessionQ == null || sessionQ.isBlank()) ? Optional.empty() : Optional.of(sessionQ.trim()),
                (analysisQ == null || analysisQ.isBlank()) ? Optional.empty() : Optional.of(analysisQ.trim()),
                (originSel == null || originSel.startsWith("Origem")) ? Optional.empty() : Optional.of(SourceKind.fromContractValue(originSel)),
                (modSel == null || modSel.startsWith("Modalidade")) ? Optional.empty() : Optional.of(modSel),
                (contractSel == null || contractSel.startsWith("Contrato")) ? Optional.empty() : Optional.of(contractSel),
                (opSel == null || opSel.startsWith("Operacional")) ? Optional.empty() : Optional.of(OperationalStatus.fromContractValue(opSel)),
                (outSel == null || outSel.startsWith("Científico")) ? Optional.empty() : Optional.of(ScientificOutcome.fromContractValue(outSel)),
                (fromQ == null || fromQ.isBlank()) ? Optional.empty() : Optional.of(fromQ.trim()),
                (toQ == null || toQ.isBlank()) ? Optional.empty() : Optional.of(toQ.trim())
        );
    }

    private HistoryModels.SortField currentSortField() {
        String sel = historySortCombo.getValue();
        if ("Sessão A-Z".equals(sel)) {
            return HistoryModels.SortField.SESSION_ID;
        }
        if ("Análise A-Z".equals(sel)) {
            return HistoryModels.SortField.ANALYSIS_ID;
        }
        if ("Resultado A-Z".equals(sel)) {
            return HistoryModels.SortField.SCIENTIFIC_OUTCOME;
        }
        return HistoryModels.SortField.IMPORTED_AT;
    }

    private HistoryModels.SortDirection currentSortDirection() {
        return "Importação ↓".equals(historySortCombo.getValue())
                ? HistoryModels.SortDirection.DESC
                : HistoryModels.SortDirection.ASC;
    }

    /**
     * Carrega detalhes de proveniência, datas distintas e verificação individual de integridade dos artefatos.
     */
    public void loadHistoryDetailAsync(String analysisId) {
        if (observationHistoryService == null) {
            return;
        }
        final long detailReq = ++activeDetailRequestId;
        historyDetailLabel.setText("Verificando integridade dos artefatos de " + analysisId + "...");

        Task<HistoryModels.AnalysisHistoryDetail> detailTask = new Task<>() {
            @Override
            protected HistoryModels.AnalysisHistoryDetail call() {
                return observationHistoryService.loadDetailWithIntegrityCheck(analysisId);
            }
        };
        detailTask.setOnSucceeded(event -> {
            if (detailReq != activeDetailRequestId) {
                return;
            }
            historyDetailLabel.setText(formatHistoryDetail(detailTask.getValue()));
        });
        detailTask.setOnFailed(event -> {
            if (detailReq != activeDetailRequestId) {
                return;
            }
            Throwable err = detailTask.getException();
            historyDetailLabel.setText("Erro ao inspecionar detalhes: " + (err != null ? err.getMessage() : "desconhecido"));
        });
        ioExecutor.submit(detailTask);
    }

    private static String formatHistoryDetail(HistoryModels.AnalysisHistoryDetail detail) {
        CatalogModels.CatalogAnalysisEntry a = detail.analysis();
        CatalogModels.CatalogSession s = detail.session();
        StringBuilder sb = new StringBuilder();
        sb.append("Sessão: ").append(s.sessionId())
                .append(" | Análise: ").append(a.analysisId())
                .append(" (").append(a.identityOrigin()).append(")\n")
                .append("Origem declarada: ").append(a.scientificOrigin().displayLabel())
                .append(" | Modalidade: ").append(a.ingestionModality().orElse("Indisponível")).append("\n")
                .append("Aquisição UTC: ").append(s.acquisitionStartUtc().orElse("Indisponível")).append("\n")
                .append("Processamento UTC: ").append(a.completedAtUtc().orElse("Indisponível")).append("\n")
                .append("Importação UTC: ").append(a.importedAtUtc()).append("\n")
                .append("Integridade geral: ").append(detail.allArtifactsHealthy() ? "ÍNTEGRO" : "ALERTA — ARTEFATO AUSENTE/ADULTERADO").append("\n");
        for (HistoryModels.ArtifactCheckResult check : detail.artifacts()) {
            sb.append("• [").append(check.status().displayLabel().toUpperCase()).append("] ")
                    .append(check.artifact().role()).append(" (").append(check.artifact().relativePath()).append(")\n");
        }
        return sb.toString().trim();
    }

    @FXML
    private void handleOpenSpectrum() {
        Window window = openSpectrumButton.getScene() != null ? openSpectrumButton.getScene().getWindow() : null;
        Optional<Path> selectedPath = filePrompt.apply(window);
        if (selectedPath == null || selectedPath.isEmpty()) {
            return;
        }

        Path path = selectedPath.get();
        if (path.getParent() != null) {
            lastDirectory = path.getParent();
        }
        loadSpectrumAsync(path);
    }

    @FXML
    private void handleOpenAnalysisPackage() {
        Window window = openAnalysisButton.getScene() != null ? openAnalysisButton.getScene().getWindow() : null;
        Optional<Path> selectedPath = analysisDirectoryPrompt.apply(window);
        if (selectedPath == null || selectedPath.isEmpty()) {
            return;
        }

        Path path = selectedPath.get();
        if (path.getParent() != null) {
            lastDirectory = path.getParent();
        }
        loadAnalysisPackageAsync(path);
    }

    @FXML
    private void handleImportAnalysisToCatalog() {
        Window window = importCatalogMenuButton.getScene() != null ? importCatalogMenuButton.getScene().getWindow() : null;
        Optional<Path> selectedPath = analysisDirectoryPrompt.apply(window);
        if (selectedPath == null || selectedPath.isEmpty()) {
            return;
        }
        Path path = selectedPath.get();
        if (path.getParent() != null) {
            lastDirectory = path.getParent();
        }
        importAnalysisToCatalogAsync(path);
    }

    @FXML
    private void handleImportSpectrumToCatalog() {
        Window window = importCatalogMenuButton.getScene() != null ? importCatalogMenuButton.getScene().getWindow() : null;
        Optional<Path> selectedPath = filePrompt.apply(window);
        if (selectedPath == null || selectedPath.isEmpty()) {
            return;
        }
        Path path = selectedPath.get();
        if (path.getParent() != null) {
            lastDirectory = path.getParent();
        }
        importSpectrumToCatalogAsync(path);
    }

    private Optional<Path> showNativeFileChooser(Window window) {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Abrir espectro JSON (spectrum/v1)");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Arquivos de espectro (*.json)", "*.json"),
                new FileChooser.ExtensionFilter("Todos os arquivos (*.*)", "*.*")
        );
        if (lastDirectory != null && Files.isDirectory(lastDirectory)) {
            fileChooser.setInitialDirectory(lastDirectory.toFile());
        }
        File selectedFile = fileChooser.showOpenDialog(window);
        return selectedFile == null ? Optional.empty() : Optional.of(selectedFile.toPath());
    }

    private Optional<Path> showNativeDirectoryChooser(Window window) {
        DirectoryChooser directoryChooser = new DirectoryChooser();
        directoryChooser.setTitle("Abrir pacote científico (analysis/1)");
        if (lastDirectory != null && Files.isDirectory(lastDirectory)) {
            directoryChooser.setInitialDirectory(lastDirectory.toFile());
        }
        File selectedDir = directoryChooser.showDialog(window);
        return selectedDir == null ? Optional.empty() : Optional.of(selectedDir.toPath());
    }

    /**
     * Carrega e valida um arquivo {@code spectrum/v1} em segundo plano.
     */
    public void loadSpectrumAsync(Path filePath) {
        if (loadSpectrumUseCase == null) {
            throw new IllegalStateException("LoadSpectrumUseCase não configurado no MainController.");
        }
        submitAsyncLoad(
                filePath,
                () -> new LoadedDataset.SpectrumV1(loadSpectrumUseCase.execute(filePath), filePath)
        );
    }

    /**
     * Carrega, verifica integridade SHA-256 e valida um pacote científico {@code analysis/1} em segundo plano.
     */
    public void loadAnalysisPackageAsync(Path packagePath) {
        if (loadAnalysisPackageUseCase == null) {
            throw new IllegalStateException("LoadAnalysisPackageUseCase não configurado no MainController.");
        }
        submitAsyncLoad(
                packagePath,
                () -> new LoadedDataset.AnalysisV1(loadAnalysisPackageUseCase.execute(packagePath), packagePath)
        );
    }

    /**
     * Atualiza a listagem lateral do histórico em segundo plano aplicando filtros, ordenação e paginação.
     */
    public void refreshCatalogAsync() {
        if (observationHistoryService != null) {
            HistoryModels.HistoryFilter filter = buildCurrentHistoryFilter();
            HistoryModels.SortField sortField = currentSortField();
            HistoryModels.SortDirection sortDir = currentSortDirection();
            int page = currentHistoryPageIndex;
            int size = historyPageSize;

            Task<HistoryModels.HistoryPage> searchTask = new Task<>() {
                @Override
                protected HistoryModels.HistoryPage call() {
                    return observationHistoryService.search(filter, sortField, sortDir, page, size);
                }
            };
            searchTask.setOnSucceeded(event -> applyHistoryPage(searchTask.getValue(), null));
            searchTask.setOnFailed(event -> {
                Throwable err = searchTask.getException();
                showError("Erro ao consultar histórico SQLite: " + (err != null ? err.getMessage() : "falha desconhecida"));
            });
            ioExecutor.submit(searchTask);
            return;
        }
        if (catalogService == null) {
            return;
        }
        Task<List<CatalogModels.CatalogAnalysisEntry>> listTask = new Task<>() {
            @Override
            protected List<CatalogModels.CatalogAnalysisEntry> call() {
                return catalogService.listCatalogedAnalyses();
            }
        };
        listTask.setOnSucceeded(event -> updateCatalogList(listTask.getValue(), null));
        listTask.setOnFailed(event -> {
            Throwable err = listTask.getException();
            showError("Erro ao consultar catálogo SQLite: " + (err != null ? err.getMessage() : "falha desconhecida"));
        });
        ioExecutor.submit(listTask);
    }

    private void applyHistoryPage(HistoryModels.HistoryPage page, String selectAnalysisId) {
        currentHistoryPageIndex = page.pageIndex();
        updateCatalogList(page.items(), selectAnalysisId);
        catalogCountLabel.setText(String.valueOf(page.totalItems()));
        historyPageLabel.setText("Pág. " + (page.pageIndex() + 1) + "/" + page.totalPages());
        historyPrevButton.setDisable(!page.hasPrevious());
        historyNextButton.setDisable(!page.hasNext());
    }

    /**
     * Importa um pacote {@code analysis/1} ao catálogo SQLite fora da UI thread e reabre o resultado.
     */
    public void importAnalysisToCatalogAsync(Path packagePath) {
        submitCatalogImport(packagePath, () -> catalogService.importAnalysisPackage(packagePath));
    }

    /**
     * Importa um espectro {@code spectrum/v1} ao catálogo SQLite fora da UI thread e reabre o resultado.
     */
    public void importSpectrumToCatalogAsync(Path spectrumPath) {
        submitCatalogImport(spectrumPath, () -> catalogService.importSpectrumV1(spectrumPath));
    }

    /**
     * Reabre uma análise catalogada verificando integridade SHA-256 fora da UI thread.
     */
    public void openCatalogedAnalysisAsync(String analysisId) {
        if (catalogService == null) {
            throw new IllegalStateException("CatalogService não configurado no MainController.");
        }
        submitAsyncLoad(Path.of(analysisId), () -> catalogService.openCatalogedAnalysis(analysisId));
    }

    private void submitCatalogImport(Path targetPath, Callable<CatalogModels.ImportResult> importAction) {
        if (catalogService == null) {
            throw new IllegalStateException("CatalogService não configurado no MainController.");
        }
        if (activeTask != null && activeTask.isRunning()) {
            activeTask.cancel(true);
        }
        final long requestId = ++activeRequestId;
        String displayName = targetPath != null && targetPath.getFileName() != null
                ? targetPath.getFileName().toString()
                : String.valueOf(targetPath);

        hideError();
        hideInfo();
        setActionsDisabled(true);
        statusLabel.setText("Importando " + displayName + " ao catálogo...");

        Task<CatalogImportUiPayload> importTask = new Task<>() {
            @Override
            protected CatalogImportUiPayload call() throws Exception {
                CatalogModels.ImportResult result = importAction.call();
                List<CatalogModels.CatalogAnalysisEntry> allEntries = catalogService.listCatalogedAnalyses();
                LoadedDataset dataset = catalogService.openCatalogedAnalysis(result.entry().analysisId());
                return new CatalogImportUiPayload(result, allEntries, dataset);
            }
        };

        importTask.setOnSucceeded(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            setActionsDisabled(false);
            CatalogImportUiPayload payload = importTask.getValue();
            updateCatalogList(payload.allEntries(), payload.result().entry().analysisId());
            switch (payload.dataset()) {
                case LoadedDataset.SpectrumV1 s -> renderSpectrumV1(s.spectrum(), s.sourcePath());
                case LoadedDataset.AnalysisV1 a -> renderAnalysisV1(a.analysisPackage(), a.sourcePath());
            }
            showInfo(payload.result().message());
        });

        importTask.setOnFailed(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            setActionsDisabled(false);
            Throwable error = importTask.getException();
            String message = (error != null && error.getMessage() != null && !error.getMessage().isBlank())
                    ? error.getMessage()
                    : "Falha ao importar para o catálogo.";
            showError("Importação recusada para \"" + displayName + "\": " + message);
            statusLabel.setText("Falha ao importar " + displayName + ".");
        });

        ioExecutor.submit(importTask);
    }

    private void updateCatalogList(List<CatalogModels.CatalogAnalysisEntry> entries, String selectAnalysisId) {
        updatingCatalogSelection = true;
        try {
            catalogListView.getItems().setAll(entries);
            catalogCountLabel.setText(String.valueOf(entries.size()));
            if (selectAnalysisId != null) {
                for (CatalogModels.CatalogAnalysisEntry entry : entries) {
                    if (selectAnalysisId.equals(entry.analysisId())) {
                        catalogListView.getSelectionModel().select(entry);
                        break;
                    }
                }
            }
        } finally {
            updatingCatalogSelection = false;
        }
    }

    private record CatalogImportUiPayload(
            CatalogModels.ImportResult result,
            List<CatalogModels.CatalogAnalysisEntry> allEntries,
            LoadedDataset dataset
    ) {
    }

    private void submitAsyncLoad(Path targetPath, Callable<LoadedDataset> loaderAction) {
        if (activeTask != null && activeTask.isRunning()) {
            activeTask.cancel(true);
        }
        final long requestId = ++activeRequestId;
        String displayName = targetPath != null && targetPath.getFileName() != null
                ? targetPath.getFileName().toString()
                : String.valueOf(targetPath);

        hideError();
        setActionsDisabled(true);
        statusLabel.setText("Carregando e validando " + displayName + "...");

        Task<LoadedDataset> loadTask = new Task<>() {
            @Override
            protected LoadedDataset call() throws Exception {
                return loaderAction.call();
            }
        };
        activeTask = loadTask;

        loadTask.setOnSucceeded(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            setActionsDisabled(false);
            LoadedDataset dataset = loadTask.getValue();
            switch (dataset) {
                case LoadedDataset.SpectrumV1 s -> renderSpectrumV1(s.spectrum(), s.sourcePath());
                case LoadedDataset.AnalysisV1 a -> renderAnalysisV1(a.analysisPackage(), a.sourcePath());
            }
        });

        loadTask.setOnFailed(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            setActionsDisabled(false);
            Throwable error = loadTask.getException();
            String message = (error != null && error.getMessage() != null && !error.getMessage().isBlank())
                    ? error.getMessage()
                    : "Falha inesperada ao carregar os dados.";

            // Nunca manter gráfico ou metadados anteriores após falha de leitura/validação.
            clearDisplayedDataset("Falha ao carregar " + displayName + ".");
            showError("Não foi possível abrir \"" + displayName + "\": " + message);
        });

        loadTask.setOnCancelled(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            setActionsDisabled(false);
        });

        ioExecutor.submit(loadTask);
    }

    /**
     * Encerra o executor de I/O ao finalizar a aplicação.
     */
    public void shutdown() {
        ioExecutor.shutdownNow();
    }

    private void renderSpectrumV1(Spectrum spectrum, Path filePath) {
        hideError();
        emptyStateOverlay.setVisible(false);
        emptyStateOverlay.setManaged(false);

        spectrumChart.getData().clear();
        spectrumChart.setTitle("Espectro Relativo (spectrum/v1)");
        xAxis.setLabel("Frequência relativa (Hz)");
        yAxis.setLabel("Potência relativa (dB)");

        XYChart.Series<Number, Number> spectrumSeries = new XYChart.Series<>();
        spectrumSeries.setName("Espectro (" + spectrum.sourceKind().displayLabel() + ")");
        List<Double> offsets = spectrum.offsetHz();
        List<Double> powers = spectrum.powerDbRelative();
        for (int i = 0; i < offsets.size(); i++) {
            spectrumSeries.getData().add(new XYChart.Data<>(offsets.get(i), powers.get(i)));
        }
        spectrumChart.getData().add(spectrumSeries);
        applySeriesStyle(spectrumSeries, "series-spectrum");

        if (spectrum.hasCandidate()) {
            double candidateOffset = spectrum.candidateOffsetHz().orElseThrow();
            double minDb = spectrum.minPowerDb();
            double maxDb = spectrum.maxPowerDb();
            double margin = Math.max(0.5, (maxDb - minDb) * 0.08);

            XYChart.Series<Number, Number> candidateMarkerSeries = new XYChart.Series<>();
            candidateMarkerSeries.setName("Candidato em " + SpectrumFormatter.formatCandidateOffset(spectrum.candidateOffsetHz()));
            candidateMarkerSeries.getData().add(new XYChart.Data<>(candidateOffset, minDb - margin));
            candidateMarkerSeries.getData().add(new XYChart.Data<>(candidateOffset, maxDb + margin));
            spectrumChart.getData().add(candidateMarkerSeries);
            applySeriesStyle(candidateMarkerSeries, "series-candidate");
        }

        sessionIdValueLabel.setText(spectrum.sessionId());
        analysisIdValueLabel.setText(EMPTY_PLACEHOLDER);
        sourceKindValueLabel.setText(spectrum.sourceKind().displayLabel()
                + " (" + spectrum.sourceKind().contractValue() + ")");
        setStatusLabel(operationalStatusValueLabel, EMPTY_PLACEHOLDER, null);
        setStatusLabel(scientificOutcomeValueLabel, EMPTY_PLACEHOLDER, null);
        qualitySummaryValueLabel.setText("Não aplicável ao contrato legado spectrum/v1.");
        unitsValueLabel.setText("Potência relativa à mediana (dB)");
        sampleRateValueLabel.setText(SpectrumFormatter.formatSampleRateHz(spectrum.sampleRateHz()));
        fftSizeValueLabel.setText(SpectrumFormatter.formatFftSize(spectrum.fftSize()));
        centerFrequencyValueLabel.setText(SpectrumFormatter.formatCenterFrequency(spectrum.centerFrequencyHz()));
        processingParamsValueLabel.setText("Contrato legado spectrum/v1 (sem metadados de estimador/detector).");
        pointCountValueLabel.setText(String.valueOf(spectrum.pointCount()));
        offsetRangeValueLabel.setText(SpectrumFormatter.formatOffsetRange(spectrum));
        schemaVersionValueLabel.setText(spectrum.schemaVersion());
        fileNameValueLabel.setText(filePath.getFileName().toString());

        updateSourceBadge(spectrum.sourceKind());
        updateSpectrumV1CandidateSection(spectrum);

        statusLabel.setText("Sessão " + spectrum.sessionId() + " carregada (spectrum/v1, " + spectrum.pointCount() + " pontos).");
    }

    /**
     * Renderiza um pacote científico {@code analysis/1} respeitando unidades lineares e máscaras {@code is_valid}.
     * Pontos inválidos não são plotados e regiões separadas por bins mascarados não são conectadas artificialmente.
     */
    private void renderAnalysisV1(AnalysisPackage pkg, Path packagePath) {
        hideError();
        emptyStateOverlay.setVisible(false);
        emptyStateOverlay.setManaged(false);

        spectrumChart.getData().clear();
        spectrumChart.setTitle("PSD Linear (analysis/1) — " + pkg.analysisId());
        xAxis.setLabel(pkg.references().frequencyAxisKind().axisLabel());
        yAxis.setLabel("PSD linear (" + pkg.parameters().units() + ")");

        // Segmenta apenas sequências contíguas de pontos com is_valid=true para preservar lacunas mascaradas.
        List<List<AnalysisPackage.SpectrumPoint>> validSegments = extractContiguousValidSegments(pkg.spectrumPoints());
        int segmentIndex = 0;
        for (List<AnalysisPackage.SpectrumPoint> segment : validSegments) {
            segmentIndex++;
            XYChart.Series<Number, Number> segmentSeries = new XYChart.Series<>();
            segmentSeries.setName(segmentIndex == 1
                    ? "PSD válida (" + pkg.parameters().units() + ")"
                    : "PSD válida (seg. " + segmentIndex + ")");
            for (AnalysisPackage.SpectrumPoint point : segment) {
                double xValue = pkg.references().frequencyAxisKind() == FrequencyAxisKind.ABSOLUTE_OBSERVED_HZ
                        ? point.frequencyHz()
                        : point.offsetHz();
                segmentSeries.getData().add(new XYChart.Data<>(xValue, point.spectralValue()));
            }
            spectrumChart.getData().add(segmentSeries);
            applySeriesStyle(segmentSeries, "series-spectrum");
        }

        if (pkg.hasCandidates() && !validSegments.isEmpty()) {
            double minPsd = pkg.minValidSpectralValue();
            double maxPsd = pkg.maxValidSpectralValue();
            double span = Math.max(maxPsd - minPsd, Math.abs(maxPsd) * 0.1);
            double margin = span > 0.0 ? span * 0.08 : 1e-6;

            for (AnalysisPackage.Candidate candidate : pkg.candidates()) {
                double markerX = pkg.references().frequencyAxisKind() == FrequencyAxisKind.ABSOLUTE_OBSERVED_HZ
                        && candidate.centerFrequencyHz().isPresent()
                        ? candidate.centerFrequencyHz().get()
                        : candidate.peakOffsetHz();

                XYChart.Series<Number, Number> markerSeries = new XYChart.Series<>();
                markerSeries.setName("Candidato " + candidate.candidateId() + " (" + candidate.featureClass() + ")");
                markerSeries.getData().add(new XYChart.Data<>(markerX, Math.max(0.0, minPsd - margin)));
                markerSeries.getData().add(new XYChart.Data<>(markerX, maxPsd + margin));
                spectrumChart.getData().add(markerSeries);
                applySeriesStyle(markerSeries, "series-candidate");
            }
        }

        sessionIdValueLabel.setText(pkg.sessionId());
        analysisIdValueLabel.setText(pkg.analysisId());
        sourceKindValueLabel.setText(
                pkg.provenance().scientificOrigin().displayLabel()
                        + " (" + pkg.provenance().scientificOrigin().contractValue() + ") · "
                        + pkg.provenance().softwareName() + " " + pkg.provenance().softwareVersion()
        );
        setStatusLabel(
                operationalStatusValueLabel,
                pkg.operationalStatus().contractValue(),
                styleForOperationalStatus(pkg.operationalStatus())
        );
        setStatusLabel(
                scientificOutcomeValueLabel,
                pkg.scientificOutcome().displayLabel() + " (" + pkg.scientificOutcome().contractValue() + ")",
                styleForScientificOutcome(pkg.scientificOutcome())
        );

        qualitySummaryValueLabel.setText(SpectrumFormatter.formatQualitySummary(pkg.quality()));
        unitsValueLabel.setText("PSD linear (" + pkg.parameters().units() + ")");
        sampleRateValueLabel.setText(SpectrumFormatter.formatSampleRateHz(pkg.parameters().sampleRateHz()));
        fftSizeValueLabel.setText(SpectrumFormatter.formatFftSize(pkg.parameters().fftSize()));
        centerFrequencyValueLabel.setText(SpectrumFormatter.formatCenterFrequency(pkg.references().centerFrequencyHz()));
        processingParamsValueLabel.setText(
                pkg.parameters().estimatorVersion()
                        + " · " + pkg.parameters().windowName()
                        + " · " + pkg.parameters().detectorVersion()
                        + " · Doppler: " + pkg.references().dopplerCorrection()
        );
        pointCountValueLabel.setText(
                pkg.quality().unmaskedBins() + " válidos / " + pkg.quality().totalBins() + " bins"
        );
        offsetRangeValueLabel.setText(SpectrumFormatter.formatAnalysisRange(pkg));
        schemaVersionValueLabel.setText(pkg.schemaVersion());
        fileNameValueLabel.setText(packagePath.getFileName().toString());

        updateSourceBadge(pkg.provenance().scientificOrigin());
        updateAnalysisV1CandidateSection(pkg);

        statusLabel.setText(
                "Análise " + pkg.analysisId() + " (" + pkg.operationalStatus().contractValue()
                        + " / " + pkg.scientificOutcome().contractValue() + ") carregada com integridade SHA-256 verificada."
        );
    }

    static List<List<AnalysisPackage.SpectrumPoint>> extractContiguousValidSegments(
            List<AnalysisPackage.SpectrumPoint> points
    ) {
        List<List<AnalysisPackage.SpectrumPoint>> segments = new ArrayList<>();
        List<AnalysisPackage.SpectrumPoint> current = new ArrayList<>();
        for (AnalysisPackage.SpectrumPoint point : points) {
            if (point.valid()) {
                current.add(point);
            } else if (!current.isEmpty()) {
                segments.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) {
            segments.add(current);
        }
        return segments;
    }

    private void applySeriesStyle(XYChart.Series<Number, Number> series, String styleClass) {
        if (series.getNode() != null) {
            series.getNode().getStyleClass().add(styleClass);
            if ("series-spectrum".equals(styleClass)) {
                series.getNode().setStyle("-fx-stroke: #38bdf8; -fx-stroke-width: 2px;");
            } else if ("series-candidate".equals(styleClass)) {
                series.getNode().setStyle("-fx-stroke: #fb7185; -fx-stroke-width: 2px; -fx-stroke-dash-array: 8 6;");
            }
        }
    }

    private void updateSourceBadge(SourceKind sourceKind) {
        sourceBadgeLabel.getStyleClass().removeAll(STYLE_BADGE_SYNTHETIC, STYLE_BADGE_FILE_IQ, STYLE_BADGE_NEUTRAL);
        if (sourceKind == SourceKind.SYNTHETIC) {
            sourceBadgeLabel.setText("SINTÉTICO · DADO SIMULADO");
            sourceBadgeLabel.getStyleClass().add(STYLE_BADGE_SYNTHETIC);
        } else {
            sourceBadgeLabel.setText("ARQUIVO I/Q PROCESSADO");
            sourceBadgeLabel.getStyleClass().add(STYLE_BADGE_FILE_IQ);
        }
    }

    private void updateSpectrumV1CandidateSection(Spectrum spectrum) {
        candidateValueLabel.getStyleClass().removeAll(STYLE_CANDIDATE_PRESENT, STYLE_CANDIDATE_ABSENT);
        candidateValueLabel.setText(SpectrumFormatter.formatCandidateOffset(spectrum.candidateOffsetHz()));

        if (spectrum.hasCandidate()) {
            candidateValueLabel.getStyleClass().add(STYLE_CANDIDATE_PRESENT);
            candidateNoteLabel.setText(SpectrumFormatter.CANDIDATE_UNCONFIRMED_NOTE);
            candidateNoteLabel.setVisible(true);
            candidateNoteLabel.setManaged(true);
        } else {
            candidateValueLabel.getStyleClass().add(STYLE_CANDIDATE_ABSENT);
            candidateNoteLabel.setText("");
            candidateNoteLabel.setVisible(false);
            candidateNoteLabel.setManaged(false);
        }
    }

    private void updateAnalysisV1CandidateSection(AnalysisPackage pkg) {
        candidateValueLabel.getStyleClass().removeAll(STYLE_CANDIDATE_PRESENT, STYLE_CANDIDATE_ABSENT);
        candidateValueLabel.setText(SpectrumFormatter.formatAnalysisCandidatesSummary(pkg));

        if (pkg.hasCandidates()) {
            candidateValueLabel.getStyleClass().add(STYLE_CANDIDATE_PRESENT);
            candidateNoteLabel.setText(SpectrumFormatter.CANDIDATE_UNCONFIRMED_NOTE);
            candidateNoteLabel.setVisible(true);
            candidateNoteLabel.setManaged(true);
        } else {
            candidateValueLabel.getStyleClass().add(STYLE_CANDIDATE_ABSENT);
            candidateNoteLabel.setText("");
            candidateNoteLabel.setVisible(false);
            candidateNoteLabel.setManaged(false);
        }
    }

    private void clearDisplayedDataset(String statusMessage) {
        spectrumChart.getData().clear();
        spectrumChart.setTitle("Espectro");
        xAxis.setLabel("Frequência relativa (Hz)");
        yAxis.setLabel("Potência relativa (dB)");
        emptyStateOverlay.setVisible(true);
        emptyStateOverlay.setManaged(true);

        sessionIdValueLabel.setText(EMPTY_PLACEHOLDER);
        analysisIdValueLabel.setText(EMPTY_PLACEHOLDER);
        sourceKindValueLabel.setText(EMPTY_PLACEHOLDER);
        setStatusLabel(operationalStatusValueLabel, EMPTY_PLACEHOLDER, null);
        setStatusLabel(scientificOutcomeValueLabel, EMPTY_PLACEHOLDER, null);
        candidateValueLabel.setText(EMPTY_PLACEHOLDER);
        candidateValueLabel.getStyleClass().removeAll(STYLE_CANDIDATE_PRESENT, STYLE_CANDIDATE_ABSENT);
        candidateNoteLabel.setText("");
        candidateNoteLabel.setVisible(false);
        candidateNoteLabel.setManaged(false);
        qualitySummaryValueLabel.setText(EMPTY_PLACEHOLDER);
        unitsValueLabel.setText(EMPTY_PLACEHOLDER);
        sampleRateValueLabel.setText(EMPTY_PLACEHOLDER);
        fftSizeValueLabel.setText(EMPTY_PLACEHOLDER);
        centerFrequencyValueLabel.setText(EMPTY_PLACEHOLDER);
        processingParamsValueLabel.setText(EMPTY_PLACEHOLDER);
        pointCountValueLabel.setText(EMPTY_PLACEHOLDER);
        offsetRangeValueLabel.setText(EMPTY_PLACEHOLDER);
        schemaVersionValueLabel.setText(EMPTY_PLACEHOLDER);
        fileNameValueLabel.setText(EMPTY_PLACEHOLDER);

        sourceBadgeLabel.getStyleClass().removeAll(STYLE_BADGE_SYNTHETIC, STYLE_BADGE_FILE_IQ, STYLE_BADGE_NEUTRAL);
        sourceBadgeLabel.setText("SEM ESPECTRO CARREGADO");
        sourceBadgeLabel.getStyleClass().add(STYLE_BADGE_NEUTRAL);

        statusLabel.setText(statusMessage);
    }

    private void setActionsDisabled(boolean disabled) {
        openSpectrumButton.setDisable(disabled);
        openAnalysisButton.setDisable(disabled);
        if (importCatalogMenuButton != null) {
            importCatalogMenuButton.setDisable(disabled);
        }
    }

    private void setStatusLabel(Label label, String text, String styleClass) {
        label.getStyleClass().removeAll(STYLE_STATUS_OK, STYLE_STATUS_WARNING, STYLE_STATUS_ERROR);
        label.setText(text);
        if (styleClass != null) {
            label.getStyleClass().add(styleClass);
        }
    }

    private static String styleForOperationalStatus(OperationalStatus status) {
        return switch (status) {
            case OK -> STYLE_STATUS_OK;
            case DEGRADED -> STYLE_STATUS_WARNING;
            case FAILED -> STYLE_STATUS_ERROR;
        };
    }

    private static String styleForScientificOutcome(ScientificOutcome outcome) {
        return switch (outcome) {
            case CANDIDATE -> STYLE_STATUS_WARNING;
            case NO_CANDIDATE -> STYLE_STATUS_OK;
            case INCONCLUSIVE -> STYLE_STATUS_ERROR;
        };
    }

    private void showInfo(String message) {
        infoMessageLabel.setText(message);
        infoBanner.setVisible(true);
        infoBanner.setManaged(true);
    }

    private void hideInfo() {
        infoMessageLabel.setText("");
        infoBanner.setVisible(false);
        infoBanner.setManaged(false);
    }

    private void showError(String message) {
        hideInfo();
        errorMessageLabel.setText(message);
        errorBanner.setVisible(true);
        errorBanner.setManaged(true);
    }

    private void hideError() {
        errorMessageLabel.setText("");
        errorBanner.setVisible(false);
        errorBanner.setManaged(false);
    }
}

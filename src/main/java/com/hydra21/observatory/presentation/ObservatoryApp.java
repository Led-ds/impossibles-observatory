package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.JobCoordinator;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.application.ObservationHistoryService;
import com.hydra21.observatory.application.SpectrumComparisonService;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
import com.hydra21.observatory.infrastructure.LocalArtifactStore;
import com.hydra21.observatory.infrastructure.LocalProcessAdapter;
import com.hydra21.observatory.infrastructure.ObservatoryStorageConfig;
import com.hydra21.observatory.infrastructure.PropertiesModuleConfigStore;
import com.hydra21.observatory.infrastructure.SqliteCatalogRepository;
import com.hydra21.observatory.infrastructure.SqliteConnectionFactory;
import com.hydra21.observatory.infrastructure.SqliteProcessJobRepository;
import com.hydra21.observatory.infrastructure.SqliteSchemaMigrator;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Ponto de entrada JavaFX do instrumento desktop Impossibles-Observatory (Hydra21).
 *
 * <p>Compõe as camadas de domínio, aplicação e infraestrutura (incluindo migrações SQLite,
 * reconciliação de importações interrompidas e catálogo persistente) e aceita argumentos
 * opcionais {@code --storage=<dir>}, {@code --file=<arquivo.json>} ou {@code --analysis=<dir>}.</p>
 */
public class ObservatoryApp extends Application {

    private static final String FXML_RESOURCE = "/com/hydra21/observatory/presentation/main-view.fxml";
    private static final String CSS_RESOURCE = "/com/hydra21/observatory/presentation/observatory.css";

    private MainController mainController;

    @Override
    public void start(Stage primaryStage) throws IOException {
        URL fxmlUrl = getClass().getResource(FXML_RESOURCE);
        if (fxmlUrl == null) {
            throw new IllegalStateException("Recurso FXML não encontrado: " + FXML_RESOURCE);
        }

        FXMLLoader loader = new FXMLLoader(fxmlUrl);
        Parent root = loader.load();

        JsonSpectrumRepository spectrumRepository = new JsonSpectrumRepository();
        AnalysisPackageReader analysisPackageReader = new AnalysisPackageReader();
        LoadSpectrumUseCase loadSpectrumUseCase = new LoadSpectrumUseCase(spectrumRepository);
        LoadAnalysisPackageUseCase loadAnalysisPackageUseCase = new LoadAnalysisPackageUseCase(analysisPackageReader);

        ObservatoryStorageConfig storageConfig = resolveNamedParam("storage")
                .map(ObservatoryStorageConfig::new)
                .orElseGet(ObservatoryStorageConfig::resolveDefault);

        SqliteConnectionFactory connectionFactory = new SqliteConnectionFactory(storageConfig.databasePath());
        new SqliteSchemaMigrator(connectionFactory).migrate();

        SqliteCatalogRepository catalogRepository = new SqliteCatalogRepository(connectionFactory);
        LocalArtifactStore artifactStore = new LocalArtifactStore(storageConfig.artifactsRoot());
        CatalogService catalogService = new CatalogService(
                catalogRepository,
                artifactStore,
                analysisPackageReader,
                spectrumRepository,
                loadAnalysisPackageUseCase,
                loadSpectrumUseCase
        );
        catalogService.reconcileOnStartup();
        ObservationHistoryService historyService = new ObservationHistoryService(catalogRepository, artifactStore);
        SpectrumComparisonService comparisonService = new SpectrumComparisonService(catalogRepository, catalogService);
        JobCoordinator jobCoordinator = new JobCoordinator(
                new LocalProcessAdapter(),
                new SqliteProcessJobRepository(connectionFactory),
                catalogService,
                new PropertiesModuleConfigStore(storageConfig.rootDirectory())
        );
        jobCoordinator.reconcileInterruptedJobsOnStartup();

        mainController = loader.getController();
        mainController.setLoadSpectrumUseCase(loadSpectrumUseCase);
        mainController.setLoadAnalysisPackageUseCase(loadAnalysisPackageUseCase);
        mainController.setCatalogService(catalogService);
        mainController.setObservationHistoryService(historyService);
        mainController.setSpectrumComparisonService(comparisonService);
        mainController.setJobCoordinator(jobCoordinator);

        Scene scene = new Scene(root, 1400, 820);
        URL cssUrl = getClass().getResource(CSS_RESOURCE);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        primaryStage.setTitle("Impossibles-Observatory v0.6.0 — Hydra21");
        primaryStage.setMinWidth(1080);
        primaryStage.setMinHeight(660);
        primaryStage.setScene(scene);
        primaryStage.show();

        mainController.refreshCatalogAsync();
        mainController.loadOperationsStateAsync();

        if (resolveRawNamedParam("tab").map("operations"::equalsIgnoreCase).orElse(false)) {
            mainController.selectOperationsTab();
        }

        Optional<String> compareArg = resolveRawNamedParam("compare");
        if (compareArg.isPresent() && compareArg.get().contains(",")) {
            String[] pair = compareArg.get().split(",", 2);
            mainController.compareAnalysesAsync(pair[0].trim(), pair[1].trim(), true);
        } else {
            Optional<Path> initialAnalysis = resolveNamedParam("analysis");
            if (initialAnalysis.isPresent()) {
                mainController.loadAnalysisPackageAsync(initialAnalysis.get());
            } else {
                resolveInitialSpectrumFile().ifPresent(mainController::loadSpectrumAsync);
            }
        }
    }

    @Override
    public void stop() {
        if (mainController != null) {
            mainController.shutdown();
        }
    }

    private Optional<String> resolveRawNamedParam(String key) {
        Parameters params = getParameters();
        if (params == null) {
            return Optional.empty();
        }
        Map<String, String> named = params.getNamed();
        if (named.containsKey(key) && !named.get(key).isBlank()) {
            return Optional.of(named.get(key));
        }
        return Optional.empty();
    }

    private Optional<Path> resolveNamedParam(String key) {
        return resolveRawNamedParam(key).map(Path::of);
    }

    private Optional<Path> resolveInitialSpectrumFile() {
        Optional<Path> byFlag = resolveNamedParam("file");
        if (byFlag.isPresent()) {
            return byFlag;
        }
        Parameters params = getParameters();
        if (params == null) {
            return Optional.empty();
        }
        List<String> unnamed = params.getUnnamed();
        if (!unnamed.isEmpty() && !unnamed.getFirst().isBlank()) {
            return Optional.of(Path.of(unnamed.getFirst()));
        }
        return Optional.empty();
    }

    public static void main(String[] args) {
        launch(args);
    }
}

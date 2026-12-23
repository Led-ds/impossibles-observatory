package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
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
 * <p>Realiza a composição manual das camadas para os contratos {@code spectrum/v1} e
 * {@code analysis/1}, carrega a interface declarativa FXML/CSS e aceita argumentos opcionais
 * {@code --file=<arquivo.json>} ou {@code --analysis=<diretorio>}.</p>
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

        mainController = loader.getController();
        mainController.setLoadSpectrumUseCase(new LoadSpectrumUseCase(new JsonSpectrumRepository()));
        mainController.setLoadAnalysisPackageUseCase(new LoadAnalysisPackageUseCase(new AnalysisPackageReader()));

        Scene scene = new Scene(root, 1280, 780);
        URL cssUrl = getClass().getResource(CSS_RESOURCE);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        primaryStage.setTitle("Impossibles-Observatory — Hydra21");
        primaryStage.setMinWidth(1000);
        primaryStage.setMinHeight(640);
        primaryStage.setScene(scene);
        primaryStage.show();

        Optional<Path> initialAnalysis = resolveNamedParam("analysis");
        if (initialAnalysis.isPresent()) {
            mainController.loadAnalysisPackageAsync(initialAnalysis.get());
        } else {
            resolveInitialSpectrumFile().ifPresent(mainController::loadSpectrumAsync);
        }
    }

    @Override
    public void stop() {
        if (mainController != null) {
            mainController.shutdown();
        }
    }

    private Optional<Path> resolveNamedParam(String key) {
        Parameters params = getParameters();
        if (params == null) {
            return Optional.empty();
        }
        Map<String, String> named = params.getNamed();
        if (named.containsKey(key) && !named.get(key).isBlank()) {
            return Optional.of(Path.of(named.get(key)));
        }
        return Optional.empty();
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

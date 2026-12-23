package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.LoadSpectrumUseCase;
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

/**
 * Ponto de entrada JavaFX do instrumento desktop Impossibles-Observatory (Hydra21).
 *
 * <p>Realiza a composição manual das camadas ({@link JsonSpectrumRepository} ->
 * {@link LoadSpectrumUseCase} -> {@link MainController}), carrega a interface declarativa
 * FXML/CSS e aceita opcionalmente um arquivo inicial via {@code --file=<caminho>}.</p>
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
        LoadSpectrumUseCase loadSpectrumUseCase = new LoadSpectrumUseCase(new JsonSpectrumRepository());
        mainController.setLoadSpectrumUseCase(loadSpectrumUseCase);

        Scene scene = new Scene(root, 1200, 760);
        URL cssUrl = getClass().getResource(CSS_RESOURCE);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        primaryStage.setTitle("Impossibles-Observatory — Hydra21");
        primaryStage.setMinWidth(960);
        primaryStage.setMinHeight(620);
        primaryStage.setScene(scene);
        primaryStage.show();

        resolveInitialFile().ifPresent(mainController::loadSpectrumAsync);
    }

    @Override
    public void stop() {
        if (mainController != null) {
            mainController.shutdown();
        }
    }

    private java.util.Optional<Path> resolveInitialFile() {
        Parameters params = getParameters();
        if (params == null) {
            return java.util.Optional.empty();
        }
        Map<String, String> named = params.getNamed();
        if (named.containsKey("file") && !named.get("file").isBlank()) {
            return java.util.Optional.of(Path.of(named.get("file")));
        }
        List<String> unnamed = params.getUnnamed();
        if (!unnamed.isEmpty() && !unnamed.getFirst().isBlank()) {
            return java.util.Optional.of(Path.of(unnamed.getFirst()));
        }
        return java.util.Optional.empty();
    }

    public static void main(String[] args) {
        launch(args);
    }
}

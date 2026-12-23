package com.hydra21.observatory.presentation;

import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.Spectrum;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * Controlador JavaFX da janela principal do Impossibles-Observatory.
 *
 * <p>Orquestra a seleção de arquivos JSON locais, executa leitura e validação fora da
 * JavaFX Application Thread e aplica todas as atualizações visuais exclusivamente na
 * thread de interface. Em caso de erro, limpa imediatamente o gráfico e os metadados
 * anteriores para evitar que dados de outra sessão sejam interpretados como resultado atual.</p>
 */
public class MainController {

    private static final String EMPTY_PLACEHOLDER = "—";
    private static final String STYLE_BADGE_SYNTHETIC = "badge-synthetic";
    private static final String STYLE_BADGE_FILE_IQ = "badge-file-iq";
    private static final String STYLE_BADGE_NEUTRAL = "badge-neutral";
    private static final String STYLE_CANDIDATE_PRESENT = "candidate-present";
    private static final String STYLE_CANDIDATE_ABSENT = "candidate-absent";

    @FXML
    private Button openSpectrumButton;

    @FXML
    private Label sourceBadgeLabel;

    @FXML
    private Label statusLabel;

    @FXML
    private HBox errorBanner;

    @FXML
    private Label errorMessageLabel;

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
    private Label sourceKindValueLabel;

    @FXML
    private Label sampleRateValueLabel;

    @FXML
    private Label fftSizeValueLabel;

    @FXML
    private Label centerFrequencyValueLabel;

    @FXML
    private Label candidateValueLabel;

    @FXML
    private Label candidateNoteLabel;

    @FXML
    private Label pointCountValueLabel;

    @FXML
    private Label offsetRangeValueLabel;

    @FXML
    private Label schemaVersionValueLabel;

    @FXML
    private Label fileNameValueLabel;

    private LoadSpectrumUseCase loadSpectrumUseCase;
    // Executor dedicado em thread daemon para leitura e validação de disco sem travar a UI.
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "observatory-spectrum-loader");
        thread.setDaemon(true);
        return thread;
    });

    private Path lastDirectory;
    // Sequência monotônica que descarta callbacks atrasados durante trocas rápidas de arquivo.
    private long activeRequestId = 0L;
    private Task<Spectrum> activeTask;
    private Function<Window, Optional<Path>> filePrompt = this::showNativeFileChooser;

    public void setLoadSpectrumUseCase(LoadSpectrumUseCase loadSpectrumUseCase) {
        this.loadSpectrumUseCase = Objects.requireNonNull(loadSpectrumUseCase, "loadSpectrumUseCase não pode ser nulo");
    }

    /**
     * Permite substituir o seletor nativo em testes automatizados da interface.
     */
    void setFilePrompt(Function<Window, Optional<Path>> filePrompt) {
        this.filePrompt = Objects.requireNonNull(filePrompt, "filePrompt não pode ser nulo");
    }

    @FXML
    public void initialize() {
        spectrumChart.setAnimated(false);
        spectrumChart.setCreateSymbols(false);
        xAxis.setForceZeroInRange(false);
        yAxis.setForceZeroInRange(false);

        Path defaultFixturesDir = Path.of("fixtures").toAbsolutePath().normalize();
        if (Files.isDirectory(defaultFixturesDir)) {
            lastDirectory = defaultFixturesDir;
        }

        clearDisplayedSpectrum("Pronto. Clique em \"Abrir espectro\" para carregar um arquivo JSON local.");
        hideError();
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

    /**
     * Carrega e valida o arquivo de espectro em segundo plano, garantindo que apenas a requisição
     * mais recente atualize a interface gráfica na JavaFX Application Thread.
     *
     * @param filePath caminho do arquivo JSON a ser carregado
     */
    public void loadSpectrumAsync(Path filePath) {
        if (loadSpectrumUseCase == null) {
            throw new IllegalStateException("LoadSpectrumUseCase não configurado no MainController.");
        }

        if (activeTask != null && activeTask.isRunning()) {
            activeTask.cancel(true);
        }
        final long requestId = ++activeRequestId;

        hideError();
        openSpectrumButton.setDisable(true);
        statusLabel.setText("Carregando e validando " + filePath.getFileName() + "...");

        Task<Spectrum> loadTask = new Task<>() {
            @Override
            protected Spectrum call() {
                return loadSpectrumUseCase.execute(filePath);
            }
        };
        activeTask = loadTask;

        loadTask.setOnSucceeded(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            openSpectrumButton.setDisable(false);
            Spectrum spectrum = loadTask.getValue();
            renderSpectrum(spectrum, filePath);
        });

        loadTask.setOnFailed(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            openSpectrumButton.setDisable(false);
            Throwable error = loadTask.getException();
            String message = (error != null && error.getMessage() != null && !error.getMessage().isBlank())
                    ? error.getMessage()
                    : "Falha inesperada ao carregar o arquivo de espectro.";

            // Nunca manter gráfico ou metadados anteriores após falha de leitura/validação.
            clearDisplayedSpectrum("Falha ao carregar " + filePath.getFileName() + ".");
            showError("Não foi possível abrir \"" + filePath.getFileName() + "\": " + message);
        });

        loadTask.setOnCancelled(event -> {
            if (requestId != activeRequestId) {
                return;
            }
            openSpectrumButton.setDisable(false);
        });

        ioExecutor.submit(loadTask);
    }

    /**
     * Encerra o executor de I/O ao finalizar a aplicação.
     */
    public void shutdown() {
        ioExecutor.shutdownNow();
    }

    /**
     * Renderiza a curva espectral e os metadados preservando exatamente os valores recebidos do JSON.
     */
    private void renderSpectrum(Spectrum spectrum, Path filePath) {
        hideError();
        emptyStateOverlay.setVisible(false);
        emptyStateOverlay.setManaged(false);

        spectrumChart.getData().clear();

        XYChart.Series<Number, Number> spectrumSeries = new XYChart.Series<>();
        spectrumSeries.setName("Espectro (" + spectrum.sourceKind().displayLabel() + ")");

        List<Double> offsets = spectrum.offsetHz();
        List<Double> powers = spectrum.powerDbRelative();
        for (int i = 0; i < offsets.size(); i++) {
            spectrumSeries.getData().add(new XYChart.Data<>(offsets.get(i), powers.get(i)));
        }
        spectrumChart.getData().add(spectrumSeries);

        // Adiciona apenas uma linha vertical de referência visual para o candidato, sem alterar os dados do espectro.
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
        }

        sessionIdValueLabel.setText(spectrum.sessionId());
        sourceKindValueLabel.setText(spectrum.sourceKind().displayLabel()
                + " (" + spectrum.sourceKind().contractValue() + ")");
        sampleRateValueLabel.setText(SpectrumFormatter.formatSampleRateHz(spectrum.sampleRateHz()));
        fftSizeValueLabel.setText(SpectrumFormatter.formatFftSize(spectrum.fftSize()));
        centerFrequencyValueLabel.setText(SpectrumFormatter.formatCenterFrequency(spectrum.centerFrequencyHz()));
        pointCountValueLabel.setText(String.valueOf(spectrum.pointCount()));
        offsetRangeValueLabel.setText(SpectrumFormatter.formatOffsetRange(spectrum));
        schemaVersionValueLabel.setText(spectrum.schemaVersion());
        fileNameValueLabel.setText(filePath.getFileName().toString());

        updateSourceBadge(spectrum.sourceKind());
        updateCandidateSection(spectrum);

        statusLabel.setText("Sessão " + spectrum.sessionId() + " carregada (" + spectrum.pointCount() + " pontos).");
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

    private void updateCandidateSection(Spectrum spectrum) {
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

    private void clearDisplayedSpectrum(String statusMessage) {
        spectrumChart.getData().clear();
        emptyStateOverlay.setVisible(true);
        emptyStateOverlay.setManaged(true);

        sessionIdValueLabel.setText(EMPTY_PLACEHOLDER);
        sourceKindValueLabel.setText(EMPTY_PLACEHOLDER);
        sampleRateValueLabel.setText(EMPTY_PLACEHOLDER);
        fftSizeValueLabel.setText(EMPTY_PLACEHOLDER);
        centerFrequencyValueLabel.setText(EMPTY_PLACEHOLDER);
        candidateValueLabel.setText(EMPTY_PLACEHOLDER);
        candidateValueLabel.getStyleClass().removeAll(STYLE_CANDIDATE_PRESENT, STYLE_CANDIDATE_ABSENT);
        candidateNoteLabel.setText("");
        candidateNoteLabel.setVisible(false);
        candidateNoteLabel.setManaged(false);
        pointCountValueLabel.setText(EMPTY_PLACEHOLDER);
        offsetRangeValueLabel.setText(EMPTY_PLACEHOLDER);
        schemaVersionValueLabel.setText(EMPTY_PLACEHOLDER);
        fileNameValueLabel.setText(EMPTY_PLACEHOLDER);

        sourceBadgeLabel.getStyleClass().removeAll(STYLE_BADGE_SYNTHETIC, STYLE_BADGE_FILE_IQ, STYLE_BADGE_NEUTRAL);
        sourceBadgeLabel.setText("SEM ESPECTRO CARREGADO");
        sourceBadgeLabel.getStyleClass().add(STYLE_BADGE_NEUTRAL);

        statusLabel.setText(statusMessage);
    }

    private void showError(String message) {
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

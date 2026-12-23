package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.OrchestrationModels;
import com.hydra21.observatory.domain.SpectrumException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordenador de execução local dos módulos externos Herculoids-Capture (C++) e SpaceGhost-Spectrum (Python).
 *
 * <p>Garante:
 * <ul>
 *   <li>execução sequencial limitada a 1 job orquestrado por vez;</li>
 *   <li>diretórios exclusivos por execução;</li>
 *   <li>argumentos separados sem interpolação em shell;</li>
 *   <li>validação obrigatória de integridade e publicação do pacote (nunca confia apenas em exit code 0);</li>
 *   <li>reconciliação conservadora na inicialização verificando PID e {@code startInstant} sem encerrar
 *       processos desconhecidos e sem reiniciar automaticamente jobs interrompidos.</li>
 * </ul>
 * </p>
 */
public class JobCoordinator {

    private static final long DEFAULT_MAX_LOG_BYTES = 2L * 1024L * 1024L;
    private static final Duration CANCEL_GRACE_PERIOD = Duration.ofSeconds(3);

    private final ProcessRunnerPort processRunner;
    private final ProcessJobRepository jobRepository;
    private final CatalogService catalogService;
    private final ModuleConfigStore configStore;

    // Limita concorrência inicial a 1 execução orquestrada por vez.
    private final AtomicBoolean activeExecutionGuard = new AtomicBoolean(false);
    private final AtomicReference<ProcessRunnerPort.RunningProcess> activeProcessRef = new AtomicReference<>();

    public JobCoordinator(
            ProcessRunnerPort processRunner,
            ProcessJobRepository jobRepository,
            CatalogService catalogService,
            ModuleConfigStore configStore
    ) {
        this.processRunner = Objects.requireNonNull(processRunner, "processRunner não pode ser nulo");
        this.jobRepository = Objects.requireNonNull(jobRepository, "jobRepository não pode ser nulo");
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService não pode ser nulo");
        this.configStore = Objects.requireNonNull(configStore, "configStore não pode ser nulo");
    }

    public OrchestrationModels.ModulesConfig loadConfig() {
        return configStore.load();
    }

    public void saveConfig(OrchestrationModels.ModulesConfig config) {
        configStore.save(config);
    }

    public List<OrchestrationModels.ProcessJobRecord> listRecentJobs(int limit) {
        return jobRepository.listRecent(limit);
    }

    public boolean isJobRunning() {
        return activeExecutionGuard.get();
    }

    /**
     * Solicita cancelamento cooperativo do processo atualmente em execução, se houver.
     */
    public boolean cancelActiveJob() {
        ProcessRunnerPort.RunningProcess running = activeProcessRef.get();
        if (running == null) {
            return false;
        }
        running.cancelCooperatively(CANCEL_GRACE_PERIOD);
        return true;
    }

    /**
     * Verifica disponibilidade, permissões e versão/compatibilidade dos módulos configurados.
     */
    public List<OrchestrationModels.ModuleCheckResult> checkModules(OrchestrationModels.ModulesConfig config) {
        List<OrchestrationModels.ModuleCheckResult> results = new ArrayList<>();
        results.add(checkHerculoids(config));
        results.add(checkSpaceGhost(config));
        return results;
    }

    /**
     * Reconcilia jobs que permaneceram em {@code PENDING} ou {@code RUNNING} após encerramento abrupto.
     *
     * <p>Verifica PID e {@code startInstant} antes de qualquer inferência, nunca encerra processos
     * desconhecidos e nunca reinicia automaticamente jobs interrompidos.</p>
     */
    public int reconcileInterruptedJobsOnStartup() {
        List<OrchestrationModels.ProcessJobRecord> nonTerminal = jobRepository.findNonTerminalJobs();
        int reconciled = 0;
        String nowUtc = Instant.now().toString();

        for (OrchestrationModels.ProcessJobRecord job : nonTerminal) {
            boolean sameProcessStillAlive = false;
            if (job.processPid().isPresent() && job.processStartInstant().isPresent()) {
                long pid = job.processPid().get();
                String expectedStart = job.processStartInstant().get();
                sameProcessStillAlive = ProcessHandle.of(pid)
                        .filter(ProcessHandle::isAlive)
                        .flatMap(h -> h.info().startInstant())
                        .map(Instant::toString)
                        .map(expectedStart::equals)
                        .orElse(false);
            }

            if (sameProcessStillAlive) {
                // Processo comprovadamente igual ainda vivo — não encerrar nem sobrescrever estado.
                continue;
            }

            jobRepository.markTerminal(
                    job.jobId(),
                    OrchestrationModels.JobStatus.INTERRUPTED,
                    null,
                    job.sessionId().orElse(null),
                    job.analysisId().orElse(null),
                    nowUtc,
                    "Execução interrompida por encerramento da aplicação antes da conclusão; não reiniciada automaticamente."
            );
            reconciled++;
        }
        return reconciled;
    }

    /**
     * Executa reprodução de arquivo I/Q pelo Herculoids-Capture seguida de verificação obrigatória
     * ({@code verify --session <dir> --json}).
     */
    public OrchestrationModels.JobExecutionOutcome runCaptureReplay(
            OrchestrationModels.ModulesConfig config,
            Path iqFile,
            double sampleRateHz,
            String sessionId,
            Optional<Double> centerFrequencyHz
    ) {
        validateIqInput(iqFile, sampleRateHz);
        Path herculoids = validateExecutable(config.herculoidsExecutable(), "Herculoids-Capture");
        String effectiveSessionId = (sessionId == null || sessionId.isBlank())
                ? "sess-" + UUID.randomUUID().toString().substring(0, 8)
                : sessionId.trim();

        return executeExclusive(OrchestrationModels.JobType.CAPTURE_REPLAY, config, effectiveSessionId, null, (jobId, workDir, logFile) -> {
            Path sessionsRoot = workDir.resolve("sessions");
            List<String> replayCmd = buildHerculoidsReplayCommand(herculoids, iqFile, sessionsRoot, sampleRateHz, effectiveSessionId, centerFrequencyHz);
            OrchestrationModels.ProcessExecutionResult replayRes = runTrackedProcess(jobId, replayCmd, workDir, logFile, config);

            if (replayRes.cancelled() || replayRes.exitCode() == 130) {
                return finishJob(jobId, OrchestrationModels.JobStatus.CANCELLED, replayRes.exitCode(), effectiveSessionId, null,
                        "Reprodução cancelada cooperativamente.", Optional.empty(), logFile);
            }
            if (replayRes.timedOut()) {
                return finishJob(jobId, OrchestrationModels.JobStatus.TIMED_OUT, replayRes.exitCode(), effectiveSessionId, null,
                        "Timeout atingido na reprodução Herculoids-Capture.", Optional.empty(), logFile);
            }
            if (replayRes.exitCode() != 0) {
                return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, replayRes.exitCode(), effectiveSessionId, null,
                        "Herculoids-Capture falhou com código " + replayRes.exitCode() + ".", Optional.empty(), logFile);
            }

            // Código 0 não basta: verifica obrigatoriamente a sessão publicada via `verify`.
            Path sessionDir = sessionsRoot.resolve(effectiveSessionId);
            if (!Files.isDirectory(sessionDir) || !Files.isRegularFile(sessionDir.resolve("manifest.json"))) {
                return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, replayRes.exitCode(), effectiveSessionId, null,
                        "Processo retornou 0, mas o pacote de captura/manifest.json não foi publicado.", Optional.empty(), logFile);
            }

            Path verifyLog = workDir.resolve("verify.log");
            List<String> verifyCmd = List.of(herculoids.toString(), "verify", "--session", sessionDir.toString(), "--json");
            OrchestrationModels.ProcessExecutionResult verifyRes = runTrackedProcess(jobId, verifyCmd, workDir, verifyLog, config);
            if (verifyRes.exitCode() != 0) {
                return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, verifyRes.exitCode(), effectiveSessionId, null,
                        "Verificação de integridade do pacote de captura falhou (exit " + verifyRes.exitCode() + ").", Optional.empty(), verifyLog);
            }

            return finishJob(jobId, OrchestrationModels.JobStatus.SUCCEEDED, 0, effectiveSessionId, null, null, Optional.empty(), logFile);
        });
    }

    /**
     * Executa análise científica {@code analysis/1} pelo SpaceGhost-Spectrum sobre uma sessão SigMF
     * e importa o resultado validado ao catálogo SQLite.
     */
    public OrchestrationModels.JobExecutionOutcome runScientificAnalysis(
            OrchestrationModels.ModulesConfig config,
            Path sessionDir,
            String analysisId,
            int fftSize,
            Optional<String> reprocessOf
    ) {
        if (sessionDir == null || !Files.isDirectory(sessionDir)) {
            throw new SpectrumException("Diretório de sessão inválido para análise: " + sessionDir);
        }
        if (fftSize < 2) {
            throw new SpectrumException("fft_size deve ser >= 2.");
        }
        Path pythonExec = validateExecutable(config.spaceGhostPythonExecutable(), "SpaceGhost-Spectrum (Python)");
        String effectiveAnalysisId = (analysisId == null || analysisId.isBlank())
                ? "an-" + UUID.randomUUID().toString().substring(0, 8)
                : analysisId.trim();

        return executeExclusive(OrchestrationModels.JobType.SCIENTIFIC_ANALYSIS, config, null, effectiveAnalysisId, (jobId, workDir, logFile) -> {
            Path analysisOutRoot = workDir.resolve("analysis_out");
            List<String> cmd = buildSpaceGhostCommand(pythonExec, sessionDir, analysisOutRoot, effectiveAnalysisId, fftSize, reprocessOf);
            OrchestrationModels.ProcessExecutionResult res = runTrackedProcess(jobId, cmd, workDir, logFile, config);

            if (res.cancelled() || res.exitCode() == 5) {
                return finishJob(jobId, OrchestrationModels.JobStatus.CANCELLED, res.exitCode(), null, effectiveAnalysisId,
                        "Análise cancelada cooperativamente.", Optional.empty(), logFile);
            }
            if (res.timedOut()) {
                return finishJob(jobId, OrchestrationModels.JobStatus.TIMED_OUT, res.exitCode(), null, effectiveAnalysisId,
                        "Timeout atingido na análise SpaceGhost-Spectrum.", Optional.empty(), logFile);
            }
            if (res.exitCode() != 0) {
                return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, res.exitCode(), null, effectiveAnalysisId,
                        "SpaceGhost-Spectrum falhou com código " + res.exitCode() + ".", Optional.empty(), logFile);
            }

            // Código 0 não basta: valida e importa obrigatoriamente o pacote analysis/1 publicado.
            Path publishedPackageDir = analysisOutRoot.resolve(effectiveAnalysisId);
            if (!Files.isDirectory(publishedPackageDir) || !Files.isRegularFile(publishedPackageDir.resolve("analysis-manifest.json"))) {
                return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, res.exitCode(), null, effectiveAnalysisId,
                        "Processo retornou 0, mas o pacote analysis/1 não foi publicado em '" + publishedPackageDir + "'.", Optional.empty(), logFile);
            }

            try {
                CatalogModels.ImportResult imported = catalogService.importAnalysisPackage(publishedPackageDir);
                return finishJob(
                        jobId,
                        OrchestrationModels.JobStatus.SUCCEEDED,
                        0,
                        imported.entry().sessionId(),
                        imported.entry().analysisId(),
                        null,
                        Optional.of(imported),
                        logFile
                );
            } catch (RuntimeException validationOrImportError) {
                return finishJob(
                        jobId,
                        OrchestrationModels.JobStatus.FAILED,
                        res.exitCode(),
                        null,
                        effectiveAnalysisId,
                        "Pacote publicado falhou na validação/importação: " + validationOrImportError.getMessage(),
                        Optional.empty(),
                        logFile
                );
            }
        });
    }

    /**
     * Encadeia reprodução (Herculoids-Capture + verify) -> análise científica (SpaceGhost-Spectrum)
     * -> validação e importação ao catálogo SQLite.
     */
    public OrchestrationModels.JobExecutionOutcome runReplayAndAnalysisPipeline(
            OrchestrationModels.ModulesConfig config,
            Path iqFile,
            double sampleRateHz,
            String sessionId,
            String analysisId,
            int fftSize,
            Optional<Double> centerFrequencyHz
    ) {
        validateIqInput(iqFile, sampleRateHz);
        if (fftSize < 2) {
            throw new SpectrumException("fft_size deve ser >= 2.");
        }
        Path herculoids = validateExecutable(config.herculoidsExecutable(), "Herculoids-Capture");
        Path pythonExec = validateExecutable(config.spaceGhostPythonExecutable(), "SpaceGhost-Spectrum (Python)");

        String effectiveSessionId = (sessionId == null || sessionId.isBlank())
                ? "sess-" + UUID.randomUUID().toString().substring(0, 8)
                : sessionId.trim();
        String effectiveAnalysisId = (analysisId == null || analysisId.isBlank())
                ? "an-" + UUID.randomUUID().toString().substring(0, 8)
                : analysisId.trim();

        return executeExclusive(OrchestrationModels.JobType.PIPELINE_REPLAY_AND_ANALYSIS, config, effectiveSessionId, effectiveAnalysisId,
                (jobId, workDir, logFile) -> {
                    Path sessionsRoot = workDir.resolve("sessions");
                    Path replayLog = workDir.resolve("01-replay.log");
                    List<String> replayCmd = buildHerculoidsReplayCommand(herculoids, iqFile, sessionsRoot, sampleRateHz, effectiveSessionId, centerFrequencyHz);
                    OrchestrationModels.ProcessExecutionResult replayRes = runTrackedProcess(jobId, replayCmd, workDir, replayLog, config);

                    if (replayRes.cancelled() || replayRes.exitCode() == 130) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.CANCELLED, replayRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Pipeline cancelado na etapa de reprodução.", Optional.empty(), replayLog);
                    }
                    if (replayRes.timedOut()) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.TIMED_OUT, replayRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Timeout na etapa de reprodução Herculoids-Capture.", Optional.empty(), replayLog);
                    }
                    if (replayRes.exitCode() != 0) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, replayRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Etapa Herculoids-Capture falhou (exit " + replayRes.exitCode() + ").", Optional.empty(), replayLog);
                    }

                    Path sessionDir = sessionsRoot.resolve(effectiveSessionId);
                    Path verifyLog = workDir.resolve("02-verify.log");
                    OrchestrationModels.ProcessExecutionResult verifyRes = runTrackedProcess(
                            jobId,
                            List.of(herculoids.toString(), "verify", "--session", sessionDir.toString(), "--json"),
                            workDir,
                            verifyLog,
                            config
                    );
                    if (verifyRes.exitCode() != 0) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, verifyRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Verificação da captura falhou (exit " + verifyRes.exitCode() + ").", Optional.empty(), verifyLog);
                    }

                    Path analysisOutRoot = workDir.resolve("analysis_out");
                    List<String> analyzeCmd = buildSpaceGhostCommand(pythonExec, sessionDir, analysisOutRoot, effectiveAnalysisId, fftSize, Optional.empty());
                    OrchestrationModels.ProcessExecutionResult analyzeRes = runTrackedProcess(jobId, analyzeCmd, workDir, logFile, config);

                    if (analyzeRes.cancelled() || analyzeRes.exitCode() == 5) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.CANCELLED, analyzeRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Pipeline cancelado na etapa SpaceGhost-Spectrum.", Optional.empty(), logFile);
                    }
                    if (analyzeRes.timedOut()) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.TIMED_OUT, analyzeRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Timeout na etapa SpaceGhost-Spectrum.", Optional.empty(), logFile);
                    }
                    if (analyzeRes.exitCode() != 0) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, analyzeRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "SpaceGhost-Spectrum falhou (exit " + analyzeRes.exitCode() + ").", Optional.empty(), logFile);
                    }

                    Path publishedPkg = analysisOutRoot.resolve(effectiveAnalysisId);
                    if (!Files.isDirectory(publishedPkg) || !Files.isRegularFile(publishedPkg.resolve("analysis-manifest.json"))) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, analyzeRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "SpaceGhost retornou 0, mas nenhum pacote analysis/1 válido foi publicado.", Optional.empty(), logFile);
                    }

                    try {
                        CatalogModels.ImportResult imported = catalogService.importAnalysisPackage(publishedPkg);
                        return finishJob(
                                jobId,
                                OrchestrationModels.JobStatus.SUCCEEDED,
                                0,
                                imported.entry().sessionId(),
                                imported.entry().analysisId(),
                                null,
                                Optional.of(imported),
                                logFile
                        );
                    } catch (RuntimeException e) {
                        return finishJob(jobId, OrchestrationModels.JobStatus.FAILED, analyzeRes.exitCode(), effectiveSessionId, effectiveAnalysisId,
                                "Falha ao validar/importar pacote analysis/1: " + e.getMessage(), Optional.empty(), logFile);
                    }
                });
    }

    private OrchestrationModels.JobExecutionOutcome executeExclusive(
            OrchestrationModels.JobType type,
            OrchestrationModels.ModulesConfig config,
            String sessionId,
            String analysisId,
            JobBody body
    ) {
        if (!activeExecutionGuard.compareAndSet(false, true)) {
            throw new SpectrumException(
                    "Já existe uma execução orquestrada em andamento. Aguarde a conclusão ou cancele o job ativo."
            );
        }

        String jobId = "job-" + UUID.randomUUID().toString().substring(0, 10);
        Path baseOut = Path.of(config.workspaceOutputDir()).toAbsolutePath().normalize();
        Path workDir = baseOut.resolve(jobId);
        Path logFile = workDir.resolve("job.log");
        String createdAt = Instant.now().toString();

        try {
            Files.createDirectories(workDir);
        } catch (IOException e) {
            activeExecutionGuard.set(false);
            throw new SpectrumException("Não foi possível criar diretório exclusivo do job: " + e.getMessage(), e);
        }

        jobRepository.insert(new OrchestrationModels.ProcessJobRecord(
                jobId,
                type,
                OrchestrationModels.JobStatus.PENDING,
                type.name(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.ofNullable(sessionId),
                Optional.ofNullable(analysisId),
                workDir.toString(),
                logFile.toString(),
                createdAt,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()
        ));

        try {
            return body.run(jobId, workDir, logFile);
        } catch (RuntimeException e) {
            jobRepository.markTerminal(jobId, OrchestrationModels.JobStatus.FAILED, null, sessionId, analysisId,
                    Instant.now().toString(), e.getMessage());
            throw e;
        } finally {
            activeProcessRef.set(null);
            activeExecutionGuard.set(false);
        }
    }

    private OrchestrationModels.ProcessExecutionResult runTrackedProcess(
            String jobId,
            List<String> command,
            Path workDir,
            Path logFile,
            OrchestrationModels.ModulesConfig config
    ) {
        Duration timeout = Duration.ofSeconds(Math.max(5, config.defaultTimeoutSeconds()));
        OrchestrationModels.ProcessExecutionSpec spec = new OrchestrationModels.ProcessExecutionSpec(
                command, workDir, logFile, timeout, DEFAULT_MAX_LOG_BYTES
        );
        ProcessRunnerPort.RunningProcess running = processRunner.start(spec);
        activeProcessRef.set(running);
        jobRepository.markRunning(
                jobId,
                running.pid().orElse(null),
                running.startInstantUtc().orElse(null),
                Instant.now().toString()
        );
        try {
            return running.awaitCompletion();
        } finally {
            activeProcessRef.set(null);
        }
    }

    private OrchestrationModels.JobExecutionOutcome finishJob(
            String jobId,
            OrchestrationModels.JobStatus status,
            Integer exitCode,
            String sessionId,
            String analysisId,
            String failureReason,
            Optional<CatalogModels.ImportResult> importResult,
            Path logFile
    ) {
        jobRepository.markTerminal(jobId, status, exitCode, sessionId, analysisId, Instant.now().toString(), failureReason);
        OrchestrationModels.ProcessJobRecord updated = jobRepository.findById(jobId).orElseThrow();
        return new OrchestrationModels.JobExecutionOutcome(updated, importResult, readLogExcerpt(logFile));
    }

    private OrchestrationModels.ModuleCheckResult checkHerculoids(OrchestrationModels.ModulesConfig config) {
        String rawPath = config.herculoidsExecutable();
        if (rawPath == null || rawPath.isBlank()) {
            return new OrchestrationModels.ModuleCheckResult(
                    "Herculoids-Capture", OrchestrationModels.ModuleAvailability.UNAVAILABLE,
                    Optional.empty(), "Caminho não configurado."
            );
        }
        Path exec = Path.of(rawPath);
        if (!Files.exists(exec) || !Files.isRegularFile(exec) || !Files.isExecutable(exec)) {
            return new OrchestrationModels.ModuleCheckResult(
                    "Herculoids-Capture", OrchestrationModels.ModuleAvailability.UNAVAILABLE,
                    Optional.empty(), "Executável ausente ou sem permissão de execução."
            );
        }
        try {
            Path tempLog = Files.createTempFile("hc-check-", ".log");
            try {
                OrchestrationModels.ProcessExecutionResult res = processRunner.start(
                        new OrchestrationModels.ProcessExecutionSpec(
                                List.of(exec.toString(), "--help"), exec.getParent(), tempLog, Duration.ofSeconds(10), 65536
                        )
                ).awaitCompletion();
                String combined = (res.stdoutTail() + "\n" + res.stderrTail()).trim();
                if (res.exitCode() == 0 && combined.contains("Herculoids-Capture")) {
                    String firstLine = combined.lines().findFirst().orElse("Herculoids-Capture");
                    return new OrchestrationModels.ModuleCheckResult(
                            "Herculoids-Capture", OrchestrationModels.ModuleAvailability.AVAILABLE,
                            Optional.of(firstLine), "CLI validada (--help)."
                    );
                }
                return new OrchestrationModels.ModuleCheckResult(
                        "Herculoids-Capture", OrchestrationModels.ModuleAvailability.INCOMPATIBLE,
                        Optional.empty(), "Executável respondeu de forma inesperada (exit " + res.exitCode() + ")."
                );
            } finally {
                Files.deleteIfExists(tempLog);
            }
        } catch (Exception e) {
            return new OrchestrationModels.ModuleCheckResult(
                    "Herculoids-Capture", OrchestrationModels.ModuleAvailability.INCOMPATIBLE,
                    Optional.empty(), "Falha ao consultar CLI: " + e.getMessage()
            );
        }
    }

    private OrchestrationModels.ModuleCheckResult checkSpaceGhost(OrchestrationModels.ModulesConfig config) {
        String rawPath = config.spaceGhostPythonExecutable();
        if (rawPath == null || rawPath.isBlank()) {
            return new OrchestrationModels.ModuleCheckResult(
                    "SpaceGhost-Spectrum", OrchestrationModels.ModuleAvailability.UNAVAILABLE,
                    Optional.empty(), "Interpretador Python não configurado."
            );
        }
        Path python = Path.of(rawPath);
        if (!Files.exists(python) || !Files.isRegularFile(python) || !Files.isExecutable(python)) {
            return new OrchestrationModels.ModuleCheckResult(
                    "SpaceGhost-Spectrum", OrchestrationModels.ModuleAvailability.UNAVAILABLE,
                    Optional.empty(), "Interpretador ausente ou sem permissão de execução."
            );
        }
        try {
            Path tempLog = Files.createTempFile("sg-check-", ".log");
            try {
                OrchestrationModels.ProcessExecutionResult res = processRunner.start(
                        new OrchestrationModels.ProcessExecutionSpec(
                                List.of(python.toString(), "-c",
                                        "import importlib.metadata as m, spaceghost_spectrum; print(m.version('spaceghost-spectrum'))"),
                                python.getParent(), tempLog, Duration.ofSeconds(10), 65536
                        )
                ).awaitCompletion();
                String out = res.stdoutTail().trim();
                if (res.exitCode() == 0 && !out.isBlank()) {
                    return new OrchestrationModels.ModuleCheckResult(
                            "SpaceGhost-Spectrum", OrchestrationModels.ModuleAvailability.AVAILABLE,
                            Optional.of("spaceghost-spectrum " + out), "Pacote Python validado no ambiente."
                    );
                }
                return new OrchestrationModels.ModuleCheckResult(
                        "SpaceGhost-Spectrum", OrchestrationModels.ModuleAvailability.INCOMPATIBLE,
                        Optional.empty(), "Pacote spaceghost_spectrum não disponível neste Python (exit " + res.exitCode() + ")."
                );
            } finally {
                Files.deleteIfExists(tempLog);
            }
        } catch (Exception e) {
            return new OrchestrationModels.ModuleCheckResult(
                    "SpaceGhost-Spectrum", OrchestrationModels.ModuleAvailability.INCOMPATIBLE,
                    Optional.empty(), "Falha ao consultar Python: " + e.getMessage()
            );
        }
    }

    private static List<String> buildHerculoidsReplayCommand(
            Path herculoids, Path iqFile, Path sessionsRoot, double sampleRateHz,
            String sessionId, Optional<Double> centerFrequencyHz
    ) {
        List<String> cmd = new ArrayList<>();
        cmd.add(herculoids.toString());
        cmd.add("replay");
        cmd.add("--input");
        cmd.add(iqFile.toAbsolutePath().normalize().toString());
        cmd.add("--output");
        cmd.add(sessionsRoot.toAbsolutePath().normalize().toString());
        cmd.add("--sample-rate");
        cmd.add(String.valueOf(sampleRateHz));
        cmd.add("--session-id");
        cmd.add(sessionId);
        cmd.add("--contract-version");
        cmd.add("capture/1");
        if (centerFrequencyHz != null && centerFrequencyHz.isPresent()) {
            cmd.add("--center-freq");
            cmd.add(String.valueOf(centerFrequencyHz.get()));
        }
        cmd.add("--json");
        return cmd;
    }

    private static List<String> buildSpaceGhostCommand(
            Path pythonExec, Path sessionDir, Path outputDir, String analysisId,
            int fftSize, Optional<String> reprocessOf
    ) {
        List<String> cmd = new ArrayList<>();
        cmd.add(pythonExec.toString());
        cmd.add("-m");
        cmd.add("spaceghost_spectrum.cli");
        cmd.add("analyze-scientific");
        cmd.add("--session-dir");
        cmd.add(sessionDir.toAbsolutePath().normalize().toString());
        cmd.add("--output-dir");
        cmd.add(outputDir.toAbsolutePath().normalize().toString());
        cmd.add("--analysis-id");
        cmd.add(analysisId);
        cmd.add("--fft-size");
        cmd.add(String.valueOf(fftSize));
        if (reprocessOf != null && reprocessOf.isPresent() && !reprocessOf.get().isBlank()) {
            cmd.add("--reprocess-of");
            cmd.add(reprocessOf.get().trim());
        }
        return cmd;
    }

    private static Path validateExecutable(String pathStr, String label) {
        if (pathStr == null || pathStr.isBlank()) {
            throw new SpectrumException("Executável não configurado para " + label + ".");
        }
        Path path = Path.of(pathStr).toAbsolutePath().normalize();
        if (!Files.exists(path) || !Files.isRegularFile(path) || !Files.isExecutable(path)) {
            throw new SpectrumException("Executável inválido ou sem permissão para " + label + ": " + path);
        }
        return path;
    }

    private static void validateIqInput(Path iqFile, double sampleRateHz) {
        if (iqFile == null || !Files.exists(iqFile) || !Files.isRegularFile(iqFile)) {
            throw new SpectrumException("Arquivo I/Q inválido ou não encontrado: " + iqFile);
        }
        if (!Double.isFinite(sampleRateHz) || sampleRateHz <= 0.0) {
            throw new SpectrumException("Taxa de amostragem deve ser um número finito positivo.");
        }
    }

    private static String readLogExcerpt(Path logFile) {
        if (logFile == null || !Files.exists(logFile)) {
            return "";
        }
        try {
            byte[] bytes = Files.readAllBytes(logFile);
            int max = Math.min(bytes.length, 4096);
            int start = bytes.length - max;
            return new String(bytes, start, max, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "(não foi possível ler log: " + e.getMessage() + ")";
        }
    }

    @FunctionalInterface
    private interface JobBody {
        OrchestrationModels.JobExecutionOutcome run(String jobId, Path workDir, Path logFile);
    }
}

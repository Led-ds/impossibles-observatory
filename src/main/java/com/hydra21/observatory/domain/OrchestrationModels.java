package com.hydra21.observatory.domain;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Modelos imutáveis de orquestração local de módulos externos (Herculoids-Capture e SpaceGhost-Spectrum — IO-005).
 *
 * <p>Mantém separação estrita entre estados do job de orquestração ({@link JobStatus}) e
 * os estados operacional ({@link OperationalStatus}) e científico ({@link ScientificOutcome})
 * produzidos pelos módulos externos.</p>
 */
public final class OrchestrationModels {

    private OrchestrationModels() {
    }

    public enum JobType {
        CAPTURE_REPLAY,
        SCIENTIFIC_ANALYSIS,
        PIPELINE_REPLAY_AND_ANALYSIS
    }

    public enum JobStatus {
        PENDING,
        RUNNING,
        SUCCEEDED,
        FAILED,
        CANCELLED,
        TIMED_OUT,
        INTERRUPTED;

        public boolean isTerminal() {
            return this != PENDING && this != RUNNING;
        }
    }

    public enum ModuleAvailability {
        AVAILABLE("Disponível"),
        UNAVAILABLE("Indisponível"),
        INCOMPATIBLE("Incompatível");

        private final String displayLabel;

        ModuleAvailability(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    /**
     * Configuração local persistida dos executáveis e diretórios de trabalho dos módulos externos.
     */
    public record ModulesConfig(
            String herculoidsExecutable,
            String spaceGhostPythonExecutable,
            String workspaceOutputDir,
            int defaultTimeoutSeconds
    ) {
        public static ModulesConfig empty(Path defaultWorkDir) {
            return new ModulesConfig("", "", defaultWorkDir.toAbsolutePath().normalize().toString(), 120);
        }
    }

    /**
     * Resultado da verificação de disponibilidade e versão de um módulo externo configurado.
     */
    public record ModuleCheckResult(
            String moduleName,
            ModuleAvailability availability,
            Optional<String> versionInfo,
            String detail
    ) {
    }

    /**
     * Especificação de execução de processo local sem shell (argumentos separados).
     */
    public record ProcessExecutionSpec(
            List<String> command,
            Path workingDirectory,
            Path logFile,
            Duration timeout,
            long maxLogBytes
    ) {
        public ProcessExecutionSpec {
            command = List.copyOf(command);
        }
    }

    /**
     * Resultado final da execução de um processo externo local.
     */
    public record ProcessExecutionResult(
            int exitCode,
            boolean timedOut,
            boolean cancelled,
            Optional<Long> pid,
            Optional<String> startInstantUtc,
            String stdoutTail,
            String stderrTail,
            Path logFile
    ) {
    }

    /**
     * Registro persistido de um job orquestrado na tabela {@code process_job}.
     */
    public record ProcessJobRecord(
            String jobId,
            JobType jobType,
            JobStatus jobStatus,
            String commandLine,
            Optional<String> parametersJson,
            Optional<String> moduleVersion,
            Optional<Long> processPid,
            Optional<String> processStartInstant,
            Optional<String> sessionId,
            Optional<String> analysisId,
            String workDir,
            String logFilePath,
            String createdAtUtc,
            Optional<String> startedAtUtc,
            Optional<String> endedAtUtc,
            Optional<Integer> exitCode,
            Optional<String> failureReason
    ) {
    }

    /**
     * Resultado consolidado de uma execução coordenada pelo {@code JobCoordinator}.
     */
    public record JobExecutionOutcome(
            ProcessJobRecord job,
            Optional<CatalogModels.ImportResult> catalogImport,
            String logExcerpt
    ) {
    }
}

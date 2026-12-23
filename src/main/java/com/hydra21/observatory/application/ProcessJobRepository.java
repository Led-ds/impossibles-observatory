package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.OrchestrationModels;

import java.util.List;
import java.util.Optional;

/**
 * Porta de persistência dos jobs orquestrados ({@code process_job}).
 */
public interface ProcessJobRepository {

    void insert(OrchestrationModels.ProcessJobRecord job);

    void markRunning(String jobId, Long pid, String processStartInstant, String startedAtUtc);

    void markTerminal(
            String jobId,
            OrchestrationModels.JobStatus status,
            Integer exitCode,
            String sessionId,
            String analysisId,
            String endedAtUtc,
            String failureReason
    );

    Optional<OrchestrationModels.ProcessJobRecord> findById(String jobId);

    List<OrchestrationModels.ProcessJobRecord> listRecent(int limit);

    List<OrchestrationModels.ProcessJobRecord> findNonTerminalJobs();
}

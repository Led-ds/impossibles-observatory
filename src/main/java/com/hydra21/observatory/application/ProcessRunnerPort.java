package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.OrchestrationModels;

import java.time.Duration;
import java.util.Optional;

/**
 * Porta de execução de processos externos locais com argumentos separados (sem shell),
 * drenagem assíncrona de stdout/stderr, timeout e cancelamento cooperativo.
 */
public interface ProcessRunnerPort {

    /**
     * Inicia um processo externo local sem interpolação em shell.
     */
    RunningProcess start(OrchestrationModels.ProcessExecutionSpec spec);

    /**
     * Handle de controle de um processo em execução.
     */
    interface RunningProcess {

        Optional<Long> pid();

        Optional<String> startInstantUtc();

        /**
         * Solicita encerramento cooperativo (SIGTERM) com escalonamento para encerramento forçado
         * após o prazo de graça.
         */
        void cancelCooperatively(Duration gracePeriod);

        /**
         * Aguarda a conclusão do processo respeitando o timeout configurado na especificação.
         */
        OrchestrationModels.ProcessExecutionResult awaitCompletion();
    }
}

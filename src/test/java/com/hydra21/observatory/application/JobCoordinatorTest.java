package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.OrchestrationModels;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.AnalysisPackageTestSupport;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
import com.hydra21.observatory.infrastructure.LocalArtifactStore;
import com.hydra21.observatory.infrastructure.LocalProcessAdapter;
import com.hydra21.observatory.infrastructure.ObservatoryStorageConfig;
import com.hydra21.observatory.infrastructure.PropertiesModuleConfigStore;
import com.hydra21.observatory.infrastructure.SqliteCatalogRepository;
import com.hydra21.observatory.infrastructure.SqliteConnectionFactory;
import com.hydra21.observatory.infrastructure.SqliteProcessJobRepository;
import com.hydra21.observatory.infrastructure.SqliteSchemaMigrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes abrangentes da entrega IO-005 (Orquestração): processos simulados controlados,
 * executável ausente, argumentos inválidos, falha, timeout, cancelamento, stdout/stderr volumosos
 * sem deadlock, bloqueio de concorrência, exit 0 sem pacote válido, pacote adulterado,
 * preservação de análise INCONCLUSIVE e reconciliação após interrupção.
 */
class JobCoordinatorTest {

    private record Stack(
            JobCoordinator coordinator,
            CatalogService catalogService,
            SqliteProcessJobRepository jobRepository,
            Path storageRoot
    ) {
    }

    private Stack createStack(Path storageRoot) {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storageRoot);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        SqliteCatalogRepository catRepo = new SqliteCatalogRepository(factory);
        LocalArtifactStore store = new LocalArtifactStore(cfg.artifactsRoot());
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        CatalogService catalogService = new CatalogService(
                catRepo, store, reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );
        SqliteProcessJobRepository jobRepo = new SqliteProcessJobRepository(factory);
        JobCoordinator coordinator = new JobCoordinator(
                new LocalProcessAdapter(),
                jobRepo,
                catalogService,
                new PropertiesModuleConfigStore(storageRoot)
        );
        return new Stack(coordinator, catalogService, jobRepo, storageRoot);
    }

    private Path createExecutableScript(Path path, String scriptBody) throws IOException {
        Files.writeString(path, "#!/usr/bin/env bash\nset -euo pipefail\n" + scriptBody + "\n", StandardCharsets.UTF_8);
        assertTrue(path.toFile().setExecutable(true));
        return path;
    }

    @Test
    void shouldDrainVoluminousStdoutAndStderrWithoutDeadlockAndTruncateLog(@TempDir Path tempDir) throws IOException {
        Path script = createExecutableScript(tempDir.resolve("noisy.sh"), """
                for i in $(seq 1 400); do
                  printf 'OUT-%04d-XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX\\n' "$i"
                  printf 'ERR-%04d-YYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYYY\\n' "$i" >&2
                done
                """);
        Path logFile = tempDir.resolve("noisy.log");
        LocalProcessAdapter adapter = new LocalProcessAdapter();
        OrchestrationModels.ProcessExecutionResult res = adapter.start(
                new OrchestrationModels.ProcessExecutionSpec(
                        List.of(script.toString()), tempDir, logFile, Duration.ofSeconds(15), 4096
                )
        ).awaitCompletion();

        assertEquals(0, res.exitCode());
        assertFalse(res.timedOut());
        assertTrue(Files.exists(logFile));
        assertTrue(Files.size(logFile) <= 4200, "Log deve respeitar limite configurado com aviso de truncamento");
        assertTrue(Files.readString(logFile).contains("LOG TRUNCADO"));
    }

    @Test
    void shouldHandleTimeoutAndCooperativeCancellation(@TempDir Path tempDir) throws Exception {
        Path sleepScript = createExecutableScript(tempDir.resolve("sleep.sh"), "sleep 10");
        LocalProcessAdapter adapter = new LocalProcessAdapter();

        // 1) Timeout
        OrchestrationModels.ProcessExecutionResult timeoutRes = adapter.start(
                new OrchestrationModels.ProcessExecutionSpec(
                        List.of(sleepScript.toString()), tempDir, tempDir.resolve("to.log"), Duration.ofMillis(400), 4096
                )
        ).awaitCompletion();
        assertTrue(timeoutRes.timedOut());

        // 2) Cancelamento cooperativo
        ProcessRunnerPort.RunningProcess running = adapter.start(
                new OrchestrationModels.ProcessExecutionSpec(
                        List.of(sleepScript.toString()), tempDir, tempDir.resolve("cancel.log"), Duration.ofSeconds(15), 4096
                )
        );
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(250);
            } catch (InterruptedException ignored) {
            }
            running.cancelCooperatively(Duration.ofSeconds(1));
        });
        canceller.start();
        OrchestrationModels.ProcessExecutionResult cancelRes = running.awaitCompletion();
        canceller.join(3000);
        assertTrue(cancelRes.cancelled());
    }

    @Test
    void shouldRejectMissingExecutableInvalidArgsAndZeroExitWithoutPublishedPackage(@TempDir Path tempDir) throws IOException {
        Stack stack = createStack(tempDir.resolve("storage"));
        Path sessionDir = Files.createDirectories(tempDir.resolve("sess"));

        // Executável ausente e argumentos inválidos
        OrchestrationModels.ModulesConfig missingCfg = new OrchestrationModels.ModulesConfig(
                tempDir.resolve("missing-hc").toString(),
                tempDir.resolve("missing-py").toString(),
                tempDir.resolve("jobs").toString(),
                30
        );
        assertThrows(SpectrumException.class, () ->
                stack.coordinator().runScientificAnalysis(missingCfg, sessionDir, "an-1", 256, Optional.empty()));
        assertThrows(SpectrumException.class, () ->
                stack.coordinator().runScientificAnalysis(missingCfg, sessionDir, "an-1", 1, Optional.empty()));

        // Exit code 0 sem publicar pacote analysis/1 -> job deve falhar (FAILED)!
        Path fakeNoOp = createExecutableScript(tempDir.resolve("noop-py.sh"), "exit 0");
        OrchestrationModels.ModulesConfig fakeCfg = new OrchestrationModels.ModulesConfig(
                "", fakeNoOp.toString(), tempDir.resolve("jobs").toString(), 30
        );
        OrchestrationModels.JobExecutionOutcome outcome = stack.coordinator().runScientificAnalysis(
                fakeCfg, sessionDir, "an-empty", 256, Optional.empty()
        );
        assertEquals(OrchestrationModels.JobStatus.FAILED, outcome.job().jobStatus());
        assertEquals(Optional.of(0), outcome.job().exitCode());
        assertTrue(outcome.job().failureReason().orElse("").contains("não foi publicado"));
    }

    @Test
    void shouldPreserveFinalizedInconclusivePackageAndRejectTamperedPackage(@TempDir Path tempDir) throws IOException {
        Stack stack = createStack(tempDir.resolve("storage-inc"));
        Path sessionDir = Files.createDirectories(tempDir.resolve("sess"));

        // Gera pacote INCONCLUSIVE válido em um diretório-fonte para o script simulado copiar para --output-dir/<analysis-id>
        Path templateInc = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("tpl-inc"), "an-sim-inc", "FAILED", "INCONCLUSIVE", false, false, false
        );
        Path fakePyInc = createExecutableScript(tempDir.resolve("fake-py-inc.sh"), """
                OUT_DIR=""
                AN_ID=""
                while [[ $# -gt 0 ]]; do
                  case "$1" in
                    --output-dir) OUT_DIR="$2"; shift 2;;
                    --analysis-id) AN_ID="$2"; shift 2;;
                    *) shift;;
                  esac
                done
                mkdir -p "$OUT_DIR/$AN_ID"
                cp -r "%s/"* "$OUT_DIR/$AN_ID/"
                """.formatted(templateInc));

        OrchestrationModels.ModulesConfig cfg = new OrchestrationModels.ModulesConfig(
                "", fakePyInc.toString(), tempDir.resolve("jobs").toString(), 30
        );
        OrchestrationModels.JobExecutionOutcome outcome = stack.coordinator().runScientificAnalysis(
                cfg, sessionDir, "an-sim-inc", 256, Optional.empty()
        );
        assertEquals(OrchestrationModels.JobStatus.SUCCEEDED, outcome.job().jobStatus());
        assertTrue(outcome.catalogImport().isPresent());
        assertEquals(ScientificOutcome.INCONCLUSIVE, outcome.catalogImport().get().entry().scientificOutcome());

        // Agora adultera um byte no template -> job deve marcar FAILED e não catalogar!
        Path csv = templateInc.resolve("spectrum.csv");
        byte[] b = Files.readAllBytes(csv);
        b[b.length - 2] = (byte) (b[b.length - 2] == 'e' ? 'a' : 'e');
        Files.write(csv, b);

        OrchestrationModels.JobExecutionOutcome tamperedOutcome = stack.coordinator().runScientificAnalysis(
                cfg, sessionDir, "an-sim-tampered", 256, Optional.empty()
        );
        assertEquals(OrchestrationModels.JobStatus.FAILED, tamperedOutcome.job().jobStatus());
        assertTrue(tamperedOutcome.catalogImport().isEmpty());
    }

    @Test
    void shouldBlockConcurrentOrchestrationAndReconcileInterruptedJobsOnRestart(@TempDir Path tempDir) throws Exception {
        Path storage = tempDir.resolve("storage-conc");
        Stack stack = createStack(storage);
        Path sessionDir = Files.createDirectories(tempDir.resolve("sess"));
        Path slowScript = createExecutableScript(tempDir.resolve("slow-py.sh"), "sleep 2; exit 1");
        OrchestrationModels.ModulesConfig cfg = new OrchestrationModels.ModulesConfig(
                "", slowScript.toString(), tempDir.resolve("jobs").toString(), 30
        );

        CountDownLatch started = new CountDownLatch(1);
        AtomicReference<Throwable> secondError = new AtomicReference<>();
        Thread t1 = new Thread(() -> {
            started.countDown();
            stack.coordinator().runScientificAnalysis(cfg, sessionDir, "an-c1", 256, Optional.empty());
        });
        t1.start();
        assertTrue(started.await(2, TimeUnit.SECONDS));
        Thread.sleep(200);

        try {
            stack.coordinator().runScientificAnalysis(cfg, sessionDir, "an-c2", 256, Optional.empty());
        } catch (Throwable ex) {
            secondError.set(ex);
        }
        stack.coordinator().cancelActiveJob();
        t1.join(5000);

        assertNotNull(secondError.get(), "Segunda execução concorrente deve ser bloqueada");
        assertTrue(secondError.get().getMessage().contains("já existe") || secondError.get().getMessage().contains("Já existe"));

        // Simula job interrompido no banco com PID inexistente (ou startInstant diferente) e testa reconciliação após reinício
        stack.jobRepository().insert(new OrchestrationModels.ProcessJobRecord(
                "job-interrupted-001",
                OrchestrationModels.JobType.SCIENTIFIC_ANALYSIS,
                OrchestrationModels.JobStatus.RUNNING,
                "python -m spaceghost_spectrum.cli",
                Optional.empty(), Optional.empty(),
                Optional.of(ProcessHandle.current().pid()),
                Optional.of("1999-01-01T00:00:00Z"), // PID existe, mas startInstant diverge -> NÃO é o mesmo processo!
                Optional.of("sess-x"), Optional.of("an-x"),
                tempDir.resolve("jobs/job-interrupted-001").toString(),
                tempDir.resolve("jobs/job-interrupted-001/job.log").toString(),
                Instant.now().toString(), Optional.of(Instant.now().toString()),
                Optional.empty(), Optional.empty(), Optional.empty()
        ));

        Stack restarted = createStack(storage);
        int reconciled = restarted.coordinator().reconcileInterruptedJobsOnStartup();
        assertEquals(1, reconciled);
        OrchestrationModels.ProcessJobRecord after = restarted.jobRepository().findById("job-interrupted-001").orElseThrow();
        assertEquals(OrchestrationModels.JobStatus.INTERRUPTED, after.jobStatus());
        assertFalse(restarted.coordinator().listRecentJobs(10).isEmpty(), "Histórico de jobs deve persistir após reinício");
    }
}

package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.domain.CatalogModels;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes complementares de robustez (hardening IO-002.B):
 * encerramento abrupto real via processo JVM isolado entre publicação em packages/ e COMMIT SQLite,
 * preservação de transações ativas e artefatos desconhecidos, e duas instâncias no mesmo armazenamento.
 */
class CatalogHardeningTest {

    private static CatalogService createService(Path storageRoot) {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storageRoot);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        return new CatalogService(
                new SqliteCatalogRepository(factory),
                new LocalArtifactStore(cfg.artifactsRoot()),
                reader,
                specRepo,
                new LoadAnalysisPackageUseCase(reader),
                new LoadSpectrumUseCase(specRepo)
        );
    }

    /**
     * Processo auxiliar executado via ProcessBuilder para simular morte abrupta (SIGKILL/halt)
     * exatamente após publicar arquivos em packages/ e antes de confirmar o COMMIT no SQLite.
     */
    public static final class AbruptCrashHelper {
        public static void main(String[] args) {
            Path storageRoot = Path.of(args[0]);
            Path sourcePkgDir = Path.of(args[1]);
            ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storageRoot);
            SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
            new SqliteSchemaMigrator(factory).migrate();

            AnalysisPackageReader reader = new AnalysisPackageReader();
            JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
            SqliteCatalogRepository realRepo = new SqliteCatalogRepository(factory);
            LocalArtifactStore realStore = new LocalArtifactStore(cfg.artifactsRoot());

            // Intercepta o publish() dentro da transação SQLite e encerra a JVM abruptamente sem COMMIT.
            SqliteCatalogRepository crashingRepo = new SqliteCatalogRepository(factory) {
                @Override
                public void persistImportedAnalysis(
                        CatalogModels.CatalogSession session,
                        CatalogModels.CatalogAnalysisEntry entry,
                        List<CatalogModels.CatalogArtifactRef> artifacts,
                        Runnable publishFilesStep
                ) {
                    super.persistImportedAnalysis(session, entry, artifacts, () -> {
                        publishFilesStep.run();
                        Runtime.getRuntime().halt(99);
                    });
                }
            };

            CatalogService crashingService = new CatalogService(
                    crashingRepo, realStore, reader, specRepo,
                    new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
            );
            crashingService.importAnalysisPackage(sourcePkgDir);
        }
    }

    @Test
    void shouldRecoverAfterRealAbruptProcessCrashBetweenPublishAndSqliteCommit(@TempDir Path tempDir) throws Exception {
        Path storage = tempDir.resolve("crash-storage");
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-crash"), "an-crash-001", "OK", "CANDIDATE", true, true, false
        );

        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");
        Process process = new ProcessBuilder(
                javaBin, "-cp", classpath, AbruptCrashHelper.class.getName(),
                storage.toString(), pkg.toString()
        ).redirectErrorStream(true).start();

        int exitCode = process.waitFor();
        assertEquals(99, exitCode, "Processo isolado deve encerrar abruptamente com halt(99)");

        // Confirma o cenário real de falha: pacote ficou em packages/, mas não há COMMIT no SQLite.
        Path publishedDir = storage.resolve("artifacts/packages/analysis-v1/an-crash-001");
        assertTrue(Files.exists(publishedDir), "Pacote deve existir em packages/ após halt entre publish e commit");

        CatalogService recovered = createService(storage);
        assertTrue(recovered.listCatalogedAnalyses().isEmpty(), "SQLite fez rollback automático da transação não commitada");

        // Reconciliação detecta o .pending-*.tx do PID morto e limpa com segurança o pacote órfão não commitado.
        CatalogModels.RecoveryReport report = recovered.reconcileOnStartup();
        assertEquals(1, report.cleanedOrphanPublishedPackages());
        assertFalse(Files.exists(publishedDir), "Pacote órfão de transação interrompida deve ser revertido");

        // Reimportação limpa agora funciona sem falso conflito!
        CatalogModels.ImportResult reimported = recovered.importAnalysisPackage(pkg);
        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, reimported.status());
        assertEquals(Optional.of("file_iq"), reimported.entry().ingestionModality());
    }

    @Test
    void shouldReportUntrackedPublishedPackageAndProtectActiveProcessStaging(@TempDir Path tempDir) throws IOException {
        Path storage = tempDir.resolve("protect-storage");
        CatalogService service = createService(storage);

        // 1) Pacote desconhecido em packages/ sem registro SQLite e sem .pending-*.tx -> NÃO deve ser removido
        Path unknownPublished = storage.resolve("artifacts/packages/analysis-v1/unknown-manual-folder");
        Files.createDirectories(unknownPublished);
        Files.writeString(unknownPublished.resolve("keep.txt"), "manual", StandardCharsets.UTF_8);

        // 2) Staging pertencente ao PID atual (processo vivo) -> NÃO deve ser removido
        Path activeStaging = storage.resolve("artifacts/.staging/tx-active-live");
        Files.createDirectories(activeStaging);
        Files.writeString(
                activeStaging.resolve(LocalArtifactStore.STAGING_OWNER_MARKER),
                "owner=impossibles-observatory\npid=" + ProcessHandle.current().pid() + "\n",
                StandardCharsets.UTF_8
        );

        CatalogModels.RecoveryReport report = service.reconcileOnStartup();
        assertEquals(0, report.cleanedStagingDirectories(), "Staging de processo ativo não pode ser removido");
        assertEquals(0, report.cleanedOrphanPublishedPackages());
        assertTrue(Files.exists(activeStaging), "Staging ativo deve permanecer intacto");
        assertTrue(Files.exists(unknownPublished.resolve("keep.txt")), "Pacote desconhecido em packages/ não pode ser removido");
        assertTrue(report.untrackedPublishedPackages().contains("packages/analysis-v1/unknown-manual-folder"));
    }

    @Test
    void shouldAllowTwoIndependentInstancesSharingSameStorageDirectory(@TempDir Path tempDir) throws IOException {
        Path sharedStorage = tempDir.resolve("shared-storage");
        CatalogService instanceA = createService(sharedStorage);
        CatalogService instanceB = createService(sharedStorage);

        Path pkg1 = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("s1"), "an-shared-001", "OK", "CANDIDATE", true, true, false
        );
        Path pkg2 = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("s2"), "an-shared-002", "OK", "NO_CANDIDATE", true, false, false
        );

        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, instanceA.importAnalysisPackage(pkg1).status());
        assertEquals(CatalogModels.ImportResult.Status.DUPLICATE_IGNORED, instanceB.importAnalysisPackage(pkg1).status());
        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, instanceB.importAnalysisPackage(pkg2).status());

        assertEquals(2, instanceA.listCatalogedAnalyses().size());
        assertEquals(2, instanceB.listCatalogedAnalyses().size());
    }
}

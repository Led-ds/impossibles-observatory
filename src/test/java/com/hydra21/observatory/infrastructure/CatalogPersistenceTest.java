package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.ArtifactStore;
import com.hydra21.observatory.application.CatalogRepository;
import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.LoadAnalysisPackageUseCase;
import com.hydra21.observatory.application.LoadSpectrumUseCase;
import com.hydra21.observatory.application.LoadedDataset;
import com.hydra21.observatory.domain.CatalogConflictException;
import com.hydra21.observatory.domain.CatalogIntegrityException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SpectrumException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes integrados com SQLite real em diretórios temporários isolados cobrindo migrações,
 * integridade referencial, idempotência, conflitos, concorrência, falhas de I/O e transação,
 * recuperação após interrupção e persistência entre reinícios.
 */
class CatalogPersistenceTest {

    private CatalogService createCatalogService(Path storageRoot) {
        ObservatoryStorageConfig config = new ObservatoryStorageConfig(storageRoot);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(config.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        JsonSpectrumRepository spectrumRepo = new JsonSpectrumRepository();
        AnalysisPackageReader analysisReader = new AnalysisPackageReader();
        return new CatalogService(
                new SqliteCatalogRepository(factory),
                new LocalArtifactStore(config.artifactsRoot()),
                analysisReader,
                spectrumRepo,
                new LoadAnalysisPackageUseCase(analysisReader),
                new LoadSpectrumUseCase(spectrumRepo)
        );
    }

    @Test
    void shouldCreateDatabaseRunMigrationsIdempotentlyAndEnforceForeignKeys(@TempDir Path tempDir) throws SQLException {
        Path dbPath = tempDir.resolve("catalog.db");
        SqliteConnectionFactory factory = new SqliteConnectionFactory(dbPath);
        SqliteSchemaMigrator migrator = new SqliteSchemaMigrator(factory);

        assertEquals(3, migrator.migrate(), "Primeira execução deve aplicar V001, V002 e V003");
        assertEquals(0, migrator.migrate(), "Reexecução deve ser idempotente");
        assertTrue(Files.isRegularFile(dbPath));

        // Tenta inserir analysis_run referenciando session_id inexistente -> deve falhar por FK.
        try (Connection conn = factory.openConnection();
             PreparedStatement ps = conn.prepareStatement("""
                     INSERT INTO analysis_run (
                         analysis_id, session_id, contract_version, identity_origin, scientific_origin,
                         scientific_outcome, sample_rate_hz, fft_size, frequency_axis_kind, units,
                         candidate_count, imported_at_utc, content_sha256, package_relpath, import_state
                     ) VALUES ('a1', 'sessao-inexistente', 'analysis/1', 'PRODUCER', 'file_iq',
                               'NO_CANDIDATE', 16000.0, 8, 'relative_baseband_hz', 'normalized_iq_power_per_hz',
                               0, '2026-12-23T00:00:00Z', 'abc', 'packages/analysis-v1/a1', 'COMMITTED')
                     """)) {
            SQLException ex = assertThrows(SQLException.class, ps::executeUpdate);
            assertTrue(ex.getMessage().contains("FOREIGN KEY"), "Integridade referencial deve bloquear FK órfã");
        }
    }

    @Test
    void shouldImportSpectrumV1AndAnalysisV1IdempotentlyAndSupportMultipleAnalysesPerSession(@TempDir Path tempDir)
            throws IOException {
        Path storage = tempDir.resolve("storage");
        CatalogService service = createCatalogService(storage);

        // 1) Importação spectrum/v1 + reimportação idempotente
        Path spectrumV1 = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        CatalogModels.ImportResult v1First = service.importSpectrumV1(spectrumV1);
        CatalogModels.ImportResult v1Second = service.importSpectrumV1(spectrumV1);

        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, v1First.status());
        assertEquals(CatalogModels.ImportResult.Status.DUPLICATE_IGNORED, v1Second.status());
        assertEquals(CatalogModels.IdentityOrigin.LOCAL_CONTENT_HASH, v1First.entry().identityOrigin());
        assertTrue(v1First.entry().producerAnalysisId().isEmpty(), "spectrum/v1 não deve fabricar producer_analysis_id");

        // 2) Importação de duas análises distintas analysis/1 na mesma sessão
        Path pkg1 = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-pkg-1"), "an-001", "OK", "CANDIDATE", true, true, false
        );
        Path pkg2 = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-pkg-2"), "an-002", "OK", "NO_CANDIDATE", true, false, false
        );

        CatalogModels.ImportResult r1 = service.importAnalysisPackage(pkg1);
        CatalogModels.ImportResult r1Dup = service.importAnalysisPackage(pkg1);
        CatalogModels.ImportResult r2 = service.importAnalysisPackage(pkg2);

        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, r1.status());
        assertEquals(CatalogModels.ImportResult.Status.DUPLICATE_IGNORED, r1Dup.status());
        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, r2.status());
        assertEquals(3, service.listCatalogedAnalyses().size());
        assertEquals(2, service.listCatalogedSessions().size(), "an-001 e an-002 compartilham a mesma sessão");

        // Reabertura preservando formato e dados
        LoadedDataset reopenedV1 = service.openCatalogedAnalysis(v1First.entry().analysisId());
        LoadedDataset reopenedA1 = service.openCatalogedAnalysis("an-001");
        assertInstanceOf(LoadedDataset.SpectrumV1.class, reopenedV1);
        assertInstanceOf(LoadedDataset.AnalysisV1.class, reopenedA1);
    }

    @Test
    void shouldPreserveFinalizedInconclusiveAnalysisWithoutMarkingAsScientificSuccess(@TempDir Path tempDir)
            throws IOException {
        Path storage = tempDir.resolve("storage");
        CatalogService service = createCatalogService(storage);

        Path incPkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-inc"), "an-inc-001", "FAILED", "INCONCLUSIVE", false, false, false
        );

        CatalogModels.ImportResult result = service.importAnalysisPackage(incPkg);
        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, result.status());
        assertEquals(Optional.of(OperationalStatus.FAILED), result.entry().operationalStatus());
        assertEquals(ScientificOutcome.INCONCLUSIVE, result.entry().scientificOutcome());
        assertEquals(Optional.of(false), result.entry().scientificallyValid());

        LoadedDataset reopened = service.openCatalogedAnalysis("an-inc-001");
        LoadedDataset.AnalysisV1 a1 = assertInstanceOf(LoadedDataset.AnalysisV1.class, reopened);
        assertEquals(ScientificOutcome.INCONCLUSIVE, a1.analysisPackage().scientificOutcome());
        assertFalse(a1.analysisPackage().quality().scientificallyValid());
    }

    @Test
    void shouldRejectConflictingAnalysisIdWithDifferentContentWithoutOverwriting(@TempDir Path tempDir) throws IOException {
        Path storage = tempDir.resolve("storage");
        CatalogService service = createCatalogService(storage);

        Path original = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("orig"), "an-conflict-001", "OK", "CANDIDATE", true, true, false
        );
        Path conflicting = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("conf"), "an-conflict-001", "OK", "NO_CANDIDATE", true, false, false
        );

        CatalogModels.ImportResult first = service.importAnalysisPackage(original);
        assertEquals(CatalogModels.ImportResult.Status.IMPORTED, first.status());

        assertThrows(CatalogConflictException.class, () -> service.importAnalysisPackage(conflicting));

        // Confirma que o registro original permaneceu intacto (CANDIDATE, não sobrescrito)
        LoadedDataset reopened = service.openCatalogedAnalysis("an-conflict-001");
        LoadedDataset.AnalysisV1 a1 = assertInstanceOf(LoadedDataset.AnalysisV1.class, reopened);
        assertEquals(ScientificOutcome.CANDIDATE, a1.analysisPackage().scientificOutcome());
    }

    @Test
    void shouldHandleConcurrentImportsOfSameAnalysisWithoutDuplicates(@TempDir Path tempDir) throws Exception {
        Path storage = tempDir.resolve("storage");
        CatalogService service = createCatalogService(storage);
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("conc-pkg"), "an-conc-001", "OK", "CANDIDATE", true, true, false
        );

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<CatalogModels.ImportResult>> tasks = List.of(
                    () -> service.importAnalysisPackage(pkg),
                    () -> service.importAnalysisPackage(pkg),
                    () -> service.importAnalysisPackage(pkg),
                    () -> service.importAnalysisPackage(pkg)
            );
            List<Future<CatalogModels.ImportResult>> futures = pool.invokeAll(tasks);
            long importedCount = 0;
            long duplicateCount = 0;
            for (Future<CatalogModels.ImportResult> f : futures) {
                CatalogModels.ImportResult res = f.get();
                if (res.status() == CatalogModels.ImportResult.Status.IMPORTED) {
                    importedCount++;
                } else {
                    duplicateCount++;
                }
            }
            assertEquals(1, importedCount, "Apenas uma thread deve efetivar a importação");
            assertEquals(3, duplicateCount, "As demais devem resolver como DUPLICATE_IGNORED");
            assertEquals(1, service.listCatalogedAnalyses().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shouldDetectTamperedAndMissingCatalogedArtifactsWithoutDeletingCatalogRecord(@TempDir Path tempDir)
            throws IOException {
        Path storage = tempDir.resolve("storage");
        CatalogService service = createCatalogService(storage);
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-int"), "an-int-001", "OK", "CANDIDATE", true, true, false
        );
        service.importAnalysisPackage(pkg);

        // 1) Adultera 1 byte do spectrum.csv preservado no repositório local
        Path storedCsv = storage.resolve("artifacts/packages/analysis-v1/an-int-001/spectrum.csv");
        byte[] bytes = Files.readAllBytes(storedCsv);
        bytes[bytes.length - 2] = (byte) (bytes[bytes.length - 2] == 'e' ? 'a' : 'e');
        Files.write(storedCsv, bytes);

        CatalogIntegrityException tamperedEx = assertThrows(
                CatalogIntegrityException.class,
                () -> service.openCatalogedAnalysis("an-int-001")
        );
        assertTrue(tamperedEx.getMessage().contains("SHA-256"));
        assertEquals(1, service.listCatalogedAnalyses().size(), "Registro não deve ser apagado silenciosamente");

        // 2) Remove completamente o arquivo preservado
        Files.delete(storedCsv);
        CatalogIntegrityException missingEx = assertThrows(
                CatalogIntegrityException.class,
                () -> service.openCatalogedAnalysis("an-int-001")
        );
        assertTrue(missingEx.getMessage().contains("ausente"));
        assertEquals(1, service.listCatalogedAnalyses().size(), "Registro deve permanecer visível mesmo com arquivo ausente");
    }

    @Test
    void shouldRollbackOnFileWriteFailureAndOnSqliteTransactionFailure(@TempDir Path tempDir) throws IOException {
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-fail"), "an-fail-001", "OK", "NO_CANDIDATE", true, false, false
        );

        // Caso A: falha na publicação de arquivos -> rollback SQLite (nenhum registro persistido)
        Path storageA = tempDir.resolve("storage-a");
        ObservatoryStorageConfig cfgA = new ObservatoryStorageConfig(storageA);
        SqliteConnectionFactory factoryA = new SqliteConnectionFactory(cfgA.databasePath());
        new SqliteSchemaMigrator(factoryA).migrate();
        SqliteCatalogRepository repoA = new SqliteCatalogRepository(factoryA);
        LocalArtifactStore realStoreA = new LocalArtifactStore(cfgA.artifactsRoot());
        ArtifactStore failingPublishStore = new ArtifactStore() {
            @Override
            public StagedPackage stageFiles(String contractFolder, String analysisId, Map<String, byte[]> files) {
                StagedPackage delegate = realStoreA.stageFiles(contractFolder, analysisId, files);
                return new StagedPackage() {
                    @Override
                    public String finalPackageRelpath() {
                        return delegate.finalPackageRelpath();
                    }

                    @Override
                    public void publish() {
                        throw new SpectrumException("Falha simulada de disco ao publicar artefatos.");
                    }

                    @Override
                    public void confirmCommitted() {
                        delegate.confirmCommitted();
                    }

                    @Override
                    public void cleanupStaging() {
                        delegate.cleanupStaging();
                    }

                    @Override
                    public void rollbackPublished() {
                        delegate.rollbackPublished();
                    }
                };
            }

            @Override
            public Path resolveAndVerifyArtifact(CatalogModels.CatalogArtifactRef artifactRef) {
                return realStoreA.resolveAndVerifyArtifact(artifactRef);
            }

            @Override
            public Path resolvePackageDirectory(String packageRelpath) {
                return realStoreA.resolvePackageDirectory(packageRelpath);
            }

            @Override
            public CatalogModels.RecoveryReport reconcileInterruptedStaging(java.util.Set<String> committedPackageRelpaths) {
                return realStoreA.reconcileInterruptedStaging(committedPackageRelpaths);
            }
        };

        AnalysisPackageReader reader = new AnalysisPackageReader();
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        CatalogService serviceA = new CatalogService(
                repoA, failingPublishStore, reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );

        assertThrows(SpectrumException.class, () -> serviceA.importAnalysisPackage(pkg));
        assertTrue(serviceA.listCatalogedAnalyses().isEmpty(), "Rollback SQLite deve impedir registro órfão");

        // Caso B: falha na transação SQLite após publish() -> rollbackPublished() remove apenas o diretório recém-publicado
        Path storageB = tempDir.resolve("storage-b");
        ObservatoryStorageConfig cfgB = new ObservatoryStorageConfig(storageB);
        SqliteConnectionFactory factoryB = new SqliteConnectionFactory(cfgB.databasePath());
        new SqliteSchemaMigrator(factoryB).migrate();
        SqliteCatalogRepository realRepoB = new SqliteCatalogRepository(factoryB);
        CatalogRepository failingCommitRepo = new CatalogRepository() {
            @Override
            public java.util.Optional<CatalogModels.CatalogAnalysisEntry> findAnalysisById(String id) {
                return realRepoB.findAnalysisById(id);
            }

            @Override
            public java.util.Optional<CatalogModels.CatalogSession> findSessionById(String sessionId) {
                return realRepoB.findSessionById(sessionId);
            }

            @Override
            public List<CatalogModels.CatalogArtifactRef> findArtifactsByAnalysisId(String id) {
                return realRepoB.findArtifactsByAnalysisId(id);
            }

            @Override
            public List<CatalogModels.CatalogAnalysisEntry> listAllAnalyses() {
                return realRepoB.listAllAnalyses();
            }

            @Override
            public List<CatalogModels.CatalogSession> listAllSessions() {
                return realRepoB.listAllSessions();
            }

            @Override
            public com.hydra21.observatory.domain.HistoryModels.HistoryPage queryAnalyses(
                    com.hydra21.observatory.domain.HistoryModels.HistoryFilter filter,
                    com.hydra21.observatory.domain.HistoryModels.SortField sortField,
                    com.hydra21.observatory.domain.HistoryModels.SortDirection sortDirection,
                    int pageIndex,
                    int pageSize
            ) {
                return realRepoB.queryAnalyses(filter, sortField, sortDirection, pageIndex, pageSize);
            }

            @Override
            public void persistImportedAnalysis(
                    CatalogModels.CatalogSession session,
                    CatalogModels.CatalogAnalysisEntry entry,
                    List<CatalogModels.CatalogArtifactRef> artifacts,
                    Runnable publishFilesStep
            ) {
                publishFilesStep.run();
                throw new SpectrumException("Falha simulada no COMMIT SQLite.");
            }

            @Override
            public int removeOrphanStagingRecords() {
                return realRepoB.removeOrphanStagingRecords();
            }
        };

        CatalogService serviceB = new CatalogService(
                failingCommitRepo, new LocalArtifactStore(cfgB.artifactsRoot()), reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );
        assertThrows(SpectrumException.class, () -> serviceB.importAnalysisPackage(pkg));
        assertFalse(Files.exists(cfgB.artifactsRoot().resolve("packages/analysis-v1/an-fail-001")),
                "Diretório publicado deve ser revertido se COMMIT SQLite falhar");
    }

    @Test
    void shouldRecoverInterruptedStagingAndPreserveUnknownFilesOnRestart(@TempDir Path tempDir) throws Exception {
        Path storage = tempDir.resolve("storage");
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storage);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();

        // Simula registro STAGING órfão no SQLite + pasta de staging com marcador + pasta desconhecida sem marcador
        try (Connection conn = factory.openConnection()) {
            try (PreparedStatement s1 = conn.prepareStatement("""
                    INSERT INTO observation_session (
                        session_id, scientific_origin, sample_rate_hz, first_imported_at_utc, last_updated_at_utc
                    ) VALUES ('sess-orphan', 'file_iq', 16000.0, '2026-12-23T00:00:00Z', '2026-12-23T00:00:00Z')
                    """);
                 PreparedStatement s2 = conn.prepareStatement("""
                    INSERT INTO analysis_run (
                        analysis_id, session_id, contract_version, identity_origin, scientific_origin,
                        scientific_outcome, sample_rate_hz, fft_size, frequency_axis_kind, units,
                        candidate_count, imported_at_utc, content_sha256, package_relpath, import_state
                    ) VALUES ('an-orphan', 'sess-orphan', 'analysis/1', 'PRODUCER', 'file_iq',
                              'NO_CANDIDATE', 16000.0, 8, 'relative_baseband_hz', 'normalized_iq_power_per_hz',
                              0, '2026-12-23T00:00:00Z', 'abc', 'packages/analysis-v1/an-orphan', 'STAGING')
                    """)) {
                s1.executeUpdate();
                s2.executeUpdate();
            }
        }

        Path ownedStaging = cfg.artifactsRoot().resolve(".staging/tx-owned-123");
        Files.createDirectories(ownedStaging);
        Files.writeString(ownedStaging.resolve(LocalArtifactStore.STAGING_OWNER_MARKER), "owner=impossibles-observatory", StandardCharsets.UTF_8);

        Path unknownDir = cfg.artifactsRoot().resolve(".staging/user-unknown-folder");
        Files.createDirectories(unknownDir);
        Files.writeString(unknownDir.resolve("keep.txt"), "nao-remover", StandardCharsets.UTF_8);

        CatalogService restartedService = createCatalogService(storage);
        CatalogModels.RecoveryReport report = restartedService.reconcileOnStartup();

        assertEquals(1, report.removedStagingRecords());
        assertEquals(1, report.cleanedStagingDirectories());
        assertFalse(Files.exists(ownedStaging), "Staging com marcador de propriedade deve ser limpo");
        assertTrue(Files.exists(unknownDir.resolve("keep.txt")), "Diretório desconhecido sem marcador não deve ser removido");
        assertTrue(report.skippedUnknownEntries().contains("user-unknown-folder"));
    }

    @Test
    void shouldPersistCatalogAcrossApplicationRestart(@TempDir Path tempDir) throws IOException {
        Path storage = tempDir.resolve("storage-restart");
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("src-persist"), "an-persist-001", "OK", "CANDIDATE", true, true, false
        );

        // Sessão 1 da aplicação: importa e "fecha"
        CatalogService firstInstance = createCatalogService(storage);
        firstInstance.importAnalysisPackage(pkg);

        // Sessão 2 da aplicação (novas instâncias sobre o mesmo diretório de armazenamento)
        CatalogService secondInstance = createCatalogService(storage);
        secondInstance.reconcileOnStartup();
        List<CatalogModels.CatalogAnalysisEntry> persisted = secondInstance.listCatalogedAnalyses();

        assertEquals(1, persisted.size());
        assertEquals("an-persist-001", persisted.getFirst().analysisId());
        LoadedDataset reopened = secondInstance.openCatalogedAnalysis("an-persist-001");
        LoadedDataset.AnalysisV1 a1 = assertInstanceOf(LoadedDataset.AnalysisV1.class, reopened);
        assertEquals("an-persist-001", a1.analysisPackage().analysisId());
    }
}

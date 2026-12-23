package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.HistoryModels;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.infrastructure.AnalysisPackageReader;
import com.hydra21.observatory.infrastructure.AnalysisPackageTestSupport;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
import com.hydra21.observatory.infrastructure.LocalArtifactStore;
import com.hydra21.observatory.infrastructure.ObservatoryStorageConfig;
import com.hydra21.observatory.infrastructure.SqliteCatalogRepository;
import com.hydra21.observatory.infrastructure.SqliteConnectionFactory;
import com.hydra21.observatory.infrastructure.SqliteSchemaMigrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes de integração do histórico de observações (IO-003): filtros, ordenação, paginação,
 * múltiplas análises por sessão e sinalização de artefatos ausentes/adulterados sem exclusão.
 */
class ObservationHistoryServiceTest {

    private record FixtureStack(CatalogService catalogService, ObservationHistoryService historyService, Path storageRoot) {
    }

    private FixtureStack createStack(Path storageRoot) {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storageRoot);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        SqliteCatalogRepository repo = new SqliteCatalogRepository(factory);
        LocalArtifactStore store = new LocalArtifactStore(cfg.artifactsRoot());
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        CatalogService catalogService = new CatalogService(
                repo, store, reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );
        ObservationHistoryService historyService = new ObservationHistoryService(repo, store);
        return new FixtureStack(catalogService, historyService, storageRoot);
    }

    @Test
    void shouldFilterSortAndPaginateMultipleAnalysesAndSessions(@TempDir Path tempDir) throws IOException {
        FixtureStack stack = createStack(tempDir.resolve("hist-storage"));

        // Importa 4 análises: 2 na mesma sessão (analysis/1), 1 inconclusive (analysis/1) e 1 spectrum/v1
        Path p1 = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("p1"), "an-h-001", "OK", "CANDIDATE", true, true, false);
        Path p2 = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("p2"), "an-h-002", "OK", "NO_CANDIDATE", true, false, false);
        Path p3 = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("p3"), "an-h-003", "FAILED", "INCONCLUSIVE", false, false, false);

        stack.catalogService().importAnalysisPackage(p1);
        stack.catalogService().importAnalysisPackage(p2);
        stack.catalogService().importAnalysisPackage(p3);
        stack.catalogService().importSpectrumV1(Path.of("fixtures/synthetic-spectrum-with-candidate.json"));

        // Paginação: 4 registros com pageSize=2 -> 2 páginas
        HistoryModels.HistoryPage page0 = stack.historyService().search(
                HistoryModels.HistoryFilter.empty(),
                HistoryModels.SortField.ANALYSIS_ID,
                HistoryModels.SortDirection.ASC,
                0, 2
        );
        assertEquals(4, page0.totalItems());
        assertEquals(2, page0.totalPages());
        assertEquals(2, page0.items().size());
        assertFalse(page0.hasPrevious());
        assertTrue(page0.hasNext());
        assertEquals("an-h-001", page0.items().get(0).analysisId());
        assertEquals("an-h-002", page0.items().get(1).analysisId());

        HistoryModels.HistoryPage page1 = stack.historyService().search(
                HistoryModels.HistoryFilter.empty(),
                HistoryModels.SortField.ANALYSIS_ID,
                HistoryModels.SortDirection.ASC,
                1, 2
        );
        assertEquals(2, page1.items().size());
        assertTrue(page1.hasPrevious());
        assertFalse(page1.hasNext());

        // Filtro por contrato + resultado científico (INCONCLUSIVE) + estado operacional (FAILED)
        HistoryModels.HistoryFilter incFilter = new HistoryModels.HistoryFilter(
                Optional.empty(), Optional.empty(), Optional.of(SourceKind.FILE_IQ),
                Optional.of("file_iq"), Optional.of("analysis/1"),
                Optional.of(OperationalStatus.FAILED), Optional.of(ScientificOutcome.INCONCLUSIVE),
                Optional.empty(), Optional.empty()
        );
        HistoryModels.HistoryPage incPage = stack.historyService().search(
                incFilter, HistoryModels.SortField.IMPORTED_AT, HistoryModels.SortDirection.DESC, 0, 10
        );
        assertEquals(1, incPage.totalItems());
        assertEquals("an-h-003", incPage.items().getFirst().analysisId());

        // Filtro por origem sintética + contrato spectrum/v1
        HistoryModels.HistoryFilter synFilter = new HistoryModels.HistoryFilter(
                Optional.of("SYN-IO001"), Optional.empty(), Optional.of(SourceKind.SYNTHETIC),
                Optional.empty(), Optional.of("spectrum/v1"),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()
        );
        HistoryModels.HistoryPage synPage = stack.historyService().search(
                synFilter, HistoryModels.SortField.SESSION_ID, HistoryModels.SortDirection.ASC, 0, 10
        );
        assertEquals(1, synPage.totalItems());
        assertEquals("SYN-IO001-DEMO-001", synPage.items().getFirst().sessionId());
    }

    @Test
    void shouldReportMissingAndTamperedArtifactsInHistoryDetailWithoutDeletingCatalog(@TempDir Path tempDir) throws IOException {
        Path storage = tempDir.resolve("detail-storage");
        FixtureStack stack = createStack(storage);
        Path pkg = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("p-det"), "an-det-001", "OK", "CANDIDATE", true, true, false
        );
        stack.catalogService().importAnalysisPackage(pkg);

        // Estado íntegro
        HistoryModels.AnalysisHistoryDetail healthy = stack.historyService().loadDetailWithIntegrityCheck("an-det-001");
        assertTrue(healthy.allArtifactsHealthy());
        assertTrue(healthy.session().acquisitionStartUtc().isEmpty(), "Data de aquisição desconhecida permanece ausente");
        assertTrue(healthy.analysis().completedAtUtc().isPresent());
        assertNotNull(healthy.analysis().importedAtUtc());

        // Adultera spectrum.csv e remove quality.json
        Path csv = storage.resolve("artifacts/packages/analysis-v1/an-det-001/spectrum.csv");
        byte[] bytes = Files.readAllBytes(csv);
        bytes[bytes.length - 2] = (byte) (bytes[bytes.length - 2] == 'e' ? 'a' : 'e');
        Files.write(csv, bytes);
        Files.delete(storage.resolve("artifacts/packages/analysis-v1/an-det-001/quality.json"));

        // Reinstancia após "reinício" e confirma sinalização sem exclusão
        FixtureStack restarted = createStack(storage);
        HistoryModels.AnalysisHistoryDetail degraded = restarted.historyService().loadDetailWithIntegrityCheck("an-det-001");
        assertFalse(degraded.allArtifactsHealthy());
        assertTrue(degraded.artifacts().stream().anyMatch(a -> a.status() == HistoryModels.ArtifactAvailability.TAMPERED));
        assertTrue(degraded.artifacts().stream().anyMatch(a -> a.status() == HistoryModels.ArtifactAvailability.MISSING));
        assertEquals(1, restarted.catalogService().listCatalogedAnalyses().size());
    }
}

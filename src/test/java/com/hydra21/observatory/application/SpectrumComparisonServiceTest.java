package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogIntegrityException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.ComparisonModels;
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

import static org.junit.jupiter.api.Assertions.*;

/**
 * Testes unitários e de integração do serviço documental de comparação de espectros (IO-004).
 */
class SpectrumComparisonServiceTest {

    private record Stack(CatalogService catalog, SpectrumComparisonService comparison, Path storage) {
    }

    private Stack createStack(Path storage) {
        ObservatoryStorageConfig cfg = new ObservatoryStorageConfig(storage);
        SqliteConnectionFactory factory = new SqliteConnectionFactory(cfg.databasePath());
        new SqliteSchemaMigrator(factory).migrate();
        SqliteCatalogRepository repo = new SqliteCatalogRepository(factory);
        LocalArtifactStore store = new LocalArtifactStore(cfg.artifactsRoot());
        JsonSpectrumRepository specRepo = new JsonSpectrumRepository();
        AnalysisPackageReader reader = new AnalysisPackageReader();
        CatalogService catalog = new CatalogService(
                repo, store, reader, specRepo,
                new LoadAnalysisPackageUseCase(reader), new LoadSpectrumUseCase(specRepo)
        );
        return new Stack(catalog, new SpectrumComparisonService(repo, catalog), storage);
    }

    @Test
    void shouldCompareCompatibleAnalysisV1WithAndWithoutCandidate(@TempDir Path tempDir) throws IOException {
        Stack stack = createStack(tempDir.resolve("cmp-ok"));
        Path pA = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("a"), "cmp-a", "OK", "CANDIDATE", true, true, false);
        Path pB = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("b"), "cmp-b", "OK", "NO_CANDIDATE", true, false, false);

        stack.catalog().importAnalysisPackage(pA);
        stack.catalog().importAnalysisPackage(pB);

        SpectrumComparisonService.LoadedComparison result = stack.comparison().loadAndCompare("cmp-a", "cmp-b");
        ComparisonModels.ComparisonReport report = result.report();

        assertEquals(ComparisonModels.ComparabilityLevel.COMPATIBLE_SCALES, report.level());
        assertTrue(report.canSynchronizeYAxis());
        assertTrue(report.warnings().isEmpty());
        // Metadados ausentes (center_frequency_hz, pointing) devem gerar ressalvas explícitas
        assertTrue(report.caveats().stream().anyMatch(c -> c.contains("Frequência central ausente")));
        assertTrue(report.caveats().stream().anyMatch(c -> c.contains("apontamento")));
        assertTrue(report.caveats().stream().anyMatch(c -> c.contains("equivalência científica")));
    }

    @Test
    void shouldFlagIncompatibleScalesBetweenSpectrumV1AndAnalysisV1(@TempDir Path tempDir) throws IOException {
        Stack stack = createStack(tempDir.resolve("cmp-incompat"));
        Path pA = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("a"), "cmp-a1", "OK", "CANDIDATE", true, true, false);
        CatalogModels.ImportResult v1Res = stack.catalog().importSpectrumV1(Path.of("fixtures/synthetic-spectrum-with-candidate.json"));
        stack.catalog().importAnalysisPackage(pA);

        SpectrumComparisonService.LoadedComparison result = stack.comparison().loadAndCompare(
                v1Res.entry().analysisId(), "cmp-a1"
        );
        ComparisonModels.ComparisonReport report = result.report();

        assertEquals(ComparisonModels.ComparabilityLevel.INCOMPATIBLE_SCALES, report.level());
        assertFalse(report.canSynchronizeYAxis(), "Escalas dB vs PSD linear não podem sincronizar eixo Y");
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("UNIDADES INCOMPATÍVEIS")));
        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("CONTRATOS DISTINTOS")));
    }

    @Test
    void shouldWarnOnInconclusiveAnalysisAndRejectTamperedOrMissingFiles(@TempDir Path tempDir) throws IOException {
        Stack stack = createStack(tempDir.resolve("cmp-inc"));
        Path pOk = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("ok"), "cmp-ok1", "OK", "CANDIDATE", true, true, false);
        Path pInc = AnalysisPackageTestSupport.writeValidPackage(tempDir.resolve("inc"), "cmp-inc1", "FAILED", "INCONCLUSIVE", false, false, false);
        stack.catalog().importAnalysisPackage(pOk);
        stack.catalog().importAnalysisPackage(pInc);

        SpectrumComparisonService.LoadedComparison incResult = stack.comparison().loadAndCompare("cmp-ok1", "cmp-inc1");
        assertTrue(incResult.report().warnings().stream().anyMatch(w -> w.contains("INCONCLUSIVA")));
        assertTrue(incResult.report().warnings().stream().anyMatch(w -> w.contains("OPERACIONAL")));

        // Remove arquivo de cmp-inc1 -> comparação deve falhar com CatalogIntegrityException
        Files.delete(stack.storage().resolve("artifacts/packages/analysis-v1/cmp-inc1/spectrum.csv"));
        assertThrows(CatalogIntegrityException.class, () -> stack.comparison().loadAndCompare("cmp-ok1", "cmp-inc1"));
    }
}

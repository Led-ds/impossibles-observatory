package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.domain.SpectrumValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AnalysisPackageReaderTest {

    private final AnalysisPackageReader reader = new AnalysisPackageReader();

    @Test
    void shouldLoadValidPackageWithCandidateAndRelativeAxis(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-candidate"),
                "demo-ok-001",
                "OK",
                "CANDIDATE",
                true,
                true,
                false
        );

        AnalysisPackage pkg = reader.loadFromDirectory(pkgDir);

        assertEquals("analysis/1", pkg.schemaVersion());
        assertEquals("demo-ok-001", pkg.analysisId());
        assertEquals("test-session-001", pkg.sessionId());
        assertEquals(OperationalStatus.OK, pkg.operationalStatus());
        assertEquals(ScientificOutcome.CANDIDATE, pkg.scientificOutcome());
        assertEquals(SourceKind.FILE_IQ, pkg.provenance().scientificOrigin());
        assertEquals(FrequencyAxisKind.RELATIVE_BASEBAND_HZ, pkg.references().frequencyAxisKind());
        assertEquals("normalized_iq_power_per_hz", pkg.parameters().units());
        assertEquals(8, pkg.spectrumPoints().size());
        assertEquals(5, pkg.quality().unmaskedBins());
        assertEquals(3, pkg.quality().maskedBins());
        assertEquals(1, pkg.candidates().size());
        assertEquals(64, pkg.manifestSha256().length());
    }

    @Test
    void shouldLoadValidPackageWithoutCandidateAndAbsoluteAxis(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-no-cand"),
                "demo-nocand-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                true
        );

        AnalysisPackage pkg = reader.loadFromDirectory(pkgDir);

        assertEquals(ScientificOutcome.NO_CANDIDATE, pkg.scientificOutcome());
        assertFalse(pkg.hasCandidates());
        assertEquals(FrequencyAxisKind.ABSOLUTE_OBSERVED_HZ, pkg.references().frequencyAxisKind());
        assertTrue(pkg.references().centerFrequencyHz().isPresent());
    }

    @Test
    void shouldLoadValidInconclusivePackage(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-inc"),
                "demo-inc-001",
                "FAILED",
                "INCONCLUSIVE",
                false,
                false,
                false
        );

        AnalysisPackage pkg = reader.loadFromDirectory(pkgDir);

        assertEquals(OperationalStatus.FAILED, pkg.operationalStatus());
        assertEquals(ScientificOutcome.INCONCLUSIVE, pkg.scientificOutcome());
        assertFalse(pkg.quality().scientificallyValid());
        assertFalse(pkg.hasCandidates());
        assertEquals(1, pkg.quality().inconclusiveReasons().size());
    }

    @Test
    void shouldRejectTamperedArtifactHash(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-tampered"),
                "demo-tamper-001",
                "OK",
                "CANDIDATE",
                true,
                true,
                false
        );
        // Altera 1 byte mantendo o mesmo tamanho para testar especificamente a verificação SHA-256.
        Path csvPath = pkgDir.resolve("spectrum.csv");
        byte[] bytes = Files.readAllBytes(csvPath);
        bytes[bytes.length - 2] = (byte) (bytes[bytes.length - 2] == 'e' ? 'a' : 'e');
        Files.write(csvPath, bytes);

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> reader.loadFromDirectory(pkgDir)
        );
        assertTrue(ex.getMessage().contains("SHA-256"));
    }

    @Test
    void shouldRejectMissingArtifact(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-missing"),
                "demo-missing-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        Files.delete(pkgDir.resolve("quality.json"));

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> reader.loadFromDirectory(pkgDir)
        );
        assertTrue(ex.getMessage().contains("ausente"));
    }

    @Test
    void shouldRejectPathTraversalInManifest(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-traversal"),
                "demo-trav-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        Path manifestPath = pkgDir.resolve("analysis-manifest.json");
        String manifest = Files.readString(manifestPath, StandardCharsets.UTF_8)
                .replace("\"path\": \"spectrum.csv\"", "\"path\": \"../escape.csv\"");
        Files.writeString(manifestPath, manifest, StandardCharsets.UTF_8);

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> reader.loadFromDirectory(pkgDir)
        );
        assertTrue(ex.getMessage().contains("inseguro"));
    }

    @Test
    void shouldRejectSymlinkArtifact(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-symlink"),
                "demo-sym-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        Path externalCsv = tempDir.resolve("external.csv");
        Files.move(pkgDir.resolve("spectrum.csv"), externalCsv);
        Files.createSymbolicLink(pkgDir.resolve("spectrum.csv"), externalCsv);

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> reader.loadFromDirectory(pkgDir)
        );
        assertTrue(ex.getMessage().contains("Links simbólicos"));
    }

    @Test
    void shouldRejectOperationalDirectoryAndPartialSuffix(@TempDir Path tempDir) throws IOException {
        Path opsDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve(".ops").resolve("status"),
                "demo-ops-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        assertThrows(SpectrumValidationException.class, () -> reader.loadFromDirectory(opsDir));

        Path tmpDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-incomplete.tmp"),
                "demo-tmp-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        assertThrows(SpectrumValidationException.class, () -> reader.loadFromDirectory(tmpDir));
    }

    @Test
    void shouldRejectIncompatibleSchemaVersion(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-bad-ver"),
                "demo-ver-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        Path manifestPath = pkgDir.resolve("analysis-manifest.json");
        String manifest = Files.readString(manifestPath, StandardCharsets.UTF_8)
                .replace("\"schema_version\": \"analysis/1\"", "\"schema_version\": \"analysis/99\"");
        Files.writeString(manifestPath, manifest, StandardCharsets.UTF_8);

        assertThrows(SpectrumValidationException.class, () -> reader.loadFromDirectory(pkgDir));
    }

    @Test
    void shouldRejectScientificContradictionInconclusiveWithCandidates(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-contradiction"),
                "demo-contra-001",
                "FAILED",
                "INCONCLUSIVE",
                false,
                true,
                false
        );

        assertThrows(SpectrumValidationException.class, () -> reader.loadFromDirectory(pkgDir));
    }

    @Test
    void shouldRejectFileExceedingReadLimit(@TempDir Path tempDir) throws IOException {
        Path pkgDir = AnalysisPackageTestSupport.writeValidPackage(
                tempDir.resolve("pkg-limit"),
                "demo-limit-001",
                "OK",
                "NO_CANDIDATE",
                true,
                false,
                false
        );
        AnalysisPackageReader tinyLimitReader = new AnalysisPackageReader(128L, 128L, 1024);

        SpectrumException ex = assertThrows(
                SpectrumException.class,
                () -> tinyLimitReader.loadFromDirectory(pkgDir)
        );
        assertTrue(ex.getMessage().contains("excede o limite"));
    }
}

package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.domain.SpectrumValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class JsonSpectrumRepositoryTest {

    private final JsonSpectrumRepository repository = new JsonSpectrumRepository();

    @Test
    void shouldLoadSyntheticFixtureWithCandidate() {
        Path fixture = Path.of("fixtures/synthetic-spectrum-with-candidate.json");
        Spectrum spectrum = repository.loadFromFile(fixture);

        assertEquals("spectrum/v1", spectrum.schemaVersion());
        assertEquals("SYN-IO001-DEMO-001", spectrum.sessionId());
        assertEquals(SourceKind.SYNTHETIC, spectrum.sourceKind());
        assertEquals(2_048_000.0, spectrum.sampleRateHz());
        assertEquals(22, spectrum.fftSize());
        assertEquals(22, spectrum.pointCount());
        assertEquals(-50_000.0, spectrum.offsetHz().getFirst());
        assertEquals(50_000.0, spectrum.offsetHz().getLast());
        assertEquals(7.42, spectrum.powerDbRelative().get(13));
        assertEquals(Optional.of(12_500.0), spectrum.candidateOffsetHz());
        assertEquals(Optional.of(1_420_405_751.77), spectrum.centerFrequencyHz());
    }

    @Test
    void shouldLoadSyntheticFixtureWithoutCandidate() {
        Path fixture = Path.of("fixtures/synthetic-spectrum-no-candidate.json");
        Spectrum spectrum = repository.loadFromFile(fixture);

        assertEquals("SYN-IO001-NO-CANDIDATE-002", spectrum.sessionId());
        assertEquals(SourceKind.SYNTHETIC, spectrum.sourceKind());
        assertEquals(11, spectrum.fftSize());
        assertFalse(spectrum.hasCandidate());
        assertTrue(spectrum.candidateOffsetHz().isEmpty());
        assertTrue(spectrum.centerFrequencyHz().isEmpty());
    }

    @Test
    void shouldLoadFileIqFixture() {
        Path fixture = Path.of("fixtures/file-iq-spectrum-sample.json");
        Spectrum spectrum = repository.loadFromFile(fixture);

        assertEquals("FILEIQ-IO001C-SAMPLE-001", spectrum.sessionId());
        assertEquals(SourceKind.FILE_IQ, spectrum.sourceKind());
        assertEquals("Arquivo I/Q processado", spectrum.sourceKind().displayLabel());
        assertFalse(spectrum.sourceKind().isSynthetic());
        assertEquals(11, spectrum.fftSize());
        assertEquals(Optional.of(-2_000.0), spectrum.candidateOffsetHz());
        assertTrue(spectrum.centerFrequencyHz().isEmpty());
    }

    @Test
    void shouldRejectMalformedJson(@TempDir Path tempDir) throws IOException {
        Path malformed = tempDir.resolve("malformed.json");
        Files.writeString(malformed, "{ \"schema_version\": \"spectrum/v1\", ");

        SpectrumException ex = assertThrows(SpectrumException.class, () -> repository.loadFromFile(malformed));
        assertTrue(ex.getMessage().contains("Não foi possível interpretar o JSON"));
    }

    @Test
    void shouldRejectIncompatibleVersionJson(@TempDir Path tempDir) throws IOException {
        Path invalidVersion = tempDir.resolve("bad-version.json");
        Files.writeString(invalidVersion, """
                {
                  "schema_version": "spectrum/v99",
                  "session_id": "SYN-BAD-VER",
                  "source_kind": "synthetic",
                  "sample_rate_hz": 2048000.0,
                  "fft_size": 3,
                  "offset_hz": [-1000.0, 0.0, 1000.0],
                  "power_db_relative": [-0.1, 0.2, -0.1],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": null
                }
                """);

        assertThrows(SpectrumValidationException.class, () -> repository.loadFromFile(invalidVersion));
    }

    @Test
    void shouldRejectMismatchedListSizesJson(@TempDir Path tempDir) throws IOException {
        Path mismatched = tempDir.resolve("mismatched.json");
        Files.writeString(mismatched, """
                {
                  "schema_version": "spectrum/v1",
                  "session_id": "SYN-BAD-LEN",
                  "source_kind": "synthetic",
                  "sample_rate_hz": 2048000.0,
                  "fft_size": 3,
                  "offset_hz": [-1000.0, 0.0, 1000.0],
                  "power_db_relative": [-0.1, 0.2],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": null
                }
                """);

        assertThrows(SpectrumValidationException.class, () -> repository.loadFromFile(mismatched));
    }

    @Test
    void shouldRejectPointCountMismatchWithFftSizeJson(@TempDir Path tempDir) throws IOException {
        Path mismatchFft = tempDir.resolve("mismatch-fft.json");
        Files.writeString(mismatchFft, """
                {
                  "schema_version": "spectrum/v1",
                  "session_id": "SYN-BAD-FFT-COUNT",
                  "source_kind": "synthetic",
                  "sample_rate_hz": 16000.0,
                  "fft_size": 256,
                  "offset_hz": [-1000.0, 0.0, 1000.0],
                  "power_db_relative": [-0.1, 0.2, -0.1],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": null
                }
                """);

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> repository.loadFromFile(mismatchFft)
        );
        assertTrue(ex.getMessage().contains("fft_size"));
    }

    @Test
    void shouldRejectNonIntegerFftSizeJson(@TempDir Path tempDir) throws IOException {
        Path nonIntegerFft = tempDir.resolve("float-fft.json");
        Files.writeString(nonIntegerFft, """
                {
                  "schema_version": "spectrum/v1",
                  "session_id": "SYN-BAD-FFT",
                  "source_kind": "synthetic",
                  "sample_rate_hz": 2048000.0,
                  "fft_size": 2.5,
                  "offset_hz": [-1000.0, 1000.0],
                  "power_db_relative": [-0.1, 0.2],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": null
                }
                """);

        assertThrows(SpectrumException.class, () -> repository.loadFromFile(nonIntegerFft));
    }

    @Test
    void shouldRejectLegacyObservedSourceKindJson(@TempDir Path tempDir) throws IOException {
        Path observed = tempDir.resolve("observed.json");
        Files.writeString(observed, """
                {
                  "schema_version": "spectrum/v1",
                  "session_id": "OBS-LEGACY-001",
                  "source_kind": "observed",
                  "sample_rate_hz": 2048000.0,
                  "fft_size": 3,
                  "offset_hz": [-2000.0, 0.0, 2000.0],
                  "power_db_relative": [-0.1, 0.5, -0.2],
                  "candidate_offset_hz": null,
                  "center_frequency_hz": 1420405751.77
                }
                """);

        SpectrumValidationException ex = assertThrows(
                SpectrumValidationException.class,
                () -> repository.loadFromFile(observed)
        );
        assertTrue(ex.getMessage().contains("Esperado 'synthetic' ou 'file_iq'"));
    }
}

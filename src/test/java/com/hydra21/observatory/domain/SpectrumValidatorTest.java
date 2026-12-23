package com.hydra21.observatory.domain;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SpectrumValidatorTest {

    @Test
    void shouldCreateValidSpectrumWithCandidateAndCenterFrequency() {
        List<Double> offsets = List.of(-1000.0, 0.0, 1000.0);
        List<Double> powers = List.of(-0.2, 5.4, -0.1);

        Spectrum spectrum = new Spectrum(
                "spectrum/v1",
                "SYN-001",
                SourceKind.SYNTHETIC,
                2_048_000.0,
                3,
                offsets,
                powers,
                Optional.of(0.0),
                Optional.of(1_420_405_751.77)
        );

        assertEquals("spectrum/v1", spectrum.schemaVersion());
        assertEquals("SYN-001", spectrum.sessionId());
        assertEquals(SourceKind.SYNTHETIC, spectrum.sourceKind());
        assertTrue(spectrum.hasCandidate());
        assertEquals(Optional.of(0.0), spectrum.candidateOffsetHz());
        assertEquals(Optional.of(1_420_405_751.77), spectrum.centerFrequencyHz());
        assertEquals(offsets, spectrum.offsetHz());
        assertEquals(powers, spectrum.powerDbRelative());
        assertThrows(UnsupportedOperationException.class, () -> spectrum.offsetHz().add(2000.0));
    }

    @Test
    void shouldAllowFileIqSourceWithNullCandidateAndNullCenterFrequency() {
        Spectrum spectrum = new Spectrum(
                "spectrum/v1",
                "FILEIQ-002",
                SourceKind.FILE_IQ,
                1_024_000.0,
                2,
                List.of(-500.0, 500.0),
                List.of(0.1, -0.1),
                Optional.empty(),
                Optional.empty()
        );

        assertEquals(SourceKind.FILE_IQ, spectrum.sourceKind());
        assertEquals("Arquivo I/Q processado", spectrum.sourceKind().displayLabel());
        assertFalse(spectrum.sourceKind().isSynthetic());
        assertFalse(spectrum.hasCandidate());
        assertTrue(spectrum.candidateOffsetHz().isEmpty());
        assertTrue(spectrum.centerFrequencyHz().isEmpty());
    }

    @Test
    void shouldRejectIncompatibleSchemaVersion() {
        SpectrumValidationException ex = assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v2",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(-100.0, 100.0),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.empty()
                ));
        assertTrue(ex.getMessage().contains("Versão de schema incompatível"));
    }

    @Test
    void shouldRejectMismatchedArrayDimensions() {
        SpectrumValidationException ex = assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        3,
                        List.of(-100.0, 0.0, 100.0),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.empty()
                ));
        assertTrue(ex.getMessage().contains("Dimensões incompatíveis"));
    }

    @Test
    void shouldRejectPointCountDifferentFromFftSize() {
        SpectrumValidationException ex = assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        256,
                        List.of(-100.0, 0.0, 100.0),
                        List.of(0.0, 1.0, 0.5),
                        Optional.empty(),
                        Optional.empty()
                ));
        assertTrue(ex.getMessage().contains("fft_size"));
    }

    @Test
    void shouldRejectNonStrictlyIncreasingOffsets() {
        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        3,
                        List.of(-100.0, 0.0, 0.0),
                        List.of(0.0, 1.0, 2.0),
                        Optional.empty(),
                        Optional.empty()
                ));

        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(100.0, 0.0),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.empty()
                ));
    }

    @Test
    void shouldRejectNonFiniteNumericValues() {
        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        Double.NaN,
                        2,
                        List.of(-100.0, 100.0),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.empty()
                ));

        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(-100.0, Double.POSITIVE_INFINITY),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.empty()
                ));

        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(-100.0, 100.0),
                        List.of(0.0, Double.NEGATIVE_INFINITY),
                        Optional.empty(),
                        Optional.empty()
                ));

        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(-100.0, 100.0),
                        List.of(0.0, 1.0),
                        Optional.of(Double.NaN),
                        Optional.empty()
                ));
    }

    @Test
    void shouldRejectNonPositiveCenterFrequency() {
        assertThrows(SpectrumValidationException.class, () ->
                new Spectrum(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        List.of(-100.0, 100.0),
                        List.of(0.0, 1.0),
                        Optional.empty(),
                        Optional.of(0.0)
                ));
    }

    @Test
    void shouldRejectNullElementsInLists() {
        List<Double> offsetsWithNull = Arrays.asList(-100.0, null);
        List<Double> powers = List.of(0.0, 1.0);

        assertThrows(SpectrumValidationException.class, () ->
                SpectrumValidator.validate(
                        "spectrum/v1",
                        "SYN-001",
                        SourceKind.SYNTHETIC,
                        2_048_000.0,
                        2,
                        offsetsWithNull,
                        powers,
                        Optional.empty(),
                        Optional.empty()
                ));
    }

    @Test
    void shouldRejectObservedAliasAndUnknownSourceKinds() {
        SpectrumValidationException observedEx = assertThrows(
                SpectrumValidationException.class,
                () -> SourceKind.fromContractValue("observed")
        );
        assertTrue(observedEx.getMessage().contains("file_iq"));

        assertThrows(SpectrumValidationException.class, () -> SourceKind.fromContractValue("calibrated"));
        assertThrows(SpectrumValidationException.class, () -> SourceKind.fromContractValue(" "));
    }
}

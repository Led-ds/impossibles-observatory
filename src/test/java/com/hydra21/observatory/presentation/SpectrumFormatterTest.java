package com.hydra21.observatory.presentation;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SpectrumFormatterTest {

    @Test
    void shouldFormatMissingCandidateAsSemCandidato() {
        assertEquals("Sem candidato", SpectrumFormatter.formatCandidateOffset(Optional.empty()));
    }

    @Test
    void shouldFormatPresentCandidateAsRelativeOffsetWithoutHydrogenConfirmation() {
        String formatted = SpectrumFormatter.formatCandidateOffset(Optional.of(12_500.0));
        assertTrue(formatted.contains("+12.500 Hz"));
        assertTrue(formatted.contains("relativo"));
        assertFalse(formatted.toLowerCase().contains("hidrog"));
        assertFalse(SpectrumFormatter.CANDIDATE_UNCONFIRMED_NOTE.toLowerCase().contains("hidrog"));
    }

    @Test
    void shouldFormatUnknownCenterFrequency() {
        assertEquals("Não informada", SpectrumFormatter.formatCenterFrequency(Optional.empty()));
    }

    @Test
    void shouldFormatKnownCenterFrequencyInHzAndMhz() {
        String formatted = SpectrumFormatter.formatCenterFrequency(Optional.of(1_420_405_751.77));
        assertTrue(formatted.contains("Hz"));
        assertTrue(formatted.contains("MHz"));
    }

    @Test
    void shouldFormatSampleRateAndFftSize() {
        assertTrue(SpectrumFormatter.formatSampleRateHz(2_048_000.0).contains("2.048.000 Hz"));
        assertEquals("1.024 pontos", SpectrumFormatter.formatFftSize(1024));
    }
}

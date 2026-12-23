package com.hydra21.observatory.presentation;

import com.hydra21.observatory.domain.Spectrum;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.Optional;

/**
 * Formatação pura de grandezas e metadados científicos para exibição na interface.
 *
 * <p>Mantém explícita a separação entre frequência relativa ({@code offset_hz}, em Hz) e
 * frequência central absoluta de RF ({@code center_frequency_hz}, em Hz/MHz), sem
 * recalcular valores nem sugerir confirmação física de hidrogênio.</p>
 */
public final class SpectrumFormatter {

    public static final String NO_CANDIDATE_TEXT = "Sem candidato";
    public static final String UNKNOWN_CENTER_FREQUENCY_TEXT = "Não informada";
    public static final String CANDIDATE_UNCONFIRMED_NOTE = "Marcação preliminar — sem confirmação física.";

    private static final Locale PT_BR = Locale.of("pt", "BR");

    private SpectrumFormatter() {
    }

    /**
     * Formata a taxa de amostragem em Hz, acrescentando equivalente em MHz a partir de 1 MHz.
     */
    public static String formatSampleRateHz(double sampleRateHz) {
        DecimalFormat integerHz = decimalFormat("#,##0.##");
        if (sampleRateHz >= 1_000_000.0) {
            DecimalFormat mhz = decimalFormat("#,##0.###");
            return integerHz.format(sampleRateHz) + " Hz (" + mhz.format(sampleRateHz / 1_000_000.0) + " MHz)";
        }
        return integerHz.format(sampleRateHz) + " Hz";
    }

    /**
     * Formata o tamanho da FFT em quantidade de pontos/bins.
     */
    public static String formatFftSize(int fftSize) {
        return decimalFormat("#,##0").format(fftSize) + " pontos";
    }

    /**
     * Formata a frequência central de RF em Hz/MHz ou retorna {@value #UNKNOWN_CENTER_FREQUENCY_TEXT} quando ausente.
     */
    public static String formatCenterFrequency(Optional<Double> centerFrequencyHz) {
        if (centerFrequencyHz == null || centerFrequencyHz.isEmpty()) {
            return UNKNOWN_CENTER_FREQUENCY_TEXT;
        }
        double hz = centerFrequencyHz.get();
        DecimalFormat hzFormat = decimalFormat("#,##0.##");
        if (hz >= 1_000_000.0) {
            DecimalFormat mhzFormat = decimalFormat("#,##0.######");
            return hzFormat.format(hz) + " Hz (" + mhzFormat.format(hz / 1_000_000.0) + " MHz)";
        }
        return hzFormat.format(hz) + " Hz";
    }

    /**
     * Formata o offset relativo (Hz) do candidato espectral ou retorna {@value #NO_CANDIDATE_TEXT}.
     */
    public static String formatCandidateOffset(Optional<Double> candidateOffsetHz) {
        if (candidateOffsetHz == null || candidateOffsetHz.isEmpty()) {
            return NO_CANDIDATE_TEXT;
        }
        double offset = candidateOffsetHz.get();
        String sign = offset > 0.0 ? "+" : "";
        return sign + decimalFormat("#,##0.##").format(offset) + " Hz (relativo)";
    }

    /**
     * Formata a faixa completa de frequências relativas ({@code minOffsetHz} a {@code maxOffsetHz}) em Hz.
     */
    public static String formatOffsetRange(Spectrum spectrum) {
        DecimalFormat fmt = decimalFormat("#,##0.##");
        return fmt.format(spectrum.minOffsetHz()) + " Hz a " + fmt.format(spectrum.maxOffsetHz()) + " Hz";
    }

    private static DecimalFormat decimalFormat(String pattern) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(PT_BR));
    }
}

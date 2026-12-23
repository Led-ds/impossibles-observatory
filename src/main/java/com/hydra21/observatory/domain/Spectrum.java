package com.hydra21.observatory.domain;

import java.util.List;
import java.util.Optional;

/**
 * Representação imutável de um espectro científico carregado conforme o contrato {@code spectrum/v1}.
 *
 * <p>Os vetores {@code offsetHz} (frequência relativa ao centro em Hz) e {@code powerDbRelative}
 * (potência em dB relativos à mediana espectral linear, não dBm) são preservados integralmente,
 * sem recálculo de FFT, normalização adicional ou conversão implícita para frequência absoluta.</p>
 */
public record Spectrum(
        String schemaVersion,
        String sessionId,
        SourceKind sourceKind,
        double sampleRateHz,
        int fftSize,
        List<Double> offsetHz,
        List<Double> powerDbRelative,
        Optional<Double> candidateOffsetHz,
        Optional<Double> centerFrequencyHz
) {
    /**
     * Valida todas as invariantes de domínio antes da cópia defensiva imutável das listas.
     */
    public Spectrum {
        SpectrumValidator.validate(
                schemaVersion,
                sessionId,
                sourceKind,
                sampleRateHz,
                fftSize,
                offsetHz,
                powerDbRelative,
                candidateOffsetHz,
                centerFrequencyHz
        );
        offsetHz = List.copyOf(offsetHz);
        powerDbRelative = List.copyOf(powerDbRelative);
    }

    public int pointCount() {
        return offsetHz.size();
    }

    public boolean hasCandidate() {
        return candidateOffsetHz.isPresent();
    }

    public double minOffsetHz() {
        return offsetHz.getFirst();
    }

    public double maxOffsetHz() {
        return offsetHz.getLast();
    }

    public double minPowerDb() {
        double min = Double.POSITIVE_INFINITY;
        for (double value : powerDbRelative) {
            if (value < min) {
                min = value;
            }
        }
        return min;
    }

    public double maxPowerDb() {
        double max = Double.NEGATIVE_INFINITY;
        for (double value : powerDbRelative) {
            if (value > max) {
                max = value;
            }
        }
        return max;
    }
}

package com.hydra21.observatory.domain;

/**
 * Natureza do eixo de frequência principal em {@code spectrum.csv} no contrato {@code analysis/1}.
 */
public enum FrequencyAxisKind {
    ABSOLUTE_OBSERVED_HZ("absolute_observed_hz", "Frequência observada (Hz)"),
    RELATIVE_BASEBAND_HZ("relative_baseband_hz", "Frequência relativa em banda base (Hz)");

    private final String contractValue;
    private final String axisLabel;

    FrequencyAxisKind(String contractValue, String axisLabel) {
        this.contractValue = contractValue;
        this.axisLabel = axisLabel;
    }

    public String contractValue() {
        return contractValue;
    }

    public String axisLabel() {
        return axisLabel;
    }

    /**
     * Converte o valor textual do contrato para {@link FrequencyAxisKind}.
     *
     * @throws SpectrumValidationException se o valor for ausente ou fora do enum oficial
     */
    public static FrequencyAxisKind fromContractValue(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'frequency_axis_kind'.");
        }
        String trimmed = rawValue.trim();
        for (FrequencyAxisKind kind : values()) {
            if (kind.contractValue.equals(trimmed)) {
                return kind;
            }
        }
        throw new SpectrumValidationException(
                "Valor inválido para 'frequency_axis_kind': '" + rawValue
                        + "'. Esperado 'absolute_observed_hz' ou 'relative_baseband_hz'."
        );
    }
}

package com.hydra21.observatory.domain;

/**
 * Resultado científico de uma análise no contrato {@code analysis/1}.
 *
 * <p>{@link #CANDIDATE} indica apenas presença de candidato espectral preliminar acima do limiar
 * experimental, nunca confirmação física de hidrogênio neutro (HI 21 cm).</p>
 */
public enum ScientificOutcome {
    CANDIDATE("CANDIDATE", "Candidato preliminar"),
    NO_CANDIDATE("NO_CANDIDATE", "Sem candidato"),
    INCONCLUSIVE("INCONCLUSIVE", "Inconclusivo");

    private final String contractValue;
    private final String displayLabel;

    ScientificOutcome(String contractValue, String displayLabel) {
        this.contractValue = contractValue;
        this.displayLabel = displayLabel;
    }

    public String contractValue() {
        return contractValue;
    }

    public String displayLabel() {
        return displayLabel;
    }

    /**
     * Converte o valor textual do contrato para {@link ScientificOutcome}.
     *
     * @throws SpectrumValidationException se o valor for ausente ou desconhecido
     */
    public static ScientificOutcome fromContractValue(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'scientific_outcome'.");
        }
        String trimmed = rawValue.trim();
        for (ScientificOutcome outcome : values()) {
            if (outcome.contractValue.equals(trimmed)) {
                return outcome;
            }
        }
        throw new SpectrumValidationException(
                "Valor inválido para 'scientific_outcome': '" + rawValue
                        + "'. Esperado 'CANDIDATE', 'NO_CANDIDATE' ou 'INCONCLUSIVE'."
        );
    }
}

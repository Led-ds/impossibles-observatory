package com.hydra21.observatory.domain;

/**
 * Estado operacional de uma execução científica no contrato {@code analysis/1}.
 *
 * <p>Mantido estritamente separado de {@link ScientificOutcome} conforme o contrato do produtor.</p>
 */
public enum OperationalStatus {
    OK("OK"),
    DEGRADED("DEGRADED"),
    FAILED("FAILED");

    private final String contractValue;

    OperationalStatus(String contractValue) {
        this.contractValue = contractValue;
    }

    public String contractValue() {
        return contractValue;
    }

    /**
     * Converte o valor textual do contrato para {@link OperationalStatus}.
     *
     * @throws SpectrumValidationException se o valor for ausente ou fora do enum oficial
     */
    public static OperationalStatus fromContractValue(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'operational_status'.");
        }
        String trimmed = rawValue.trim();
        for (OperationalStatus status : values()) {
            if (status.contractValue.equals(trimmed)) {
                return status;
            }
        }
        throw new SpectrumValidationException(
                "Valor inválido para 'operational_status': '" + rawValue + "'. Esperado 'OK', 'DEGRADED' ou 'FAILED'."
        );
    }
}

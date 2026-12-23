package com.hydra21.observatory.domain;

import java.util.Locale;

/**
 * Origem declarada dos dados de um espectro no contrato {@code spectrum/v1}.
 *
 * <p>Os valores aceitos estão alinhados ao produtor SpaceGhost-Spectrum:
 * {@code synthetic} para dados simulados e {@code file_iq} para arquivos I/Q processados
 * (sem presumir origem astronômica real). Origens fora deste conjunto são rejeitadas
 * explicitamente sem aliases silenciosos.</p>
 */
public enum SourceKind {
    SYNTHETIC("synthetic", "Sintético"),
    FILE_IQ("file_iq", "Arquivo I/Q processado");

    private final String contractValue;
    private final String displayLabel;

    SourceKind(String contractValue, String displayLabel) {
        this.contractValue = contractValue;
        this.displayLabel = displayLabel;
    }

    public String contractValue() {
        return contractValue;
    }

    public String displayLabel() {
        return displayLabel;
    }

    public boolean isSynthetic() {
        return this == SYNTHETIC;
    }

    /**
     * Converte o valor textual do campo {@code source_kind} para o enum de domínio.
     *
     * @param rawValue valor bruto recebido do JSON
     * @return instância correspondente de {@link SourceKind}
     * @throws SpectrumValidationException se o valor for nulo, vazio ou não pertencer ao contrato {@code spectrum/v1}
     */
    public static SourceKind fromContractValue(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente ou vazio: 'source_kind'.");
        }
        String normalized = rawValue.trim().toLowerCase(Locale.ROOT);
        for (SourceKind kind : values()) {
            if (kind.contractValue.equals(normalized)) {
                return kind;
            }
        }
        throw new SpectrumValidationException(
                "Valor inválido para 'source_kind': '" + rawValue + "'. Esperado 'synthetic' ou 'file_iq'."
        );
    }
}

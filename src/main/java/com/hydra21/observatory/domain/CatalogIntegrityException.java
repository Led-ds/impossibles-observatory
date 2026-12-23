package com.hydra21.observatory.domain;

/**
 * Indica falha de integridade ou indisponibilidade de artefatos catalogados no disco
 * (arquivo ausente, link simbólico inseguro, tamanho ou SHA-256 divergente).
 *
 * <p>O lançamento desta exceção não apaga registros do catálogo SQLite.</p>
 */
public class CatalogIntegrityException extends SpectrumException {

    public CatalogIntegrityException(String message) {
        super(message);
    }

    public CatalogIntegrityException(String message, Throwable cause) {
        super(message, cause);
    }
}

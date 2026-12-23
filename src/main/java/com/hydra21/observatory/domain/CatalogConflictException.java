package com.hydra21.observatory.domain;

/**
 * Indica conflito de identidade no catálogo: um {@code analysis_id} já catalogado recebeu
 * conteúdo com hash SHA-256 divergente. Registros e artefatos existentes nunca são sobrescritos.
 */
public class CatalogConflictException extends SpectrumException {

    public CatalogConflictException(String message) {
        super(message);
    }
}

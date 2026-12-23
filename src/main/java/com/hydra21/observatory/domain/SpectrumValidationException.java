package com.hydra21.observatory.domain;

/**
 * Indica violação do contrato científico ou estrutural de um espectro.
 */
public class SpectrumValidationException extends SpectrumException {

    public SpectrumValidationException(String message) {
        super(message);
    }
}

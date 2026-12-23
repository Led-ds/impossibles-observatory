package com.hydra21.observatory.domain;

/**
 * Exceção base para erros de leitura ou validação de espectros no domínio do Impossibles-Observatory.
 */
public class SpectrumException extends RuntimeException {

    public SpectrumException(String message) {
        super(message);
    }

    public SpectrumException(String message, Throwable cause) {
        super(message, cause);
    }
}

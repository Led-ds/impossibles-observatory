package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.SpectrumException;

import java.nio.file.Path;

/**
 * Porta de leitura e validação de pacotes científicos no contrato {@code analysis/1}.
 */
public interface AnalysisPackageRepository {

    /**
     * Lê, verifica integridade SHA-256/tamanho e valida um pacote {@code analysis/1} no diretório informado.
     *
     * @param packageDirectory diretório contendo {@code analysis-manifest.json} e os artefatos referenciados
     * @return agregado {@link AnalysisPackage} imutável e validado
     * @throws SpectrumException em caso de pacote incompleto, adulterado, inseguro ou incompatível
     */
    AnalysisPackage loadFromDirectory(Path packageDirectory);
}

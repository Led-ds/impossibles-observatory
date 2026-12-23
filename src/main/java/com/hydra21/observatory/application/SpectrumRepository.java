package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;

import java.nio.file.Path;

/**
 * Porta de acesso para carregamento de espectros a partir de arquivos locais.
 *
 * <p>Isola a camada de aplicação do formato de serialização e das bibliotecas de leitura.</p>
 */
public interface SpectrumRepository {

    /**
     * Lê e valida um espectro a partir do arquivo informado.
     *
     * @param filePath caminho do arquivo local de espectro
     * @return instância imutável e validada de {@link Spectrum}
     * @throws SpectrumException em caso de falha de I/O, sintaxe inválida ou violação de contrato
     */
    Spectrum loadFromFile(Path filePath);
}

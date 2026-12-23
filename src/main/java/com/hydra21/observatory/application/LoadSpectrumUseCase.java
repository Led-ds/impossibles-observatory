package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Caso de uso responsável por validar pré-condições de arquivo local e carregar um espectro.
 *
 * <p>Mantém a orquestração de leitura desacoplada da interface JavaFX e da biblioteca JSON.</p>
 */
public class LoadSpectrumUseCase {

    private final SpectrumRepository repository;

    public LoadSpectrumUseCase(SpectrumRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository não pode ser nulo");
    }

    /**
     * Verifica existência, tipo e permissão de leitura do arquivo antes de delegar ao repositório.
     *
     * @param filePath caminho local do arquivo JSON de espectro
     * @return espectro validado conforme {@code spectrum/v1}
     * @throws SpectrumException se o caminho for inválido, inacessível ou violar o contrato
     */
    public Spectrum execute(Path filePath) {
        if (filePath == null) {
            throw new SpectrumException("Nenhum arquivo foi selecionado.");
        }
        if (!Files.exists(filePath)) {
            throw new SpectrumException("Arquivo não encontrado: " + filePath.getFileName());
        }
        if (!Files.isRegularFile(filePath)) {
            throw new SpectrumException("O caminho selecionado não é um arquivo válido: " + filePath.getFileName());
        }
        if (!Files.isReadable(filePath)) {
            throw new SpectrumException("Sem permissão de leitura para o arquivo: " + filePath.getFileName());
        }
        return repository.loadFromFile(filePath);
    }
}

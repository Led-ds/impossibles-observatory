package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.SpectrumException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Caso de uso responsável por carregar e validar um pacote científico {@code analysis/1} local.
 *
 * <p>Aceita o diretório do pacote ou o caminho direto para {@code analysis-manifest.json}
 * dentro do pacote, recusando links simbólicos e arquivos/diretórios operacionais.</p>
 */
public class LoadAnalysisPackageUseCase {

    public static final String MANIFEST_FILE_NAME = "analysis-manifest.json";

    private final AnalysisPackageRepository repository;

    public LoadAnalysisPackageUseCase(AnalysisPackageRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository não pode ser nulo");
    }

    /**
     * Valida pré-condições de entrada e delega a leitura segura ao {@link AnalysisPackageRepository}.
     *
     * @param selectedPath diretório do pacote {@code analysis/1} ou caminho para {@code analysis-manifest.json}
     * @return pacote científico validado
     * @throws SpectrumException se o caminho não existir, for inseguro ou não representar um pacote concluído
     */
    public AnalysisPackage execute(Path selectedPath) {
        if (selectedPath == null) {
            throw new SpectrumException("Nenhum pacote de análise foi selecionado.");
        }
        if (!Files.exists(selectedPath)) {
            throw new SpectrumException("Pacote de análise não encontrado: " + selectedPath.getFileName());
        }
        if (Files.isSymbolicLink(selectedPath)) {
            throw new SpectrumException("Links simbólicos não são aceitos como pacote de análise: " + selectedPath.getFileName());
        }

        Path packageDir;
        if (Files.isDirectory(selectedPath)) {
            packageDir = selectedPath;
        } else if (Files.isRegularFile(selectedPath)
                && MANIFEST_FILE_NAME.equals(selectedPath.getFileName().toString())
                && selectedPath.getParent() != null) {
            packageDir = selectedPath.getParent();
        } else {
            throw new SpectrumException(
                    "Selecione o diretório de um pacote analysis/1 contendo '" + MANIFEST_FILE_NAME + "'."
            );
        }

        if (Files.isSymbolicLink(packageDir)) {
            throw new SpectrumException("Diretório do pacote não pode ser link simbólico.");
        }
        return repository.loadFromDirectory(packageDir);
    }
}

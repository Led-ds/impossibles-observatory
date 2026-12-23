package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogModels;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * Porta de armazenamento físico seguro de artefatos científicos em diretório local configurável.
 *
 * <p>Preserva os bytes originais validados usando staging temporário com marcador de propriedade
 * e publicação segura, sem nunca modificar ou remover arquivos originais dos projetos irmãos.</p>
 */
public interface ArtifactStore {

    /**
     * Grava os bytes já validados em um diretório temporário de staging com marcador de propriedade.
     *
     * @param contractFolder subpasta lógica do contrato ({@code analysis-v1} ou {@code spectrum-v1})
     * @param analysisId identificador seguro da análise no catálogo
     * @param filesByRelativeName mapa de nome de arquivo relativo -> bytes originais validados
     * @return handle para publicação, rollback ou limpeza do staging
     */
    StagedPackage stageFiles(String contractFolder, String analysisId, Map<String, byte[]> filesByRelativeName);

    /**
     * Resolve o caminho de um artefato catalogado, valida proteção contra path traversal e symlinks,
     * e confirma tamanho exato e hash SHA-256 contra o registro do catálogo.
     *
     * @throws com.hydra21.observatory.domain.CatalogIntegrityException se o artefato estiver ausente ou adulterado
     */
    Path resolveAndVerifyArtifact(CatalogModels.CatalogArtifactRef artifactRef);

    /**
     * Resolve o diretório raiz de um pacote catalogado validando contenção no repositório local.
     */
    Path resolvePackageDirectory(String packageRelpath);

    /**
     * Reconcilia diretórios de staging e transações pendentes interrompidas cujo processo criador
     * já foi encerrado, preservando transações ativas, entradas desconhecidas e pacotes não rastreados.
     *
     * @param committedPackageRelpaths conjunto de {@code package_relpath} confirmados no SQLite
     */
    CatalogModels.RecoveryReport reconcileInterruptedStaging(Set<String> committedPackageRelpaths);

    /**
     * Representa um conjunto de arquivos gravados em staging aguardando publicação coordenada com o SQLite.
     */
    interface StagedPackage {

        String finalPackageRelpath();

        /**
         * Publica o diretório de staging no destino definitivo sem sobrescrever artefatos existentes.
         */
        void publish();

        /**
         * Remove o marcador de transação pendente após a confirmação ({@code COMMIT}) no SQLite.
         */
        void confirmCommitted();

        /**
         * Remove apenas o diretório temporário de staging desta transação.
         */
        void cleanupStaging();

        /**
         * Reverte a publicação removendo exclusivamente o diretório movido por esta transação
         * caso o commit do SQLite falhe após {@link #publish()}.
         */
        void rollbackPublished();
    }
}

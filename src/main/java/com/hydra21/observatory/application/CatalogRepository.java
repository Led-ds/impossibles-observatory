package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogModels;

import java.util.List;
import java.util.Optional;

/**
 * Porta de persistência do catálogo relacional local (SQLite).
 */
public interface CatalogRepository {

    Optional<CatalogModels.CatalogAnalysisEntry> findAnalysisById(String analysisId);

    List<CatalogModels.CatalogArtifactRef> findArtifactsByAnalysisId(String analysisId);

    List<CatalogModels.CatalogAnalysisEntry> listAllAnalyses();

    List<CatalogModels.CatalogSession> listAllSessions();

    /**
     * Persiste sessão, análise e referências de artefatos dentro de uma transação SQL explícita,
     * executando {@code publishFilesStep} antes da confirmação ({@code COMMIT}).
     *
     * @throws com.hydra21.observatory.domain.CatalogConflictException em caso de violação concorrente de unicidade
     */
    void persistImportedAnalysis(
            CatalogModels.CatalogSession session,
            CatalogModels.CatalogAnalysisEntry entry,
            List<CatalogModels.CatalogArtifactRef> artifacts,
            Runnable publishFilesStep
    );

    /**
     * Remove registros que permaneceram em estado {@code STAGING} após encerramento abrupto.
     *
     * @return quantidade de registros órfãos removidos
     */
    int removeOrphanStagingRecords();
}

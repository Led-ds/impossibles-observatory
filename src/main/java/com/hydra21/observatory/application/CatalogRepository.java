package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.HistoryModels;

import java.util.List;
import java.util.Optional;

/**
 * Porta de persistência do catálogo relacional local (SQLite).
 */
public interface CatalogRepository {

    Optional<CatalogModels.CatalogAnalysisEntry> findAnalysisById(String analysisId);

    Optional<CatalogModels.CatalogSession> findSessionById(String sessionId);

    List<CatalogModels.CatalogArtifactRef> findArtifactsByAnalysisId(String analysisId);

    List<CatalogModels.CatalogAnalysisEntry> listAllAnalyses();

    List<CatalogModels.CatalogSession> listAllSessions();

    /**
     * Consulta o histórico de análises confirmadas com filtros combináveis, ordenação e paginação.
     */
    HistoryModels.HistoryPage queryAnalyses(
            HistoryModels.HistoryFilter filter,
            HistoryModels.SortField sortField,
            HistoryModels.SortDirection sortDirection,
            int pageIndex,
            int pageSize
    );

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

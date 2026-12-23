package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogIntegrityException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.HistoryModels;
import com.hydra21.observatory.domain.SpectrumException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Serviço de aplicação para consulta paginada/filtrada do histórico de observações e
 * inspeção de detalhes, proveniência e integridade de artefatos (IO-003).
 *
 * <p>Nunca exclui evidências científicas nem apaga registros cujos artefatos estejam ausentes
 * ou adulterados — apenas sinaliza explicitamente a condição encontrada.</p>
 */
public class ObservationHistoryService {

    public static final int DEFAULT_PAGE_SIZE = 20;

    private final CatalogRepository catalogRepository;
    private final ArtifactStore artifactStore;

    public ObservationHistoryService(CatalogRepository catalogRepository, ArtifactStore artifactStore) {
        this.catalogRepository = Objects.requireNonNull(catalogRepository, "catalogRepository não pode ser nulo");
        this.artifactStore = Objects.requireNonNull(artifactStore, "artifactStore não pode ser nulo");
    }

    /**
     * Executa consulta paginada do histórico com filtros e ordenação seguros.
     */
    public HistoryModels.HistoryPage search(
            HistoryModels.HistoryFilter filter,
            HistoryModels.SortField sortField,
            HistoryModels.SortDirection direction,
            int pageIndex,
            int pageSize
    ) {
        HistoryModels.HistoryFilter effectiveFilter = filter == null ? HistoryModels.HistoryFilter.empty() : filter;
        HistoryModels.SortField effectiveSort = sortField == null ? HistoryModels.SortField.IMPORTED_AT : sortField;
        HistoryModels.SortDirection effectiveDir = direction == null ? HistoryModels.SortDirection.DESC : direction;
        int safePage = Math.max(0, pageIndex);
        int safeSize = Math.max(1, Math.min(pageSize <= 0 ? DEFAULT_PAGE_SIZE : pageSize, 200));

        return catalogRepository.queryAnalyses(effectiveFilter, effectiveSort, effectiveDir, safePage, safeSize);
    }

    /**
     * Carrega detalhes completos da sessão, análise e verificação individual de integridade/disponibilidade
     * de todos os artefatos registrados, preservando o catálogo em caso de arquivos ausentes ou adulterados.
     */
    public HistoryModels.AnalysisHistoryDetail loadDetailWithIntegrityCheck(String analysisId) {
        CatalogModels.CatalogAnalysisEntry analysis = catalogRepository.findAnalysisById(analysisId)
                .orElseThrow(() -> new SpectrumException("Análise não encontrada no histórico: " + analysisId));

        CatalogModels.CatalogSession session = catalogRepository.findSessionById(analysis.sessionId())
                .orElseThrow(() -> new SpectrumException("Sessão não encontrada no histórico: " + analysis.sessionId()));

        List<CatalogModels.CatalogArtifactRef> refs = catalogRepository.findArtifactsByAnalysisId(analysisId);
        List<HistoryModels.ArtifactCheckResult> checks = new ArrayList<>(refs.size());

        for (CatalogModels.CatalogArtifactRef ref : refs) {
            checks.add(verifyArtifactAvailability(ref));
        }

        return new HistoryModels.AnalysisHistoryDetail(session, analysis, checks);
    }

    private HistoryModels.ArtifactCheckResult verifyArtifactAvailability(CatalogModels.CatalogArtifactRef ref) {
        try {
            artifactStore.resolveAndVerifyArtifact(ref);
            return new HistoryModels.ArtifactCheckResult(
                    ref,
                    HistoryModels.ArtifactAvailability.OK,
                    "SHA-256 e tamanho (" + ref.byteCount() + " B) verificados."
            );
        } catch (CatalogIntegrityException e) {
            String msg = e.getMessage() == null ? "Falha de integridade." : e.getMessage();
            HistoryModels.ArtifactAvailability availability;
            String lower = msg.toLowerCase();
            if (lower.contains("ausente")) {
                availability = HistoryModels.ArtifactAvailability.MISSING;
            } else if (lower.contains("adulterado") || lower.contains("sha-256") || lower.contains("tamanho divergente")) {
                availability = HistoryModels.ArtifactAvailability.TAMPERED;
            } else {
                availability = HistoryModels.ArtifactAvailability.UNSAFE_PATH;
            }
            return new HistoryModels.ArtifactCheckResult(ref, availability, msg);
        }
    }
}

package com.hydra21.observatory.domain;

import java.util.List;
import java.util.Optional;

/**
 * Modelos imutáveis para consulta filtrada, ordenada, paginada e detalhada do histórico de observações (IO-003).
 */
public final class HistoryModels {

    private HistoryModels() {
    }

    /**
     * Critérios combináveis de filtragem do histórico de análises catalogadas.
     */
    public record HistoryFilter(
            Optional<String> sessionIdQuery,
            Optional<String> analysisIdQuery,
            Optional<SourceKind> scientificOrigin,
            Optional<String> ingestionModality,
            Optional<String> contractVersion,
            Optional<OperationalStatus> operationalStatus,
            Optional<ScientificOutcome> scientificOutcome,
            Optional<String> importedFromUtc,
            Optional<String> importedToUtc
    ) {
        public static HistoryFilter empty() {
            return new HistoryFilter(
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty()
            );
        }
    }

    /**
     * Campos permitidos para ordenação segura (mapeados para nomes fixos de colunas SQL).
     */
    public enum SortField {
        IMPORTED_AT,
        SESSION_ID,
        ANALYSIS_ID,
        CONTRACT_VERSION,
        SCIENTIFIC_OUTCOME
    }

    public enum SortDirection {
        DESC,
        ASC
    }

    /**
     * Página de resultados do histórico com metadados de paginação.
     */
    public record HistoryPage(
            List<CatalogModels.CatalogAnalysisEntry> items,
            int pageIndex,
            int pageSize,
            long totalItems
    ) {
        public HistoryPage {
            items = items == null ? List.of() : List.copyOf(items);
        }

        public int totalPages() {
            if (totalItems <= 0 || pageSize <= 0) {
                return 1;
            }
            return (int) Math.ceil((double) totalItems / pageSize);
        }

        public boolean hasPrevious() {
            return pageIndex > 0;
        }

        public boolean hasNext() {
            return pageIndex + 1 < totalPages();
        }
    }

    /**
     * Estado de integridade e disponibilidade de um artefato catalogado no disco.
     */
    public enum ArtifactAvailability {
        OK("Íntegro"),
        MISSING("Ausente"),
        TAMPERED("Adulterado"),
        UNSAFE_PATH("Caminho inseguro");

        private final String displayLabel;

        ArtifactAvailability(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    /**
     * Resultado individual da verificação de disponibilidade e SHA-256 de um artefato.
     */
    public record ArtifactCheckResult(
            CatalogModels.CatalogArtifactRef artifact,
            ArtifactAvailability status,
            String detail
    ) {
    }

    /**
     * Visão detalhada de uma análise no histórico, unindo sessão, metadados e verificação de artefatos.
     */
    public record AnalysisHistoryDetail(
            CatalogModels.CatalogSession session,
            CatalogModels.CatalogAnalysisEntry analysis,
            List<ArtifactCheckResult> artifacts
    ) {
        public AnalysisHistoryDetail {
            artifacts = artifacts == null ? List.of() : List.copyOf(artifacts);
        }

        public boolean allArtifactsHealthy() {
            return !artifacts.isEmpty() && artifacts.stream().allMatch(a -> a.status() == ArtifactAvailability.OK);
        }
    }
}

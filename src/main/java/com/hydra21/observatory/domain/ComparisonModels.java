package com.hydra21.observatory.domain;

import java.util.List;

/**
 * Modelos imutáveis do serviço documental de comparação entre duas análises catalogadas (IO-004).
 *
 * <p>Nunca emite veredito de equivalência científica nem confirmação física de hidrogênio;
 * limita-se a documentar compatibilidade técnica de escalas, diferenças de parâmetros,
 * advertências e ressalvas por metadados ausentes.</p>
 */
public final class ComparisonModels {

    private ComparisonModels() {
    }

    /**
     * Classificação técnica de comparabilidade de escalas/parâmetros entre duas análises.
     */
    public enum ComparabilityLevel {
        COMPATIBLE_SCALES("Escalas compatíveis (com ressalvas documentadas)"),
        COMPATIBLE_SCALES_WITH_DIFFERENCES("Escalas compatíveis com diferenças de processamento"),
        INCOMPATIBLE_SCALES("Escalas ou unidades incompatíveis — sem equivalência quantitativa");

        private final String displayLabel;

        ComparabilityLevel(String displayLabel) {
            this.displayLabel = displayLabel;
        }

        public String displayLabel() {
            return displayLabel;
        }
    }

    /**
     * Linha comparativa de um parâmetro ou metadado entre as análises A e B.
     */
    public record ParameterDifference(
            String parameter,
            String valueA,
            String valueB,
            boolean differs,
            String note
    ) {
    }

    /**
     * Relatório documental completo da comparação entre duas análises catalogadas.
     */
    public record ComparisonReport(
            CatalogModels.CatalogAnalysisEntry analysisA,
            CatalogModels.CatalogAnalysisEntry analysisB,
            ComparabilityLevel level,
            boolean canSynchronizeYAxis,
            List<String> warnings,
            List<String> caveats,
            List<ParameterDifference> differences
    ) {
        public ComparisonReport {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            caveats = caveats == null ? List.of() : List.copyOf(caveats);
            differences = differences == null ? List.of() : List.copyOf(differences);
        }
    }
}

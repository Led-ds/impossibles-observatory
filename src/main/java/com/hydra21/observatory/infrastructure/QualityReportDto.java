package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * DTO de deserialização Jackson para {@code quality.json} no contrato {@code quality/1}.
 */
public record QualityReportDto(
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("analysis_id") String analysisId,
        @JsonProperty("operational_status") String operationalStatus,
        @JsonProperty("scientific_outcome") String scientificOutcome,
        @JsonProperty("is_scientifically_valid") Boolean scientificallyValid,
        @JsonProperty("mask_summary") MaskSummaryDto maskSummary,
        @JsonProperty("metrics") Map<String, Object> metrics,
        @JsonProperty("issues") List<IssueDto> issues,
        @JsonProperty("metadata_limitations") List<String> metadataLimitations,
        @JsonProperty("inconclusive_reasons") List<String> inconclusiveReasons
) {
    public record MaskSummaryDto(
            @JsonProperty("total_bins") Integer totalBins,
            @JsonProperty("unmasked_bins") Integer unmaskedBins,
            @JsonProperty("masked_bins") Integer maskedBins,
            @JsonProperty("mask_dc") Boolean maskDc,
            @JsonProperty("dc_mask_half_width_hz") Double dcMaskHalfWidthHz
    ) {
    }

    public record IssueDto(
            @JsonProperty("code") String code,
            @JsonProperty("severity") String severity,
            @JsonProperty("message") String message
    ) {
    }
}

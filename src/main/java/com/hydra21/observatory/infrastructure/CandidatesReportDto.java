package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * DTO de deserialização Jackson para {@code candidates.json} no contrato {@code candidates/1}.
 */
public record CandidatesReportDto(
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("analysis_id") String analysisId,
        @JsonProperty("detector_version") String detectorVersion,
        @JsonProperty("scientific_outcome") String scientificOutcome,
        @JsonProperty("candidate_count") Integer candidateCount,
        @JsonProperty("search_region_hz") List<Double> searchRegionHz,
        @JsonProperty("baseline_method") String baselineMethod,
        @JsonProperty("detector_config") Map<String, Object> detectorConfig,
        @JsonProperty("candidates") List<CandidateDto> candidates,
        @JsonProperty("limitations") List<String> limitations
) {
    public record CandidateDto(
            @JsonProperty("candidate_id") String candidateId,
            @JsonProperty("feature_class") String featureClass,
            @JsonProperty("center_offset_hz") Double centerOffsetHz,
            @JsonProperty("center_frequency_hz") Double centerFrequencyHz,
            @JsonProperty("peak_offset_hz") Double peakOffsetHz,
            @JsonProperty("center_estimator") String centerEstimator,
            @JsonProperty("width_hz") Double widthHz,
            @JsonProperty("width_definition") String widthDefinition,
            @JsonProperty("num_bins") Integer numBins,
            @JsonProperty("detection_metric") Double detectionMetric,
            @JsonProperty("metric_unit") String metricUnit,
            @JsonProperty("peak_z_score") Double peakZScore,
            @JsonProperty("integrated_z_score") Double integratedZScore,
            @JsonProperty("peak_excess_db") Double peakExcessDb,
            @JsonProperty("start_offset_hz") Double startOffsetHz,
            @JsonProperty("end_offset_hz") Double endOffsetHz,
            @JsonProperty("flags") List<String> flags
    ) {
    }
}

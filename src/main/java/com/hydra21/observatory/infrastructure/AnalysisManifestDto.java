package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * DTO de deserialização Jackson para {@code analysis-manifest.json} no contrato {@code analysis/1}.
 */
public record AnalysisManifestDto(
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("analysis_id") String analysisId,
        @JsonProperty("session_id") String sessionId,
        @JsonProperty("operational_status") String operationalStatus,
        @JsonProperty("scientific_outcome") String scientificOutcome,
        @JsonProperty("created_at_utc") String createdAtUtc,
        @JsonProperty("completed_at_utc") String completedAtUtc,
        @JsonProperty("provenance") ProvenanceDto provenance,
        @JsonProperty("parameters") ParametersDto parameters,
        @JsonProperty("references") ReferencesDto references,
        @JsonProperty("quality") ManifestQualityDto quality,
        @JsonProperty("result") ResultDto result,
        @JsonProperty("artifacts") List<ArtifactDto> artifacts,
        @JsonProperty("limitations") List<String> limitations
) {
    public record ProvenanceDto(
            @JsonProperty("source_session_ref") String sourceSessionRef,
            @JsonProperty("input_contract_version") String inputContractVersion,
            @JsonProperty("ingestion_modality") String ingestionModality,
            @JsonProperty("scientific_origin") String scientificOrigin,
            @JsonProperty("capture_manifest_sha256") String captureManifestSha256,
            @JsonProperty("raw_data_sha256") String rawDataSha256,
            @JsonProperty("raw_data_sha512") String rawDataSha512,
            @JsonProperty("segment_count") Integer segmentCount,
            @JsonProperty("segment_hashes") List<SegmentHashDto> segmentHashes,
            @JsonProperty("software") SoftwareDto software,
            @JsonProperty("dependencies") Map<String, String> dependencies
    ) {
    }

    public record SegmentHashDto(
            @JsonProperty("index") Integer index,
            @JsonProperty("name") String name,
            @JsonProperty("sha256") String sha256,
            @JsonProperty("sha512") String sha512
    ) {
    }

    public record SoftwareDto(
            @JsonProperty("name") String name,
            @JsonProperty("version") String version,
            @JsonProperty("git_commit") String gitCommit
    ) {
    }

    public record ParametersDto(
            @JsonProperty("sample_rate_hz") Double sampleRateHz,
            @JsonProperty("fft_size") Integer fftSize,
            @JsonProperty("overlap_samples") Integer overlapSamples,
            @JsonProperty("step_samples") Integer stepSamples,
            @JsonProperty("window_name") String windowName,
            @JsonProperty("dc_policy") String dcPolicy,
            @JsonProperty("estimator_version") String estimatorVersion,
            @JsonProperty("normalization") String normalization,
            @JsonProperty("averaging") String averaging,
            @JsonProperty("units") String units,
            @JsonProperty("bin_spacing_hz") Double binSpacingHz,
            @JsonProperty("enbw_bins") Double enbwBins,
            @JsonProperty("enbw_hz") Double enbwHz,
            @JsonProperty("samples_processed") Long samplesProcessed,
            @JsonProperty("samples_discarded_tail") Long samplesDiscardedTail,
            @JsonProperty("valid_windows") Integer validWindows,
            @JsonProperty("search_region_hz") List<Double> searchRegionHz,
            @JsonProperty("detector_version") String detectorVersion,
            @JsonProperty("detector_config") Map<String, Object> detectorConfig,
            @JsonProperty("config_sha256") String configSha256
    ) {
    }

    public record ReferencesDto(
            @JsonProperty("center_frequency_hz") Double centerFrequencyHz,
            @JsonProperty("frequency_axis_kind") String frequencyAxisKind,
            @JsonProperty("frequency_reference") String frequencyReference,
            @JsonProperty("rest_frequency_hz") Double restFrequencyHz,
            @JsonProperty("doppler_correction") String dopplerCorrection
    ) {
    }

    public record ManifestQualityDto(
            @JsonProperty("is_scientifically_valid") Boolean scientificallyValid,
            @JsonProperty("quality_status") String qualityStatus,
            @JsonProperty("warnings") List<String> warnings,
            @JsonProperty("errors") List<String> errors,
            @JsonProperty("effective_segments") Integer effectiveSegments,
            @JsonProperty("excluded_segments") Integer excludedSegments,
            @JsonProperty("mask_summary") Map<String, Object> maskSummary
    ) {
    }

    public record ResultDto(
            @JsonProperty("scientific_outcome") String scientificOutcome,
            @JsonProperty("candidate_count") Integer candidateCount,
            @JsonProperty("detector_version") String detectorVersion
    ) {
    }

    public record ArtifactDto(
            @JsonProperty("path") String path,
            @JsonProperty("media_type") String mediaType,
            @JsonProperty("sha256") String sha256,
            @JsonProperty("byte_count") Long byteCount,
            @JsonProperty("description") String description,
            @JsonProperty("units") String units
    ) {
    }
}

package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * DTO de deserialização JSON para o contrato provisório spectrum/v1.
 */
public record SpectrumDto(
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("session_id") String sessionId,
        @JsonProperty("source_kind") String sourceKind,
        @JsonProperty("sample_rate_hz") Double sampleRateHz,
        @JsonProperty("fft_size") Integer fftSize,
        @JsonProperty("offset_hz") List<Double> offsetHz,
        @JsonProperty("power_db_relative") List<Double> powerDbRelative,
        @JsonProperty("candidate_offset_hz") Double candidateOffsetHz,
        @JsonProperty("center_frequency_hz") Double centerFrequencyHz
) {
}

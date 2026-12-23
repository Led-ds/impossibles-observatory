package com.hydra21.observatory.infrastructure;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Utilitário de teste para gerar pacotes {@code analysis/1} sintéticos válidos (com SHA-256 real)
 * em diretórios temporários isolados.
 */
public final class AnalysisPackageTestSupport {

    private AnalysisPackageTestSupport() {
    }

    public static Path writeValidPackage(
            Path packageDir,
            String analysisId,
            String operationalStatus,
            String scientificOutcome,
            boolean scientificallyValid,
            boolean withCandidate,
            boolean absoluteAxis
    ) throws IOException {
        Files.createDirectories(packageDir);

        double centerFreq = absoluteAxis ? 1_420_405_800.0 : 0.0;
        String axisKind = absoluteAxis ? "absolute_observed_hz" : "relative_baseband_hz";
        String centerFreqJson = absoluteAxis ? "1420405800.0" : "null";

        // 8 bins: índices 0 e 7 mascarados (borda), índice 4 mascarado (DC=0 Hz) -> 2 segmentos válidos (1..3 e 5..6)
        StringBuilder csv = new StringBuilder();
        csv.append("# schema=spectrum_csv/1 estimator=psd_bilateral_exp/v1 units=normalized_iq_power_per_hz scale=linear window=hann_periodic fft_size=8 overlap_samples=0\n");
        csv.append("frequency_hz,offset_hz,spectral_value,is_valid\n");
        double[] offsets = {-4000.0, -3000.0, -2000.0, -1000.0, 0.0, 1000.0, 2000.0, 3000.0};
        double[] values = {1.0e-6, 1.2e-6, 4.5e-5, 1.1e-6, 9.0e-6, 1.3e-6, 1.4e-6, 1.0e-6};
        boolean[] valid = {false, true, true, true, false, true, true, false};
        for (int i = 0; i < offsets.length; i++) {
            double freq = absoluteAxis ? (centerFreq + offsets[i]) : offsets[i];
            csv.append(freq).append(",")
                    .append(offsets[i]).append(",")
                    .append(values[i]).append(",")
                    .append(valid[i]).append("\n");
        }
        byte[] csvBytes = csv.toString().getBytes(StandardCharsets.UTF_8);

        String issuesJson = scientificallyValid
                ? "[]"
                : "[{\"code\":\"DEGENERATE_CONSTANT_SIGNAL\",\"severity\":\"error\",\"message\":\"Sinal degenerado.\"}]";
        String inconclusiveJson = scientificallyValid
                ? "[]"
                : "[\"Sinal degenerado.\"]";

        String qualityJson = """
                {
                  "schema_version": "quality/1",
                  "analysis_id": "%s",
                  "operational_status": "%s",
                  "scientific_outcome": "%s",
                  "is_scientifically_valid": %s,
                  "mask_summary": {
                    "total_bins": 8,
                    "unmasked_bins": 5,
                    "masked_bins": 3,
                    "mask_dc": true,
                    "dc_mask_half_width_hz": 62.5
                  },
                  "metrics": {"num_samples": 64},
                  "issues": %s,
                  "metadata_limitations": ["Potência não calibrada."],
                  "inconclusive_reasons": %s
                }
                """.formatted(analysisId, operationalStatus, scientificOutcome, scientificallyValid, issuesJson, inconclusiveJson);
        byte[] qualityBytes = qualityJson.getBytes(StandardCharsets.UTF_8);

        String candidateEntry = withCandidate ? """
                [
                  {
                    "candidate_id": "cand-001",
                    "feature_class": "narrow",
                    "center_offset_hz": -2000.0,
                    "center_frequency_hz": %s,
                    "peak_offset_hz": -2000.0,
                    "center_estimator": "excess_linear_weighted_centroid",
                    "width_hz": 120.0,
                    "width_definition": "fwhm_equivalent",
                    "num_bins": 1,
                    "detection_metric": 18.5,
                    "metric_unit": "robust_z_score_sigma",
                    "peak_z_score": 18.5,
                    "integrated_z_score": 18.5,
                    "peak_excess_db": 15.2,
                    "start_offset_hz": -2500.0,
                    "end_offset_hz": -1500.0,
                    "flags": []
                  }
                ]
                """.formatted(absoluteAxis ? "1420403800.0" : "null") : "[]";

        String candidatesJson = """
                {
                  "schema_version": "candidates/1",
                  "analysis_id": "%s",
                  "detector_version": "robust_baseline_cluster/v1",
                  "scientific_outcome": "%s",
                  "candidate_count": %d,
                  "search_region_hz": [-3000.0, 2000.0],
                  "baseline_method": "iterative_mad_clipped_linear_regression_db",
                  "detector_config": {"mask_dc": true},
                  "candidates": %s,
                  "limitations": ["Não representa confirmação de HI 21 cm."]
                }
                """.formatted(analysisId, scientificOutcome, withCandidate ? 1 : 0, candidateEntry);
        byte[] candidatesBytes = candidatesJson.getBytes(StandardCharsets.UTF_8);

        Files.write(packageDir.resolve("spectrum.csv"), csvBytes);
        Files.write(packageDir.resolve("quality.json"), qualityBytes);
        Files.write(packageDir.resolve("candidates.json"), candidatesBytes);

        String dummySha = "a".repeat(64);
        String manifestJson = """
                {
                  "schema_version": "analysis/1",
                  "analysis_id": "%s",
                  "session_id": "test-session-001",
                  "operational_status": "%s",
                  "scientific_outcome": "%s",
                  "created_at_utc": "2026-12-23T12:00:00+00:00",
                  "completed_at_utc": "2026-12-23T12:00:01+00:00",
                  "provenance": {
                    "source_session_ref": "test_fixture_session",
                    "input_contract_version": "0.1.0-provisional",
                    "ingestion_modality": "file_iq",
                    "scientific_origin": "file_iq",
                    "capture_manifest_sha256": null,
                    "raw_data_sha256": null,
                    "raw_data_sha512": null,
                    "segment_count": 1,
                    "segment_hashes": [],
                    "software": {
                      "name": "spaceghost-spectrum",
                      "version": "0.1.0",
                      "git_commit": null
                    },
                    "dependencies": {
                      "python": "3.10.12",
                      "numpy": "2.2.6",
                      "scipy": "1.15.3",
                      "matplotlib": "3.10.9"
                    }
                  },
                  "parameters": {
                    "sample_rate_hz": 16000.0,
                    "fft_size": 8,
                    "overlap_samples": 0,
                    "step_samples": 8,
                    "window_name": "hann_periodic",
                    "dc_policy": "masked_within_plus_minus_62.5Hz",
                    "estimator_version": "psd_bilateral_exp/v1",
                    "normalization": "PSD bilateral complexa",
                    "averaging": "linear_power_mean",
                    "units": "normalized_iq_power_per_hz",
                    "bin_spacing_hz": 1000.0,
                    "enbw_bins": 1.5,
                    "enbw_hz": 1500.0,
                    "samples_processed": 64,
                    "samples_discarded_tail": 0,
                    "valid_windows": 8,
                    "search_region_hz": [-3000.0, 2000.0],
                    "detector_version": "robust_baseline_cluster/v1",
                    "detector_config": {"mask_dc": true},
                    "config_sha256": "%s"
                  },
                  "references": {
                    "center_frequency_hz": %s,
                    "frequency_axis_kind": "%s",
                    "frequency_reference": "UNKNOWN",
                    "rest_frequency_hz": 1420405800.0,
                    "doppler_correction": "NONE"
                  },
                  "quality": {
                    "is_scientifically_valid": %s,
                    "quality_status": "%s",
                    "warnings": [],
                    "errors": [],
                    "effective_segments": 8,
                    "excluded_segments": 0,
                    "mask_summary": {
                      "total_bins": 8,
                      "unmasked_bins": 5,
                      "masked_bins": 3
                    }
                  },
                  "result": {
                    "scientific_outcome": "%s",
                    "candidate_count": %d,
                    "detector_version": "robust_baseline_cluster/v1"
                  },
                  "artifacts": [
                    {
                      "path": "spectrum.csv",
                      "media_type": "text/csv",
                      "sha256": "%s",
                      "byte_count": %d,
                      "description": "PSD linear",
                      "units": "normalized_iq_power_per_hz"
                    },
                    {
                      "path": "quality.json",
                      "media_type": "application/json",
                      "sha256": "%s",
                      "byte_count": %d,
                      "description": "Qualidade",
                      "units": null
                    },
                    {
                      "path": "candidates.json",
                      "media_type": "application/json",
                      "sha256": "%s",
                      "byte_count": %d,
                      "description": "Candidatos",
                      "units": null
                    }
                  ],
                  "limitations": [
                    "PSD expressa em normalized_iq_power_per_hz; não calibrada em dBm.",
                    "Não representa confirmação de HI 21 cm."
                  ]
                }
                """.formatted(
                analysisId,
                operationalStatus,
                scientificOutcome,
                dummySha,
                centerFreqJson,
                axisKind,
                scientificallyValid,
                operationalStatus,
                scientificOutcome,
                withCandidate ? 1 : 0,
                sha256(csvBytes), csvBytes.length,
                sha256(qualityBytes), qualityBytes.length,
                sha256(candidatesBytes), candidatesBytes.length
        );
        Files.writeString(packageDir.resolve("analysis-manifest.json"), manifestJson, StandardCharsets.UTF_8);
        return packageDir;
    }

    public static String sha256(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

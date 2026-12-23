package com.hydra21.observatory.domain;

import java.util.List;
import java.util.Optional;

/**
 * Agregado imutável que representa um pacote científico completo no contrato {@code analysis/1}
 * produzido pelo SpaceGhost-Spectrum.
 *
 * <p>Preserva integralmente proveniência, parâmetros, referências científicas, qualidade,
 * candidatos, integridade SHA-256 dos artefatos e pontos de PSD linear ({@code normalized_iq_power_per_hz})
 * com suas máscaras {@code is_valid}, sem qualquer recálculo ou conversão silenciosa de escala.</p>
 */
public record AnalysisPackage(
        String schemaVersion,
        String analysisId,
        String sessionId,
        OperationalStatus operationalStatus,
        ScientificOutcome scientificOutcome,
        String createdAtUtc,
        String completedAtUtc,
        String manifestSha256,
        Provenance provenance,
        Parameters parameters,
        References references,
        Quality quality,
        List<Candidate> candidates,
        List<SpectrumPoint> spectrumPoints,
        List<ArtifactIntegrity> artifacts,
        List<String> limitations
) {
    /**
     * Garante todas as invariantes científicas e cruzadas do pacote na construção.
     */
    public AnalysisPackage {
        AnalysisPackageValidator.validate(
                schemaVersion,
                analysisId,
                sessionId,
                operationalStatus,
                scientificOutcome,
                createdAtUtc,
                completedAtUtc,
                manifestSha256,
                provenance,
                parameters,
                references,
                quality,
                candidates,
                spectrumPoints,
                artifacts,
                limitations
        );
        candidates = List.copyOf(candidates);
        spectrumPoints = List.copyOf(spectrumPoints);
        artifacts = List.copyOf(artifacts);
        limitations = List.copyOf(limitations);
    }

    public boolean hasCandidates() {
        return !candidates.isEmpty();
    }

    public double minValidSpectralValue() {
        double min = Double.POSITIVE_INFINITY;
        for (SpectrumPoint point : spectrumPoints) {
            if (point.valid() && point.spectralValue() < min) {
                min = point.spectralValue();
            }
        }
        return Double.isFinite(min) ? min : 0.0;
    }

    public double maxValidSpectralValue() {
        double max = Double.NEGATIVE_INFINITY;
        for (SpectrumPoint point : spectrumPoints) {
            if (point.valid() && point.spectralValue() > max) {
                max = point.spectralValue();
            }
        }
        return Double.isFinite(max) ? max : 0.0;
    }

    /**
     * Proveniência da sessão de origem, hashes brutos e versão do software produtor.
     */
    public record Provenance(
            String sourceSessionRef,
            String inputContractVersion,
            String ingestionModality,
            SourceKind scientificOrigin,
            Optional<String> captureManifestSha256,
            Optional<String> rawDataSha256,
            Optional<String> rawDataSha512,
            int segmentCount,
            String softwareName,
            String softwareVersion,
            Optional<String> softwareGitCommit
    ) {
    }

    /**
     * Parâmetros de processamento espectral e detecção preservados do manifesto.
     */
    public record Parameters(
            double sampleRateHz,
            int fftSize,
            int overlapSamples,
            int stepSamples,
            String windowName,
            String dcPolicy,
            String estimatorVersion,
            String normalization,
            String averaging,
            String units,
            double binSpacingHz,
            double enbwBins,
            double enbwHz,
            long samplesProcessed,
            long samplesDiscardedTail,
            int validWindows,
            double searchRegionMinHz,
            double searchRegionMaxHz,
            String detectorVersion,
            String configSha256
    ) {
    }

    /**
     * Referências de frequência e correções declaradas no pacote.
     */
    public record References(
            Optional<Double> centerFrequencyHz,
            FrequencyAxisKind frequencyAxisKind,
            String frequencyReference,
            double restFrequencyHz,
            String dopplerCorrection
    ) {
    }

    /**
     * Relatório de qualidade científica ({@code quality/1}), máscaras e motivos de inconclusão.
     */
    public record Quality(
            String schemaVersion,
            boolean scientificallyValid,
            OperationalStatus operationalStatus,
            ScientificOutcome scientificOutcome,
            int totalBins,
            int unmaskedBins,
            int maskedBins,
            boolean maskDc,
            double dcMaskHalfWidthHz,
            int effectiveSegments,
            int excludedSegments,
            List<QualityIssue> issues,
            List<String> metadataLimitations,
            List<String> inconclusiveReasons
    ) {
        public Quality {
            issues = issues == null ? List.of() : List.copyOf(issues);
            metadataLimitations = metadataLimitations == null ? List.of() : List.copyOf(metadataLimitations);
            inconclusiveReasons = inconclusiveReasons == null ? List.of() : List.copyOf(inconclusiveReasons);
        }
    }

    /**
     * Alerta ou erro de qualidade emitido pelo produtor em {@code quality.json}.
     */
    public record QualityIssue(String code, String severity, String message) {
    }

    /**
     * Candidato espectral descritivo listado em {@code candidates.json}.
     */
    public record Candidate(
            String candidateId,
            String featureClass,
            double centerOffsetHz,
            Optional<Double> centerFrequencyHz,
            double peakOffsetHz,
            String centerEstimator,
            Optional<Double> widthHz,
            String widthDefinition,
            int numBins,
            double detectionMetric,
            String metricUnit,
            double peakZScore,
            double integratedZScore,
            double peakExcessDb,
            double startOffsetHz,
            double endOffsetHz,
            List<String> flags
    ) {
        public Candidate {
            flags = flags == null ? List.of() : List.copyOf(flags);
        }
    }

    /**
     * Ponto individual do espectro linear ({@code spectrum.csv}) com sua máscara {@code is_valid}.
     */
    public record SpectrumPoint(double frequencyHz, double offsetHz, double spectralValue, boolean valid) {
    }

    /**
     * Metadado de integridade criptográfica validada de um artefato do pacote.
     */
    public record ArtifactIntegrity(
            String path,
            String mediaType,
            String sha256,
            long byteCount,
            Optional<String> units
    ) {
    }
}

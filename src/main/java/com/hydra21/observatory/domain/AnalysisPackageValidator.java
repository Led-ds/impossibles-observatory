package com.hydra21.observatory.domain;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Regras puras de validação do contrato científico {@code analysis/1} e consistência cruzada
 * entre manifesto, qualidade, candidatos e {@code spectrum.csv}.
 */
public final class AnalysisPackageValidator {

    public static final String SUPPORTED_ANALYSIS_SCHEMA = "analysis/1";
    public static final String SUPPORTED_QUALITY_SCHEMA = "quality/1";
    public static final String SUPPORTED_CANDIDATES_SCHEMA = "candidates/1";
    public static final String SUPPORTED_SPECTRUM_CSV_SCHEMA = "spectrum_csv/1";
    public static final String SUPPORTED_PSD_UNITS = "normalized_iq_power_per_hz";
    public static final String SUPPORTED_ESTIMATOR_VERSION = "psd_bilateral_exp/v1";
    public static final String SUPPORTED_DETECTOR_VERSION = "robust_baseline_cluster/v1";
    public static final String SUPPORTED_WINDOW_NAME = "hann_periodic";
    public static final String SUPPORTED_AVERAGING = "linear_power_mean";
    public static final String SUPPORTED_DOPPLER_CORRECTION = "NONE";

    private static final Pattern ANALYSIS_ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    private AnalysisPackageValidator() {
    }

    /**
     * Valida todas as invariantes estruturais, unidades e consistência cruzada do pacote {@code analysis/1}.
     *
     * @throws SpectrumValidationException se qualquer regra do contrato do produtor for violada
     */
    public static void validate(
            String schemaVersion,
            String analysisId,
            String sessionId,
            OperationalStatus operationalStatus,
            ScientificOutcome scientificOutcome,
            String createdAtUtc,
            String completedAtUtc,
            String manifestSha256,
            AnalysisPackage.Provenance provenance,
            AnalysisPackage.Parameters parameters,
            AnalysisPackage.References references,
            AnalysisPackage.Quality quality,
            List<AnalysisPackage.Candidate> candidates,
            List<AnalysisPackage.SpectrumPoint> spectrumPoints,
            List<AnalysisPackage.ArtifactIntegrity> artifacts,
            List<String> limitations
    ) {
        if (!SUPPORTED_ANALYSIS_SCHEMA.equals(schemaVersion)) {
            throw new SpectrumValidationException(
                    "Versão de schema incompatível no manifesto: '" + schemaVersion
                            + "'. Esperado '" + SUPPORTED_ANALYSIS_SCHEMA + "'."
            );
        }
        if (analysisId == null || !ANALYSIS_ID_PATTERN.matcher(analysisId).matches()) {
            throw new SpectrumValidationException("Campo 'analysis_id' inválido ou ausente.");
        }
        if (sessionId == null || sessionId.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente ou vazio: 'session_id'.");
        }
        if (operationalStatus == null || scientificOutcome == null) {
            throw new SpectrumValidationException("Estados operacional e científico são obrigatórios.");
        }
        if (createdAtUtc == null || createdAtUtc.isBlank() || completedAtUtc == null || completedAtUtc.isBlank()) {
            throw new SpectrumValidationException("Timestamps 'created_at_utc' e 'completed_at_utc' são obrigatórios.");
        }
        if (manifestSha256 == null || !SHA256_PATTERN.matcher(manifestSha256).matches()) {
            throw new SpectrumValidationException("Hash SHA-256 do manifesto inválido.");
        }

        validateProvenance(provenance);
        validateParameters(parameters);
        validateReferences(references);
        validateQuality(operationalStatus, scientificOutcome, quality, parameters.fftSize());
        validateCandidates(scientificOutcome, candidates);
        validateSpectrumPoints(spectrumPoints, parameters.fftSize(), quality);

        if (artifacts == null || artifacts.size() < 3) {
            throw new SpectrumValidationException("Pacote analysis/1 deve declarar ao menos os 3 artefatos obrigatórios.");
        }
        if (limitations == null || limitations.isEmpty()) {
            throw new SpectrumValidationException("Campo 'limitations' deve conter ao menos uma limitação explícita.");
        }
    }

    private static void validateProvenance(AnalysisPackage.Provenance provenance) {
        if (provenance == null) {
            throw new SpectrumValidationException("Bloco obrigatório ausente: 'provenance'.");
        }
        if (provenance.sourceSessionRef() == null || provenance.sourceSessionRef().isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'provenance.source_session_ref'.");
        }
        if (provenance.scientificOrigin() == null) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'provenance.scientific_origin'.");
        }
        if (!"spaceghost-spectrum".equals(provenance.softwareName())) {
            throw new SpectrumValidationException(
                    "Software produtor inesperado em 'provenance.software.name': '" + provenance.softwareName() + "'."
            );
        }
        if (provenance.segmentCount() < 0) {
            throw new SpectrumValidationException("Campo 'provenance.segment_count' não pode ser negativo.");
        }
    }

    private static void validateParameters(AnalysisPackage.Parameters parameters) {
        if (parameters == null) {
            throw new SpectrumValidationException("Bloco obrigatório ausente: 'parameters'.");
        }
        if (!Double.isFinite(parameters.sampleRateHz()) || parameters.sampleRateHz() <= 0.0) {
            throw new SpectrumValidationException("Campo 'parameters.sample_rate_hz' deve ser finito e positivo.");
        }
        if (parameters.fftSize() < 2) {
            throw new SpectrumValidationException("Campo 'parameters.fft_size' deve ser inteiro >= 2.");
        }
        if (parameters.overlapSamples() < 0 || parameters.stepSamples() < 1) {
            throw new SpectrumValidationException("Parâmetros de sobreposição/passo inválidos em 'parameters'.");
        }
        if (!SUPPORTED_PSD_UNITS.equals(parameters.units())) {
            throw new SpectrumValidationException(
                    "Unidade científica incompatível em 'parameters.units': '" + parameters.units()
                            + "'. Esperado '" + SUPPORTED_PSD_UNITS + "'."
            );
        }
        if (!SUPPORTED_ESTIMATOR_VERSION.equals(parameters.estimatorVersion())) {
            throw new SpectrumValidationException(
                    "Versão de estimador incompatível: '" + parameters.estimatorVersion() + "'."
            );
        }
        if (!SUPPORTED_DETECTOR_VERSION.equals(parameters.detectorVersion())) {
            throw new SpectrumValidationException(
                    "Versão de detector incompatível: '" + parameters.detectorVersion() + "'."
            );
        }
        if (!SUPPORTED_WINDOW_NAME.equals(parameters.windowName()) || !SUPPORTED_AVERAGING.equals(parameters.averaging())) {
            throw new SpectrumValidationException("Janela ou método de média incompatível com o contrato analysis/1.");
        }
        if (!Double.isFinite(parameters.binSpacingHz()) || parameters.binSpacingHz() <= 0.0
                || !Double.isFinite(parameters.enbwBins()) || parameters.enbwBins() <= 0.0
                || !Double.isFinite(parameters.enbwHz()) || parameters.enbwHz() <= 0.0) {
            throw new SpectrumValidationException("Parâmetros espectrais (bin_spacing_hz / ENBW) devem ser finitos positivos.");
        }
        if (!Double.isFinite(parameters.searchRegionMinHz()) || !Double.isFinite(parameters.searchRegionMaxHz())
                || parameters.searchRegionMinHz() >= parameters.searchRegionMaxHz()) {
            throw new SpectrumValidationException("Intervalo 'parameters.search_region_hz' inválido.");
        }
        if (parameters.configSha256() == null || !SHA256_PATTERN.matcher(parameters.configSha256()).matches()) {
            throw new SpectrumValidationException("Campo 'parameters.config_sha256' deve ser um SHA-256 válido.");
        }
    }

    private static void validateReferences(AnalysisPackage.References references) {
        if (references == null) {
            throw new SpectrumValidationException("Bloco obrigatório ausente: 'references'.");
        }
        if (references.frequencyAxisKind() == null) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'references.frequency_axis_kind'.");
        }
        if (references.centerFrequencyHz().isPresent()) {
            double center = references.centerFrequencyHz().get();
            if (!Double.isFinite(center) || center < 0.0) {
                throw new SpectrumValidationException("Campo 'references.center_frequency_hz' deve ser finito >= 0 ou null.");
            }
        }
        if (references.frequencyAxisKind() == FrequencyAxisKind.ABSOLUTE_OBSERVED_HZ
                && references.centerFrequencyHz().isEmpty()) {
            throw new SpectrumValidationException(
                    "Eixo 'absolute_observed_hz' exige 'references.center_frequency_hz' informado."
            );
        }
        if (!Double.isFinite(references.restFrequencyHz()) || references.restFrequencyHz() <= 0.0) {
            throw new SpectrumValidationException("Campo 'references.rest_frequency_hz' deve ser finito positivo.");
        }
        if (!SUPPORTED_DOPPLER_CORRECTION.equals(references.dopplerCorrection())) {
            throw new SpectrumValidationException(
                    "Valor incompatível para 'references.doppler_correction': '" + references.dopplerCorrection() + "'."
            );
        }
    }

    private static void validateQuality(
            OperationalStatus manifestOperationalStatus,
            ScientificOutcome manifestScientificOutcome,
            AnalysisPackage.Quality quality,
            int fftSize
    ) {
        if (quality == null) {
            throw new SpectrumValidationException("Relatório de qualidade (quality.json) ausente.");
        }
        if (!SUPPORTED_QUALITY_SCHEMA.equals(quality.schemaVersion())) {
            throw new SpectrumValidationException(
                    "Versão de schema incompatível em quality.json: '" + quality.schemaVersion() + "'."
            );
        }
        if (quality.operationalStatus() != manifestOperationalStatus) {
            throw new SpectrumValidationException(
                    "Inconsistência de 'operational_status' entre manifesto (" + manifestOperationalStatus
                            + ") e quality.json (" + quality.operationalStatus() + ")."
            );
        }
        if (quality.scientificOutcome() != manifestScientificOutcome) {
            throw new SpectrumValidationException(
                    "Inconsistência de 'scientific_outcome' entre manifesto (" + manifestScientificOutcome
                            + ") e quality.json (" + quality.scientificOutcome() + ")."
            );
        }
        // Regra explícita do contrato analysis/1: análise cientificamente inválida só pode ser INCONCLUSIVE.
        if (!quality.scientificallyValid() && manifestScientificOutcome != ScientificOutcome.INCONCLUSIVE) {
            throw new SpectrumValidationException(
                    "Inconsistência científica: 'is_scientifically_valid=false' exige 'scientific_outcome=INCONCLUSIVE'."
            );
        }
        if (quality.totalBins() != fftSize) {
            throw new SpectrumValidationException(
                    "Inconsistência em 'mask_summary.total_bins' (" + quality.totalBins()
                            + ") frente a 'fft_size' (" + fftSize + ")."
            );
        }
        if (quality.unmaskedBins() < 0 || quality.maskedBins() < 0
                || quality.unmaskedBins() + quality.maskedBins() != quality.totalBins()) {
            throw new SpectrumValidationException("Contagem de bins mascarados/válidos inconsistente em quality.json.");
        }
    }

    private static void validateCandidates(
            ScientificOutcome scientificOutcome,
            List<AnalysisPackage.Candidate> candidates
    ) {
        if (candidates == null) {
            throw new SpectrumValidationException("Lista de candidatos não pode ser nula.");
        }
        // Regra explícita do contrato analysis/1: sem outcome CANDIDATE, a lista deve estar vazia.
        if (scientificOutcome != ScientificOutcome.CANDIDATE && !candidates.isEmpty()) {
            throw new SpectrumValidationException(
                    "Inconsistência em candidates.json: 'scientific_outcome=" + scientificOutcome
                            + "' exige lista de candidatos vazia."
            );
        }
        if (scientificOutcome == ScientificOutcome.CANDIDATE && candidates.isEmpty()) {
            throw new SpectrumValidationException(
                    "Inconsistência em candidates.json: 'scientific_outcome=CANDIDATE' exige ao menos um candidato."
            );
        }
        for (AnalysisPackage.Candidate candidate : candidates) {
            if (candidate == null || candidate.candidateId() == null || candidate.candidateId().isBlank()) {
                throw new SpectrumValidationException("Candidato inválido ou sem 'candidate_id'.");
            }
            if (!"narrow".equals(candidate.featureClass()) && !"broad".equals(candidate.featureClass())) {
                throw new SpectrumValidationException(
                        "Valor inválido para 'feature_class': '" + candidate.featureClass() + "'."
                );
            }
            if (!Double.isFinite(candidate.centerOffsetHz())
                    || !Double.isFinite(candidate.peakOffsetHz())
                    || !Double.isFinite(candidate.detectionMetric())
                    || !Double.isFinite(candidate.peakZScore())
                    || !Double.isFinite(candidate.integratedZScore())
                    || !Double.isFinite(candidate.peakExcessDb())
                    || !Double.isFinite(candidate.startOffsetHz())
                    || !Double.isFinite(candidate.endOffsetHz())) {
                throw new SpectrumValidationException(
                        "Candidato '" + candidate.candidateId() + "' contém valores numéricos não finitos."
                );
            }
            if (candidate.centerFrequencyHz().isPresent() && !Double.isFinite(candidate.centerFrequencyHz().get())) {
                throw new SpectrumValidationException("Campo 'center_frequency_hz' do candidato deve ser finito ou null.");
            }
            if (candidate.widthHz().isPresent() && !Double.isFinite(candidate.widthHz().get())) {
                throw new SpectrumValidationException("Campo 'width_hz' do candidato deve ser finito ou null.");
            }
            if (candidate.numBins() < 1) {
                throw new SpectrumValidationException("Campo 'num_bins' do candidato deve ser >= 1.");
            }
        }
    }

    private static void validateSpectrumPoints(
            List<AnalysisPackage.SpectrumPoint> points,
            int fftSize,
            AnalysisPackage.Quality quality
    ) {
        if (points == null || points.size() != fftSize) {
            throw new SpectrumValidationException(
                    "Quantidade de pontos em spectrum.csv (" + (points == null ? 0 : points.size())
                            + ") incompatível com 'fft_size' (" + fftSize + ")."
            );
        }
        double previousOffset = Double.NEGATIVE_INFINITY;
        int validCount = 0;
        for (int i = 0; i < points.size(); i++) {
            AnalysisPackage.SpectrumPoint point = points.get(i);
            if (point == null
                    || !Double.isFinite(point.frequencyHz())
                    || !Double.isFinite(point.offsetHz())
                    || !Double.isFinite(point.spectralValue())) {
                throw new SpectrumValidationException(
                        "Linha " + i + " de spectrum.csv contém valor numérico não finito."
                );
            }
            if (i > 0 && point.offsetHz() <= previousOffset) {
                throw new SpectrumValidationException(
                        "Coluna 'offset_hz' em spectrum.csv deve ser estritamente crescente (linha " + i + ")."
                );
            }
            previousOffset = point.offsetHz();
            if (point.valid()) {
                validCount++;
            }
        }
        if (validCount != quality.unmaskedBins()) {
            throw new SpectrumValidationException(
                    "Contagem de bins com is_valid=true em spectrum.csv (" + validCount
                            + ") diverge de 'mask_summary.unmasked_bins' (" + quality.unmaskedBins() + ")."
            );
        }
    }
}

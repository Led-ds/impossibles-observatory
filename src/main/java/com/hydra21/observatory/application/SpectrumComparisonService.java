package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.ComparisonModels;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Serviço documental de comparação entre duas análises do catálogo (IO-004), independente da UI JavaFX.
 *
 * <p>Avalia compatibilidade de contratos, unidades, escalas, normalização, eixo de frequência,
 * parâmetros de processamento, estados operacional/científico e metadados ausentes, sem nunca
 * normalizar, interpolar, recalcular FFT/PSD ou afirmar equivalência científica/confirmação de hidrogênio.</p>
 */
public class SpectrumComparisonService {

    public record LoadedComparison(
            LoadedDataset datasetA,
            LoadedDataset datasetB,
            ComparisonModels.ComparisonReport report
    ) {
    }

    private final CatalogRepository catalogRepository;
    private final CatalogService catalogService;

    public SpectrumComparisonService(CatalogRepository catalogRepository, CatalogService catalogService) {
        this.catalogRepository = Objects.requireNonNull(catalogRepository, "catalogRepository não pode ser nulo");
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService não pode ser nulo");
    }

    /**
     * Carrega ambas as análises do catálogo (com verificação de integridade SHA-256) e produz
     * o relatório comparativo documental.
     */
    public LoadedComparison loadAndCompare(String analysisIdA, String analysisIdB) {
        Objects.requireNonNull(analysisIdA, "analysisIdA não pode ser nulo");
        Objects.requireNonNull(analysisIdB, "analysisIdB não pode ser nulo");

        CatalogModels.CatalogAnalysisEntry entryA = catalogRepository.findAnalysisById(analysisIdA)
                .orElseThrow(() -> new com.hydra21.observatory.domain.SpectrumException(
                        "Análise A não encontrada no catálogo: " + analysisIdA));
        CatalogModels.CatalogAnalysisEntry entryB = catalogRepository.findAnalysisById(analysisIdB)
                .orElseThrow(() -> new com.hydra21.observatory.domain.SpectrumException(
                        "Análise B não encontrada no catálogo: " + analysisIdB));

        LoadedDataset datasetA = catalogService.openCatalogedAnalysis(analysisIdA);
        LoadedDataset datasetB = catalogService.openCatalogedAnalysis(analysisIdB);
        ComparisonModels.ComparisonReport report = compareMetadata(entryA, entryB);
        return new LoadedComparison(datasetA, datasetB, report);
    }

    /**
     * Compara exclusivamente os metadados e parâmetros documentados das análises A e B.
     */
    public ComparisonModels.ComparisonReport compareMetadata(
            CatalogModels.CatalogAnalysisEntry a,
            CatalogModels.CatalogAnalysisEntry b
    ) {
        List<String> warnings = new ArrayList<>();
        List<String> caveats = new ArrayList<>();
        List<ComparisonModels.ParameterDifference> diffs = new ArrayList<>();

        boolean sameUnits = Objects.equals(a.units(), b.units());
        boolean sameContract = Objects.equals(a.contractVersion(), b.contractVersion());
        boolean sameAxisKind = a.frequencyAxisKind() == b.frequencyAxisKind();
        boolean hasProcessingDiff = false;

        if (!sameUnits) {
            warnings.add(
                    "UNIDADES INCOMPATÍVEIS: A usa '" + a.units() + "' e B usa '" + b.units()
                            + "'. Não há equivalência quantitativa entre potência relativa em dB e PSD linear."
            );
        }
        if (!sameContract) {
            warnings.add(
                    "CONTRATOS DISTINTOS: A é '" + a.contractVersion() + "' e B é '" + b.contractVersion()
                            + "'. Metadados de qualidade, máscaras e estimador não são diretamente equiparáveis."
            );
        }
        if (!sameAxisKind) {
            warnings.add(
                    "TIPOS DE EIXO DE FREQUÊNCIA INCOMPATÍVEIS: A usa '" + a.frequencyAxisKind().contractValue()
                            + "' e B usa '" + b.frequencyAxisKind().contractValue() + "'."
            );
        }

        if (a.scientificOutcome() == ScientificOutcome.INCONCLUSIVE || b.scientificOutcome() == ScientificOutcome.INCONCLUSIVE) {
            warnings.add("ANÁLISE INCONCLUSIVA PRESENTE: resultados inconclusivos não devem ser interpretados como detecção ou ausência confirmada.");
        }
        if (isDegradedOrFailed(a.operationalStatus()) || isDegradedOrFailed(b.operationalStatus())) {
            warnings.add("ESTADO OPERACIONAL DEGRADADO/FALHO: ao menos uma análise possui operação DEGRADED ou FAILED.");
        }

        // Comparação sistemática de parâmetros
        diffs.add(diff("Contrato", a.contractVersion(), b.contractVersion(), !sameContract ? "Contratos distintos" : ""));
        diffs.add(diff("Unidade / Grandeza", a.units(), b.units(), !sameUnits ? "Escalas incompatíveis" : ""));
        diffs.add(diff("Origem declarada", a.scientificOrigin().displayLabel(), b.scientificOrigin().displayLabel(),
                a.scientificOrigin() != b.scientificOrigin() ? "Origens diferentes" : ""));
        diffs.add(diff("Modalidade de entrada", optStr(a.ingestionModality()), optStr(b.ingestionModality()), ""));
        diffs.add(diff("Tipo de eixo X", a.frequencyAxisKind().contractValue(), b.frequencyAxisKind().contractValue(),
                !sameAxisKind ? "Eixos incompatíveis" : ""));

        boolean sampleRateDiff = Double.compare(a.sampleRateHz(), b.sampleRateHz()) != 0;
        boolean fftDiff = a.fftSize() != b.fftSize();
        boolean binSpacingDiff = !Objects.equals(a.binSpacingHz(), b.binSpacingHz());
        boolean windowDiff = !Objects.equals(a.windowName(), b.windowName());
        boolean validWinDiff = !Objects.equals(a.validWindows(), b.validWindows());
        boolean estimatorDiff = !Objects.equals(a.estimatorVersion(), b.estimatorVersion());

        if (sampleRateDiff || fftDiff || binSpacingDiff || windowDiff || validWinDiff || estimatorDiff) {
            hasProcessingDiff = true;
        }

        diffs.add(diff("Taxa de amostragem (Hz)", String.valueOf(a.sampleRateHz()), String.valueOf(b.sampleRateHz()),
                sampleRateDiff ? "Taxas distintas" : ""));
        diffs.add(diff("Tamanho FFT (bins)", String.valueOf(a.fftSize()), String.valueOf(b.fftSize()),
                fftDiff ? "FFT distinto" : ""));
        diffs.add(diff("Resolução (bin_spacing_hz)", optDouble(a.binSpacingHz()), optDouble(b.binSpacingHz()),
                binSpacingDiff ? "Resoluções distintas ou indisponíveis" : ""));
        diffs.add(diff("Janela espectral", optStr(a.windowName()), optStr(b.windowName()),
                windowDiff ? "Janelas distintas ou indisponíveis" : ""));
        diffs.add(diff("Integração (valid_windows)", optInt(a.validWindows()), optInt(b.validWindows()),
                validWinDiff ? "Integração distinta ou indisponível" : ""));
        diffs.add(diff("Estimador / Normalização", optStr(a.estimatorVersion()), optStr(b.estimatorVersion()),
                estimatorDiff ? "Estimadores distintos ou indisponíveis" : ""));
        diffs.add(diff("Frequência central (Hz)", optDouble(a.centerFrequencyHz()), optDouble(b.centerFrequencyHz()), ""));
        diffs.add(diff("Referência de frequência", optStr(a.frequencyReference()), optStr(b.frequencyReference()), ""));
        diffs.add(diff("Correção Doppler", optStr(a.dopplerCorrection()), optStr(b.dopplerCorrection()), ""));
        diffs.add(diff("Apontamento (pointing)", "Indisponível", "Indisponível", "Não informado pelos contratos vigentes"));
        diffs.add(diff("Estado operacional",
                a.operationalStatus().map(OperationalStatus::contractValue).orElse("Indisponível"),
                b.operationalStatus().map(OperationalStatus::contractValue).orElse("Indisponível"), ""));
        diffs.add(diff("Resultado científico", a.scientificOutcome().contractValue(), b.scientificOutcome().contractValue(), ""));
        diffs.add(diff("Candidatos", String.valueOf(a.candidateCount()), String.valueOf(b.candidateCount()), ""));

        // Ressalvas explícitas para metadados ausentes (nunca inventar valores)
        if (a.centerFrequencyHz().isEmpty() || b.centerFrequencyHz().isEmpty()) {
            caveats.add("Frequência central ausente em ao menos uma análise: comparação de frequência restrita a offsets relativos.");
        }
        if (a.windowName().isEmpty() || b.windowName().isEmpty() || a.validWindows().isEmpty() || b.validWindows().isEmpty()) {
            caveats.add("Metadados de janela/integração/estimador indisponíveis em contrato legado spectrum/v1.");
        }
        caveats.add("Metadados de apontamento (azimute/elevação/RA-Dec) e calibração absoluta (dBm/Kelvin/Jansky) estão indisponíveis nos contratos vigentes.");
        caveats.add("Comparação visual lado a lado não constitui veredito de equivalência científica nem confirmação de hidrogênio neutro (HI 21 cm).");

        ComparisonModels.ComparabilityLevel level;
        if (!sameUnits || !sameAxisKind) {
            level = ComparisonModels.ComparabilityLevel.INCOMPATIBLE_SCALES;
        } else if (hasProcessingDiff || !sameContract || a.scientificOrigin() != b.scientificOrigin()) {
            level = ComparisonModels.ComparabilityLevel.COMPATIBLE_SCALES_WITH_DIFFERENCES;
        } else {
            level = ComparisonModels.ComparabilityLevel.COMPATIBLE_SCALES;
        }

        // Sincronização do eixo Y só é permitida quando as unidades/escalas são idênticas.
        boolean canSyncY = sameUnits && sameContract;

        return new ComparisonModels.ComparisonReport(a, b, level, canSyncY, warnings, caveats, diffs);
    }

    private static boolean isDegradedOrFailed(Optional<OperationalStatus> status) {
        return status.isPresent() && (status.get() == OperationalStatus.DEGRADED || status.get() == OperationalStatus.FAILED);
    }

    private static ComparisonModels.ParameterDifference diff(String param, String valA, String valB, String note) {
        return new ComparisonModels.ParameterDifference(param, valA, valB, !Objects.equals(valA, valB), note);
    }

    private static String optStr(Optional<String> opt) {
        return (opt == null || opt.isEmpty() || opt.get().isBlank()) ? "Indisponível" : opt.get();
    }

    private static String optDouble(Optional<Double> opt) {
        return (opt == null || opt.isEmpty()) ? "Indisponível" : String.valueOf(opt.get());
    }

    private static String optInt(Optional<Integer> opt) {
        return (opt == null || opt.isEmpty()) ? "Indisponível" : String.valueOf(opt.get());
    }
}

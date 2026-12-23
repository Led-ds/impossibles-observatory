package com.hydra21.observatory.domain;

import java.util.List;
import java.util.Optional;

/**
 * Regras de validação puras do contrato {@code spectrum/v1}.
 *
 * <p>Garante integridade estrutural, finitude numérica e coerência dimensional sem alterar,
 * normalizar ou recalcular qualquer valor científico produzido pelo SpaceGhost-Spectrum.</p>
 */
public final class SpectrumValidator {

    public static final String SUPPORTED_SCHEMA_VERSION = "spectrum/v1";

    private SpectrumValidator() {
    }

    /**
     * Valida todas as invariantes do contrato {@code spectrum/v1}:
     * <ul>
     *   <li>{@code schema_version} exatamente igual a {@code "spectrum/v1"};</li>
     *   <li>{@code session_id} preenchido e {@code source_kind} válido ({@code synthetic} ou {@code file_iq});</li>
     *   <li>{@code sample_rate_hz} em Hz finito e positivo; {@code fft_size} inteiro positivo (bins);</li>
     *   <li>{@code offset_hz} (Hz relativos) e {@code power_db_relative} (dB relativos à mediana) com
     *       comprimento exatamente igual a {@code fft_size}, valores finitos e {@code offset_hz} estritamente crescente;</li>
     *   <li>{@code candidate_offset_hz} em Hz relativos finito quando presente;</li>
     *   <li>{@code center_frequency_hz} em Hz de RF estritamente positivo e finito quando conhecido
     *       (banda base sem sintonia RF deve usar {@code null}).</li>
     * </ul>
     *
     * @throws SpectrumValidationException quando qualquer regra do contrato for violada
     */
    public static void validate(
            String schemaVersion,
            String sessionId,
            SourceKind sourceKind,
            Double sampleRateHz,
            Integer fftSize,
            List<Double> offsetHz,
            List<Double> powerDbRelative,
            Optional<Double> candidateOffsetHz,
            Optional<Double> centerFrequencyHz
    ) {
        if (schemaVersion == null || schemaVersion.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'schema_version'.");
        }
        if (!SUPPORTED_SCHEMA_VERSION.equals(schemaVersion)) {
            throw new SpectrumValidationException(
                    "Versão de schema incompatível: '" + schemaVersion + "'. Esperado '" + SUPPORTED_SCHEMA_VERSION + "'."
            );
        }

        if (sessionId == null || sessionId.isBlank()) {
            throw new SpectrumValidationException("Campo obrigatório ausente ou vazio: 'session_id'.");
        }

        if (sourceKind == null) {
            throw new SpectrumValidationException("Campo obrigatório ausente: 'source_kind'.");
        }

        if (sampleRateHz == null || !Double.isFinite(sampleRateHz) || sampleRateHz <= 0.0) {
            throw new SpectrumValidationException("Campo 'sample_rate_hz' deve ser um número finito positivo.");
        }

        if (fftSize == null || fftSize <= 0) {
            throw new SpectrumValidationException("Campo 'fft_size' deve ser um inteiro positivo.");
        }

        if (offsetHz == null || offsetHz.isEmpty()) {
            throw new SpectrumValidationException("Lista 'offset_hz' deve existir e conter ao menos um ponto.");
        }

        if (powerDbRelative == null || powerDbRelative.isEmpty()) {
            throw new SpectrumValidationException("Lista 'power_db_relative' deve existir e conter ao menos um ponto.");
        }

        if (offsetHz.size() != powerDbRelative.size()) {
            throw new SpectrumValidationException(
                    "Dimensões incompatíveis entre 'offset_hz' (" + offsetHz.size()
                            + ") e 'power_db_relative' (" + powerDbRelative.size() + ")."
            );
        }

        // Alinhado ao produtor SpaceGhost-Spectrum: cada bin da FFT corresponde a um ponto do eixo espectral.
        if (offsetHz.size() != fftSize) {
            throw new SpectrumValidationException(
                    "Quantidade de pontos (" + offsetHz.size()
                            + ") incompatível com 'fft_size' (" + fftSize + ")."
            );
        }

        double previousOffset = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < offsetHz.size(); i++) {
            Double offset = offsetHz.get(i);
            if (offset == null || !Double.isFinite(offset)) {
                throw new SpectrumValidationException(
                        "Valor inválido em 'offset_hz' na posição " + i + ": deve ser um número finito."
                );
            }
            if (i > 0 && offset <= previousOffset) {
                throw new SpectrumValidationException(
                        "Lista 'offset_hz' deve ser estritamente crescente (falha na posição " + i + ")."
                );
            }
            previousOffset = offset;

            Double power = powerDbRelative.get(i);
            if (power == null || !Double.isFinite(power)) {
                throw new SpectrumValidationException(
                        "Valor inválido em 'power_db_relative' na posição " + i + ": deve ser um número finito."
                );
            }
        }

        if (candidateOffsetHz == null) {
            throw new SpectrumValidationException("Referência interna nula para 'candidate_offset_hz'.");
        }
        if (candidateOffsetHz.isPresent() && !Double.isFinite(candidateOffsetHz.get())) {
            throw new SpectrumValidationException("Campo 'candidate_offset_hz' deve ser um número finito ou null.");
        }

        if (centerFrequencyHz == null) {
            throw new SpectrumValidationException("Referência interna nula para 'center_frequency_hz'.");
        }
        // Restrição mantida intencionalmente: frequência central de RF física conhecida é > 0 Hz;
        // experimentos em banda base relativa devem informar null.
        if (centerFrequencyHz.isPresent()) {
            double center = centerFrequencyHz.get();
            if (!Double.isFinite(center) || center <= 0.0) {
                throw new SpectrumValidationException(
                        "Campo 'center_frequency_hz' deve ser um número finito positivo ou null."
                );
            }
        }
    }
}

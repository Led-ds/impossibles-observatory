package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.domain.AnalysisPackage;
import com.hydra21.observatory.domain.AnalysisPackageValidator;
import com.hydra21.observatory.domain.SpectrumValidationException;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parser estrito para {@code spectrum.csv} ({@code spectrum_csv/1}) a partir de bytes já validados por SHA-256.
 *
 * <p>Valida cabeçalho versionado ({@code # schema=spectrum_csv/1 ...}), escala linear, unidade
 * {@code normalized_iq_power_per_hz}, colunas esperadas, finitude numérica e limite de linhas.</p>
 */
public final class SpectrumCsvParser {

    private static final String EXPECTED_COLUMNS = "frequency_hz,offset_hz,spectral_value,is_valid";

    private SpectrumCsvParser() {
    }

    /**
     * Faz o parsing do conteúdo UTF-8 de {@code spectrum.csv} preservando exatamente os valores lidos.
     *
     * @param csvBytes bytes originais já verificados contra o hash do manifesto
     * @param expectedFftSize tamanho esperado da FFT no manifesto
     * @param maxPoints limite máximo de pontos aceito para proteção de memória
     * @return lista ordenada de pontos espectrais com suas máscaras {@code is_valid}
     */
    public static List<AnalysisPackage.SpectrumPoint> parse(byte[] csvBytes, int expectedFftSize, int maxPoints) {
        if (expectedFftSize > maxPoints) {
            throw new SpectrumValidationException(
                    "Tamanho de série (" + expectedFftSize + " pontos) excede o limite configurado (" + maxPoints + ")."
            );
        }

        List<AnalysisPackage.SpectrumPoint> points = new ArrayList<>(Math.min(expectedFftSize, 4096));
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new ByteArrayInputStream(csvBytes), StandardCharsets.UTF_8)
        )) {
            String metadataLine = reader.readLine();
            if (metadataLine == null || !metadataLine.startsWith("#")) {
                throw new SpectrumValidationException(
                        "Cabeçalho versionado ausente na primeira linha de spectrum.csv."
                );
            }
            validateHeaderMetadata(metadataLine, expectedFftSize);

            String columnsLine = reader.readLine();
            if (columnsLine == null || !EXPECTED_COLUMNS.equals(columnsLine.trim())) {
                throw new SpectrumValidationException(
                        "Cabeçalho de colunas inválido em spectrum.csv. Esperado: '" + EXPECTED_COLUMNS + "'."
                );
            }

            String line;
            int lineNumber = 2;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (points.size() >= maxPoints) {
                    throw new SpectrumValidationException(
                            "spectrum.csv excede o limite máximo de " + maxPoints + " pontos."
                    );
                }

                String[] parts = trimmed.split(",", -1);
                if (parts.length != 4) {
                    throw new SpectrumValidationException(
                            "Linha " + lineNumber + " de spectrum.csv possui " + parts.length
                                    + " colunas (esperado 4)."
                    );
                }

                double frequencyHz = parseFiniteDouble(parts[0], "frequency_hz", lineNumber);
                double offsetHz = parseFiniteDouble(parts[1], "offset_hz", lineNumber);
                double spectralValue = parseFiniteDouble(parts[2], "spectral_value", lineNumber);
                boolean valid = parseStrictBoolean(parts[3], lineNumber);

                points.add(new AnalysisPackage.SpectrumPoint(frequencyHz, offsetHz, spectralValue, valid));
            }
        } catch (IOException e) {
            throw new SpectrumValidationException("Erro ao interpretar spectrum.csv: " + e.getMessage());
        }

        return points;
    }

    private static void validateHeaderMetadata(String metadataLine, int expectedFftSize) {
        Map<String, String> meta = new HashMap<>();
        String content = metadataLine.substring(1).trim();
        for (String token : content.split("\\s+")) {
            int eq = token.indexOf('=');
            if (eq > 0 && eq < token.length() - 1) {
                meta.put(token.substring(0, eq), token.substring(eq + 1));
            }
        }

        if (!AnalysisPackageValidator.SUPPORTED_SPECTRUM_CSV_SCHEMA.equals(meta.get("schema"))) {
            throw new SpectrumValidationException(
                    "Versão de schema incompatível em spectrum.csv: '" + meta.get("schema") + "'."
            );
        }
        if (!AnalysisPackageValidator.SUPPORTED_PSD_UNITS.equals(meta.get("units"))) {
            throw new SpectrumValidationException(
                    "Unidade incompatível em spectrum.csv: '" + meta.get("units")
                            + "'. Esperado '" + AnalysisPackageValidator.SUPPORTED_PSD_UNITS + "'."
            );
        }
        if (!"linear".equals(meta.get("scale"))) {
            throw new SpectrumValidationException(
                    "Escala incompatível em spectrum.csv: '" + meta.get("scale") + "'. Esperado 'linear'."
            );
        }
        if (!AnalysisPackageValidator.SUPPORTED_ESTIMATOR_VERSION.equals(meta.get("estimator"))) {
            throw new SpectrumValidationException(
                    "Estimador incompatível em spectrum.csv: '" + meta.get("estimator") + "'."
            );
        }
        String fftSizeRaw = meta.get("fft_size");
        if (fftSizeRaw == null || !String.valueOf(expectedFftSize).equals(fftSizeRaw)) {
            throw new SpectrumValidationException(
                    "Cabeçalho 'fft_size' em spectrum.csv (" + fftSizeRaw
                            + ") diverge do manifesto (" + expectedFftSize + ")."
            );
        }
    }

    private static double parseFiniteDouble(String raw, String column, int lineNumber) {
        try {
            double value = Double.parseDouble(raw.trim());
            if (!Double.isFinite(value)) {
                throw new SpectrumValidationException(
                        "Valor não finito em '" + column + "' na linha " + lineNumber + " de spectrum.csv."
                );
            }
            return value;
        } catch (NumberFormatException e) {
            throw new SpectrumValidationException(
                    "Valor numérico inválido em '" + column + "' na linha " + lineNumber + " de spectrum.csv."
            );
        }
    }

    private static boolean parseStrictBoolean(String raw, int lineNumber) {
        String normalized = raw.trim();
        if ("true".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized)) {
            return false;
        }
        throw new SpectrumValidationException(
                "Valor booleano inválido em 'is_valid' na linha " + lineNumber + " de spectrum.csv: '" + raw + "'."
        );
    }
}

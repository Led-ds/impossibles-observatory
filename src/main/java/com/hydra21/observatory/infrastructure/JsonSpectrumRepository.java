package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hydra21.observatory.application.CatalogService;
import com.hydra21.observatory.application.SpectrumRepository;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.domain.SpectrumValidationException;
import com.hydra21.observatory.domain.SpectrumValidator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Adaptador de leitura local de espectros JSON ({@code spectrum/v1}) utilizando Jackson.
 *
 * <p>Traduz falhas de sintaxe e I/O em {@link SpectrumException} com mensagens legíveis
 * e delega a validação científica/estrutural ao domínio, sem alterar os valores lidos.</p>
 */
public class JsonSpectrumRepository implements SpectrumRepository, CatalogService.RawSpectrumLoader {

    private static final long MAX_SPECTRUM_JSON_BYTES = 16L * 1024L * 1024L;
    private final ObjectMapper objectMapper;

    public JsonSpectrumRepository() {
        this.objectMapper = createObjectMapper();
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        // Ignora propriedades extras futuras sem comprometer os campos obrigatórios validados no domínio.
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        // Rejeita truncamento implícito de números decimais para inteiros (ex.: fft_size = 256.5).
        mapper.configure(DeserializationFeature.ACCEPT_FLOAT_AS_INT, false);
        return mapper;
    }

    @Override
    public Spectrum loadFromFile(Path filePath) {
        return loadWithRawBytes(filePath).spectrum();
    }

    /**
     * Lê os bytes originais do arquivo {@code spectrum/v1}, calcula seu SHA-256 e valida o JSON
     * a partir do mesmo buffer em memória para garantir que importações preservem exatamente os bytes validados.
     */
    @Override
    public CatalogService.ValidatedSpectrumBytes loadWithRawBytes(Path filePath) {
        if (filePath == null || !Files.exists(filePath) || !Files.isRegularFile(filePath)) {
            throw new SpectrumException("Arquivo spectrum/v1 inválido ou não encontrado: " + filePath);
        }
        if (Files.isSymbolicLink(filePath)) {
            throw new SpectrumException("Links simbólicos não são aceitos para importação: " + filePath.getFileName());
        }
        byte[] rawBytes;
        try {
            long size = Files.size(filePath);
            if (size > MAX_SPECTRUM_JSON_BYTES) {
                throw new SpectrumValidationException(
                        "Arquivo '" + filePath.getFileName() + "' excede o limite de " + MAX_SPECTRUM_JSON_BYTES + " bytes."
                );
            }
            rawBytes = Files.readAllBytes(filePath);
        } catch (IOException e) {
            throw new SpectrumException(
                    "Erro de leitura ao abrir o arquivo '" + filePath.getFileName() + "': " + e.getMessage(),
                    e
            );
        }

        SpectrumDto dto;
        try {
            dto = objectMapper.readValue(rawBytes, SpectrumDto.class);
        } catch (JsonProcessingException e) {
            throw new SpectrumException(
                    "Não foi possível interpretar o JSON do espectro (" + filePath.getFileName() + "): "
                            + e.getOriginalMessage(),
                    e
            );
        } catch (IOException e) {
            throw new SpectrumException(
                    "Erro de leitura ao abrir o arquivo '" + filePath.getFileName() + "': " + e.getMessage(),
                    e
            );
        }

        if (dto == null) {
            throw new SpectrumValidationException("O arquivo JSON está vazio.");
        }

        SourceKind sourceKind = SourceKind.fromContractValue(dto.sourceKind());
        Optional<Double> candidateOffset = Optional.ofNullable(dto.candidateOffsetHz());
        Optional<Double> centerFrequency = Optional.ofNullable(dto.centerFrequencyHz());

        // Valida antes da construção do record para impedir NullPointerException em listas com elementos nulos.
        SpectrumValidator.validate(
                dto.schemaVersion(),
                dto.sessionId(),
                sourceKind,
                dto.sampleRateHz(),
                dto.fftSize(),
                dto.offsetHz(),
                dto.powerDbRelative(),
                candidateOffset,
                centerFrequency
        );

        Spectrum spectrum = new Spectrum(
                dto.schemaVersion(),
                dto.sessionId().trim(),
                sourceKind,
                dto.sampleRateHz(),
                dto.fftSize(),
                dto.offsetHz(),
                dto.powerDbRelative(),
                candidateOffset,
                centerFrequency
        );
        return new CatalogService.ValidatedSpectrumBytes(spectrum, rawBytes, sha256Hex(rawBytes));
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 indisponível na JVM.", e);
        }
    }
}

package com.hydra21.observatory.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hydra21.observatory.application.SpectrumRepository;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.domain.SpectrumValidationException;
import com.hydra21.observatory.domain.SpectrumValidator;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Adaptador de leitura local de espectros JSON ({@code spectrum/v1}) utilizando Jackson.
 *
 * <p>Traduz falhas de sintaxe e I/O em {@link SpectrumException} com mensagens legíveis
 * e delega a validação científica/estrutural ao domínio, sem alterar os valores lidos.</p>
 */
public class JsonSpectrumRepository implements SpectrumRepository {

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
        SpectrumDto dto;
        try {
            dto = objectMapper.readValue(filePath.toFile(), SpectrumDto.class);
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

        return new Spectrum(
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
    }
}

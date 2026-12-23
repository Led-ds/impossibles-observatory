package com.hydra21.observatory.application;

import com.hydra21.observatory.domain.Spectrum;
import com.hydra21.observatory.domain.SpectrumException;
import com.hydra21.observatory.infrastructure.JsonSpectrumRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LoadSpectrumUseCaseTest {

    private final LoadSpectrumUseCase useCase = new LoadSpectrumUseCase(new JsonSpectrumRepository());

    @Test
    void shouldExecuteWithValidFixture() {
        Spectrum spectrum = useCase.execute(Path.of("fixtures/synthetic-spectrum-with-candidate.json"));
        assertEquals("SYN-IO001-DEMO-001", spectrum.sessionId());
    }

    @Test
    void shouldRejectNullPath() {
        assertThrows(SpectrumException.class, () -> useCase.execute(null));
    }

    @Test
    void shouldRejectMissingFile(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("nao-existe.json");
        SpectrumException ex = assertThrows(SpectrumException.class, () -> useCase.execute(missing));
        assertTrue(ex.getMessage().contains("Arquivo não encontrado"));
    }

    @Test
    void shouldRejectDirectoryPath(@TempDir Path tempDir) {
        SpectrumException ex = assertThrows(SpectrumException.class, () -> useCase.execute(tempDir));
        assertTrue(ex.getMessage().contains("não é um arquivo válido"));
    }
}

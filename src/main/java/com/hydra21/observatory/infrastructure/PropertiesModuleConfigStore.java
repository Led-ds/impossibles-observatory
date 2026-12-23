package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.ModuleConfigStore;
import com.hydra21.observatory.domain.OrchestrationModels;
import com.hydra21.observatory.domain.SpectrumException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Properties;

/**
 * Persistência local em arquivo {@code modules.properties} da configuração dos módulos externos,
 * sem depender de caminhos absolutos fixos da máquina do desenvolvedor.
 */
public class PropertiesModuleConfigStore implements ModuleConfigStore {

    private final Path configFile;
    private final Path defaultWorkDir;

    public PropertiesModuleConfigStore(Path storageRoot) {
        Objects.requireNonNull(storageRoot, "storageRoot não pode ser nulo");
        Path normalized = storageRoot.toAbsolutePath().normalize();
        this.configFile = normalized.resolve("modules.properties");
        this.defaultWorkDir = normalized.resolve("jobs");
    }

    @Override
    public OrchestrationModels.ModulesConfig load() {
        if (!Files.exists(configFile)) {
            return OrchestrationModels.ModulesConfig.empty(defaultWorkDir);
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(configFile)) {
            props.load(in);
        } catch (IOException e) {
            throw new SpectrumException("Erro ao ler configuração de módulos: " + e.getMessage(), e);
        }
        int timeout = 120;
        try {
            timeout = Math.max(5, Integer.parseInt(props.getProperty("default_timeout_seconds", "120")));
        } catch (NumberFormatException ignored) {
            // Mantém padrão 120s.
        }
        return new OrchestrationModels.ModulesConfig(
                props.getProperty("herculoids_executable", "").trim(),
                props.getProperty("spaceghost_python_executable", "").trim(),
                props.getProperty("workspace_output_dir", defaultWorkDir.toString()).trim(),
                timeout
        );
    }

    @Override
    public void save(OrchestrationModels.ModulesConfig config) {
        Objects.requireNonNull(config, "config não pode ser nulo");
        Properties props = new Properties();
        props.setProperty("herculoids_executable", config.herculoidsExecutable() == null ? "" : config.herculoidsExecutable().trim());
        props.setProperty("spaceghost_python_executable", config.spaceGhostPythonExecutable() == null ? "" : config.spaceGhostPythonExecutable().trim());
        props.setProperty("workspace_output_dir",
                (config.workspaceOutputDir() == null || config.workspaceOutputDir().isBlank())
                        ? defaultWorkDir.toString() : config.workspaceOutputDir().trim());
        props.setProperty("default_timeout_seconds", String.valueOf(Math.max(5, config.defaultTimeoutSeconds())));

        try {
            if (configFile.getParent() != null) {
                Files.createDirectories(configFile.getParent());
            }
            try (OutputStream out = Files.newOutputStream(configFile)) {
                props.store(out, "Impossibles-Observatory — Configuração local dos módulos Hydra21");
            }
        } catch (IOException e) {
            throw new SpectrumException("Erro ao salvar configuração de módulos: " + e.getMessage(), e);
        }
    }
}

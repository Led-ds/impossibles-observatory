package com.hydra21.observatory.infrastructure;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Configuração do diretório local de armazenamento do catálogo SQLite e dos artefatos científicos.
 *
 * <p>Ordem de resolução padrão: propriedade JVM {@code -Dobservatory.home}, variável de ambiente
 * {@code OBSERVATORY_HOME} e, por fim, {@code ~/.local/share/impossibles-observatory}.</p>
 */
public record ObservatoryStorageConfig(Path rootDirectory) {

    public ObservatoryStorageConfig {
        Objects.requireNonNull(rootDirectory, "rootDirectory não pode ser nulo");
        rootDirectory = rootDirectory.toAbsolutePath().normalize();
    }

    public static ObservatoryStorageConfig resolveDefault() {
        String prop = System.getProperty("observatory.home");
        if (prop != null && !prop.isBlank()) {
            return new ObservatoryStorageConfig(Path.of(prop));
        }
        String env = System.getenv("OBSERVATORY_HOME");
        if (env != null && !env.isBlank()) {
            return new ObservatoryStorageConfig(Path.of(env));
        }
        String userHome = System.getProperty("user.home", ".");
        return new ObservatoryStorageConfig(Path.of(userHome, ".local", "share", "impossibles-observatory"));
    }

    public Path databasePath() {
        return rootDirectory.resolve("catalog.db");
    }

    public Path artifactsRoot() {
        return rootDirectory.resolve("artifacts");
    }
}

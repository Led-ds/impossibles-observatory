package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.domain.SpectrumException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/**
 * Fábrica de conexões SQLite JDBC com integridade referencial obrigatória ({@code PRAGMA foreign_keys = ON}),
 * modo WAL e {@code busy_timeout} configurados em toda conexão aberta.
 */
public class SqliteConnectionFactory {

    private final Path databasePath;
    private final String jdbcUrl;

    public SqliteConnectionFactory(Path databasePath) {
        this.databasePath = Objects.requireNonNull(databasePath, "databasePath não pode ser nulo")
                .toAbsolutePath()
                .normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.databasePath;
    }

    /**
     * Abre uma nova conexão SQLite verificando que {@code PRAGMA foreign_keys} está efetivamente ativo.
     */
    public Connection openConnection() throws SQLException {
        ensureParentDirectory();
        Connection conn = DriverManager.getConnection(jdbcUrl);
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON");
            stmt.execute("PRAGMA busy_timeout = 5000");
            stmt.execute("PRAGMA journal_mode = WAL");
            try (ResultSet rs = stmt.executeQuery("PRAGMA foreign_keys")) {
                if (!rs.next() || rs.getInt(1) != 1) {
                    throw new SQLException("Falha ao ativar integridade referencial (PRAGMA foreign_keys = ON) no SQLite.");
                }
            }
        } catch (SQLException e) {
            try {
                conn.close();
            } catch (SQLException ignored) {
                // Preserva a exceção original.
            }
            throw e;
        }
        return conn;
    }

    public Path databasePath() {
        return databasePath;
    }

    private void ensureParentDirectory() {
        Path parent = databasePath.getParent();
        if (parent != null && !Files.exists(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new SpectrumException("Não foi possível criar diretório do banco SQLite: " + parent, e);
            }
        }
    }
}

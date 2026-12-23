package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.domain.SpectrumException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Executor simples, determinístico e auditável de migrações SQL versionadas para SQLite.
 *
 * <p>Mantém a tabela {@code schema_migrations} com número de versão, descrição, checksum SHA-256
 * e instante UTC de aplicação. Reexecuções são idempotentes e rejeitam alteração retroativa de
 * scripts já aplicados.</p>
 */
public class SqliteSchemaMigrator {

    public record MigrationSpec(int version, String description, String resourcePath) {
    }

    private static final List<MigrationSpec> MIGRATIONS = List.of(
            new MigrationSpec(1, "initial_catalog_schema", "/db/migration/V001__initial_catalog_schema.sql"),
            new MigrationSpec(2, "add_ingestion_modality_and_provenance", "/db/migration/V002__add_ingestion_modality_and_provenance.sql"),
            new MigrationSpec(3, "create_process_job", "/db/migration/V003__create_process_job.sql")
    );

    private final SqliteConnectionFactory connectionFactory;

    public SqliteSchemaMigrator(SqliteConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory não pode ser nulo");
    }

    /**
     * Aplica todas as migrações pendentes em ordem crescente dentro de transações explícitas.
     *
     * @return quantidade de novas migrações aplicadas nesta execução
     */
    public int migrate() {
        int appliedCount = 0;
        try (Connection conn = connectionFactory.openConnection()) {
            ensureMigrationsTable(conn);

            for (MigrationSpec spec : MIGRATIONS) {
                String sql = loadResourceSql(spec.resourcePath());
                String checksum = sha256Hex(sql.getBytes(StandardCharsets.UTF_8));

                String existingChecksum = findAppliedChecksum(conn, spec.version());
                if (existingChecksum != null) {
                    if (!existingChecksum.equals(checksum)) {
                        throw new SpectrumException(
                                "Checksum divergente na migração SQL V" + spec.version()
                                        + " (" + spec.description() + "): script já aplicado foi alterado."
                        );
                    }
                    continue;
                }

                applyMigrationTransactionally(conn, spec, sql, checksum);
                appliedCount++;
            }
        } catch (SQLException e) {
            throw new SpectrumException("Falha ao executar migrações do catálogo SQLite: " + e.getMessage(), e);
        }
        return appliedCount;
    }

    private static void ensureMigrationsTable(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS schema_migrations (
                        version INTEGER PRIMARY KEY NOT NULL,
                        description TEXT NOT NULL,
                        checksum_sha256 TEXT NOT NULL,
                        applied_at_utc TEXT NOT NULL
                    )
                    """);
        }
    }

    private static String findAppliedChecksum(Connection conn, int version) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT checksum_sha256 FROM schema_migrations WHERE version = ?"
        )) {
            ps.setInt(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static void applyMigrationTransactionally(
            Connection conn,
            MigrationSpec spec,
            String sql,
            String checksum
    ) throws SQLException {
        boolean previousAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            try (Statement stmt = conn.createStatement()) {
                for (String statementSql : splitSqlStatements(sql)) {
                    stmt.execute(statementSql);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO schema_migrations (version, description, checksum_sha256, applied_at_utc) VALUES (?, ?, ?, ?)"
            )) {
                ps.setInt(1, spec.version());
                ps.setString(2, spec.description());
                ps.setString(3, checksum);
                ps.setString(4, Instant.now().toString());
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
                // Preserva a causa raiz.
            }
            throw e;
        } finally {
            conn.setAutoCommit(previousAutoCommit);
        }
    }

    private static List<String> splitSqlStatements(String sql) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--")) {
                cleaned.append(line).append('\n');
            }
        }
        return java.util.Arrays.stream(cleaned.toString().split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String loadResourceSql(String resourcePath) {
        try (InputStream in = SqliteSchemaMigrator.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new SpectrumException("Script de migração SQL não encontrado no classpath: " + resourcePath);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SpectrumException("Erro ao ler migração SQL '" + resourcePath + "': " + e.getMessage(), e);
        }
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

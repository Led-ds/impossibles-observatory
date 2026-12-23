package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.CatalogRepository;
import com.hydra21.observatory.domain.CatalogConflictException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.OperationalStatus;
import com.hydra21.observatory.domain.ScientificOutcome;
import com.hydra21.observatory.domain.SourceKind;
import com.hydra21.observatory.domain.SpectrumException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Implementação JDBC pura do catálogo persistente em SQLite.
 *
 * <p>Utiliza exclusivamente {@link PreparedStatement}, {@code try-with-resources}, transações
 * explícitas e constraints relacionais para impedir duplicidades mesmo em importações concorrentes.</p>
 */
public class SqliteCatalogRepository implements CatalogRepository {

    private final SqliteConnectionFactory connectionFactory;

    public SqliteCatalogRepository(SqliteConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory não pode ser nulo");
    }

    @Override
    public Optional<CatalogModels.CatalogAnalysisEntry> findAnalysisById(String analysisId) {
        String sql = """
                SELECT analysis_id, session_id, contract_version, identity_origin, producer_analysis_id,
                       scientific_origin, operational_status, scientific_outcome, is_scientifically_valid,
                       sample_rate_hz, fft_size, center_frequency_hz, frequency_axis_kind, units,
                       candidate_count, created_at_utc, completed_at_utc, imported_at_utc,
                       content_sha256, config_sha256, software_name, software_version, package_relpath
                FROM analysis_run
                WHERE analysis_id = ? AND import_state = 'COMMITTED'
                """;
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, analysisId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapAnalysisEntry(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar análise no catálogo SQLite: " + e.getMessage(), e);
        }
    }

    @Override
    public List<CatalogModels.CatalogArtifactRef> findArtifactsByAnalysisId(String analysisId) {
        String sql = """
                SELECT analysis_id, session_id, role, relative_path, sha256, byte_count, media_type
                FROM artifact_reference
                WHERE analysis_id = ?
                ORDER BY artifact_id ASC
                """;
        List<CatalogModels.CatalogArtifactRef> list = new ArrayList<>();
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, analysisId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new CatalogModels.CatalogArtifactRef(
                            rs.getString("analysis_id"),
                            rs.getString("session_id"),
                            rs.getString("role"),
                            rs.getString("relative_path"),
                            rs.getString("sha256"),
                            rs.getLong("byte_count"),
                            rs.getString("media_type")
                    ));
                }
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar artefatos no catálogo SQLite: " + e.getMessage(), e);
        }
        return list;
    }

    @Override
    public List<CatalogModels.CatalogAnalysisEntry> listAllAnalyses() {
        String sql = """
                SELECT analysis_id, session_id, contract_version, identity_origin, producer_analysis_id,
                       scientific_origin, operational_status, scientific_outcome, is_scientifically_valid,
                       sample_rate_hz, fft_size, center_frequency_hz, frequency_axis_kind, units,
                       candidate_count, created_at_utc, completed_at_utc, imported_at_utc,
                       content_sha256, config_sha256, software_name, software_version, package_relpath
                FROM analysis_run
                WHERE import_state = 'COMMITTED'
                ORDER BY imported_at_utc DESC, analysis_id ASC
                """;
        List<CatalogModels.CatalogAnalysisEntry> list = new ArrayList<>();
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapAnalysisEntry(rs));
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao listar análises do catálogo SQLite: " + e.getMessage(), e);
        }
        return list;
    }

    @Override
    public List<CatalogModels.CatalogSession> listAllSessions() {
        String sql = """
                SELECT session_id, scientific_origin, source_session_ref, acquisition_start_utc,
                       center_frequency_hz, sample_rate_hz, capture_manifest_sha256, raw_data_sha256,
                       first_imported_at_utc, last_updated_at_utc
                FROM observation_session
                ORDER BY last_updated_at_utc DESC, session_id ASC
                """;
        List<CatalogModels.CatalogSession> list = new ArrayList<>();
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new CatalogModels.CatalogSession(
                        rs.getString("session_id"),
                        SourceKind.fromContractValue(rs.getString("scientific_origin")),
                        Optional.ofNullable(rs.getString("source_session_ref")),
                        Optional.ofNullable(rs.getString("acquisition_start_utc")),
                        getNullableDouble(rs, "center_frequency_hz"),
                        rs.getDouble("sample_rate_hz"),
                        Optional.ofNullable(rs.getString("capture_manifest_sha256")),
                        Optional.ofNullable(rs.getString("raw_data_sha256")),
                        rs.getString("first_imported_at_utc"),
                        rs.getString("last_updated_at_utc")
                ));
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao listar sessões do catálogo SQLite: " + e.getMessage(), e);
        }
        return list;
    }

    @Override
    public void persistImportedAnalysis(
            CatalogModels.CatalogSession session,
            CatalogModels.CatalogAnalysisEntry entry,
            List<CatalogModels.CatalogArtifactRef> artifacts,
            Runnable publishFilesStep
    ) {
        try (Connection conn = connectionFactory.openConnection()) {
            conn.setAutoCommit(false);
            try {
                upsertSession(conn, session);
                insertAnalysisRun(conn, entry, "STAGING");
                insertArtifacts(conn, artifacts);

                // Publica os arquivos no destino definitivo somente após garantir as constraints SQL.
                publishFilesStep.run();

                markAnalysisCommitted(conn, entry.analysisId());
                conn.commit();
            } catch (SQLException e) {
                safeRollback(conn);
                if (isUniqueOrPrimaryKeyConstraint(e)) {
                    throw new CatalogConflictException(
                            "Conflito de unicidade ao gravar análise '" + entry.analysisId() + "' no catálogo."
                    );
                }
                throw new SpectrumException("Falha na transação SQLite ao catalogar '" + entry.analysisId() + "': " + e.getMessage(), e);
            } catch (RuntimeException e) {
                safeRollback(conn);
                throw e;
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro de conexão SQLite ao persistir análise: " + e.getMessage(), e);
        }
    }

    @Override
    public int removeOrphanStagingRecords() {
        String sql = "DELETE FROM analysis_run WHERE import_state = 'STAGING'";
        try (Connection conn = connectionFactory.openConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int deleted = ps.executeUpdate();
                conn.commit();
                return deleted;
            } catch (SQLException e) {
                safeRollback(conn);
                throw e;
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao reconciliar registros STAGING no SQLite: " + e.getMessage(), e);
        }
    }

    private static void upsertSession(Connection conn, CatalogModels.CatalogSession session) throws SQLException {
        String sql = """
                INSERT INTO observation_session (
                    session_id, scientific_origin, source_session_ref, acquisition_start_utc,
                    center_frequency_hz, sample_rate_hz, capture_manifest_sha256, raw_data_sha256,
                    first_imported_at_utc, last_updated_at_utc
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(session_id) DO UPDATE SET
                    source_session_ref = COALESCE(observation_session.source_session_ref, excluded.source_session_ref),
                    center_frequency_hz = COALESCE(observation_session.center_frequency_hz, excluded.center_frequency_hz),
                    capture_manifest_sha256 = COALESCE(observation_session.capture_manifest_sha256, excluded.capture_manifest_sha256),
                    raw_data_sha256 = COALESCE(observation_session.raw_data_sha256, excluded.raw_data_sha256),
                    last_updated_at_utc = excluded.last_updated_at_utc
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, session.sessionId());
            ps.setString(2, session.scientificOrigin().contractValue());
            setNullableString(ps, 3, session.sourceSessionRef());
            setNullableString(ps, 4, session.acquisitionStartUtc());
            setNullableDouble(ps, 5, session.centerFrequencyHz());
            ps.setDouble(6, session.sampleRateHz());
            setNullableString(ps, 7, session.captureManifestSha256());
            setNullableString(ps, 8, session.rawDataSha256());
            ps.setString(9, session.firstImportedAtUtc());
            ps.setString(10, session.lastUpdatedAtUtc());
            ps.executeUpdate();
        }
    }

    private static void insertAnalysisRun(Connection conn, CatalogModels.CatalogAnalysisEntry entry, String importState)
            throws SQLException {
        String sql = """
                INSERT INTO analysis_run (
                    analysis_id, session_id, contract_version, identity_origin, producer_analysis_id,
                    scientific_origin, operational_status, scientific_outcome, is_scientifically_valid,
                    sample_rate_hz, fft_size, center_frequency_hz, frequency_axis_kind, units,
                    candidate_count, created_at_utc, completed_at_utc, imported_at_utc,
                    content_sha256, config_sha256, software_name, software_version,
                    package_relpath, import_state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entry.analysisId());
            ps.setString(2, entry.sessionId());
            ps.setString(3, entry.contractVersion());
            ps.setString(4, entry.identityOrigin().name());
            setNullableString(ps, 5, entry.producerAnalysisId());
            ps.setString(6, entry.scientificOrigin().contractValue());
            setNullableString(ps, 7, entry.operationalStatus().map(OperationalStatus::contractValue));
            ps.setString(8, entry.scientificOutcome().contractValue());
            if (entry.scientificallyValid().isPresent()) {
                ps.setInt(9, entry.scientificallyValid().get() ? 1 : 0);
            } else {
                ps.setNull(9, Types.INTEGER);
            }
            ps.setDouble(10, entry.sampleRateHz());
            ps.setInt(11, entry.fftSize());
            setNullableDouble(ps, 12, entry.centerFrequencyHz());
            ps.setString(13, entry.frequencyAxisKind().contractValue());
            ps.setString(14, entry.units());
            ps.setInt(15, entry.candidateCount());
            setNullableString(ps, 16, entry.createdAtUtc());
            setNullableString(ps, 17, entry.completedAtUtc());
            ps.setString(18, entry.importedAtUtc());
            ps.setString(19, entry.contentSha256());
            setNullableString(ps, 20, entry.configSha256());
            setNullableString(ps, 21, entry.softwareName());
            setNullableString(ps, 22, entry.softwareVersion());
            ps.setString(23, entry.packageRelpath());
            ps.setString(24, importState);
            ps.executeUpdate();
        }
    }

    private static void insertArtifacts(Connection conn, List<CatalogModels.CatalogArtifactRef> artifacts) throws SQLException {
        String sql = """
                INSERT INTO artifact_reference (
                    analysis_id, session_id, role, relative_path, sha256, byte_count, media_type
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (CatalogModels.CatalogArtifactRef ref : artifacts) {
                ps.setString(1, ref.analysisId());
                ps.setString(2, ref.sessionId());
                ps.setString(3, ref.role());
                ps.setString(4, ref.relativePath());
                ps.setString(5, ref.sha256());
                ps.setLong(6, ref.byteCount());
                ps.setString(7, ref.mediaType());
                ps.executeUpdate();
            }
        }
    }

    private static void markAnalysisCommitted(Connection conn, String analysisId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE analysis_run SET import_state = 'COMMITTED' WHERE analysis_id = ?"
        )) {
            ps.setString(1, analysisId);
            ps.executeUpdate();
        }
    }

    private static CatalogModels.CatalogAnalysisEntry mapAnalysisEntry(ResultSet rs) throws SQLException {
        String opRaw = rs.getString("operational_status");
        int validRaw = rs.getInt("is_scientifically_valid");
        Optional<Boolean> validOpt = rs.wasNull() ? Optional.empty() : Optional.of(validRaw == 1);

        return new CatalogModels.CatalogAnalysisEntry(
                rs.getString("analysis_id"),
                rs.getString("session_id"),
                rs.getString("contract_version"),
                CatalogModels.IdentityOrigin.valueOf(rs.getString("identity_origin")),
                Optional.ofNullable(rs.getString("producer_analysis_id")),
                SourceKind.fromContractValue(rs.getString("scientific_origin")),
                opRaw == null ? Optional.empty() : Optional.of(OperationalStatus.fromContractValue(opRaw)),
                ScientificOutcome.fromContractValue(rs.getString("scientific_outcome")),
                validOpt,
                rs.getDouble("sample_rate_hz"),
                rs.getInt("fft_size"),
                getNullableDouble(rs, "center_frequency_hz"),
                FrequencyAxisKind.fromContractValue(rs.getString("frequency_axis_kind")),
                rs.getString("units"),
                rs.getInt("candidate_count"),
                Optional.ofNullable(rs.getString("created_at_utc")),
                Optional.ofNullable(rs.getString("completed_at_utc")),
                rs.getString("imported_at_utc"),
                rs.getString("content_sha256"),
                Optional.ofNullable(rs.getString("config_sha256")),
                Optional.ofNullable(rs.getString("software_name")),
                Optional.ofNullable(rs.getString("software_version")),
                rs.getString("package_relpath")
        );
    }

    private static void setNullableString(PreparedStatement ps, int index, Optional<String> value) throws SQLException {
        if (value != null && value.isPresent()) {
            ps.setString(index, value.get());
        } else {
            ps.setNull(index, Types.VARCHAR);
        }
    }

    private static void setNullableDouble(PreparedStatement ps, int index, Optional<Double> value) throws SQLException {
        if (value != null && value.isPresent()) {
            ps.setDouble(index, value.get());
        } else {
            ps.setNull(index, Types.DOUBLE);
        }
    }

    private static Optional<Double> getNullableDouble(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? Optional.empty() : Optional.of(value);
    }

    private static boolean isUniqueOrPrimaryKeyConstraint(SQLException e) {
        String msg = e.getMessage();
        return msg != null && (msg.contains("SQLITE_CONSTRAINT_PRIMARYKEY")
                || msg.contains("SQLITE_CONSTRAINT_UNIQUE")
                || msg.contains("UNIQUE constraint failed"));
    }

    private static void safeRollback(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // Preserva a exceção principal.
        }
    }
}

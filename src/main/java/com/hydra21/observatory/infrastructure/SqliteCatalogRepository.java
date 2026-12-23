package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.CatalogRepository;
import com.hydra21.observatory.domain.CatalogConflictException;
import com.hydra21.observatory.domain.CatalogModels;
import com.hydra21.observatory.domain.FrequencyAxisKind;
import com.hydra21.observatory.domain.HistoryModels;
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

    private static final String ANALYSIS_SELECT_COLUMNS = """
            analysis_id, session_id, contract_version, identity_origin, producer_analysis_id,
            scientific_origin, ingestion_modality, source_session_ref, operational_status,
            scientific_outcome, is_scientifically_valid, sample_rate_hz, fft_size,
            center_frequency_hz, frequency_axis_kind, units, candidate_count,
            created_at_utc, completed_at_utc, imported_at_utc, content_sha256, config_sha256,
            software_name, software_version, window_name, estimator_version, detector_version,
            bin_spacing_hz, valid_windows, frequency_reference, doppler_correction, package_relpath
            """;

    @Override
    public Optional<CatalogModels.CatalogAnalysisEntry> findAnalysisById(String analysisId) {
        String sql = "SELECT " + ANALYSIS_SELECT_COLUMNS
                + " FROM analysis_run WHERE analysis_id = ? AND import_state = 'COMMITTED'";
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
        String sql = "SELECT " + ANALYSIS_SELECT_COLUMNS
                + " FROM analysis_run WHERE import_state = 'COMMITTED' ORDER BY imported_at_utc DESC, analysis_id ASC";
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
    public Optional<CatalogModels.CatalogSession> findSessionById(String sessionId) {
        String sql = """
                SELECT session_id, scientific_origin, source_session_ref, acquisition_start_utc,
                       center_frequency_hz, sample_rate_hz, capture_manifest_sha256, raw_data_sha256,
                       first_imported_at_utc, last_updated_at_utc
                FROM observation_session
                WHERE session_id = ?
                """;
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapSession(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar sessão no catálogo SQLite: " + e.getMessage(), e);
        }
    }

    @Override
    public HistoryModels.HistoryPage queryAnalyses(
            HistoryModels.HistoryFilter filter,
            HistoryModels.SortField sortField,
            HistoryModels.SortDirection sortDirection,
            int pageIndex,
            int pageSize
    ) {
        StringBuilder where = new StringBuilder(" WHERE import_state = 'COMMITTED'");
        List<Object> params = new ArrayList<>();

        if (filter.sessionIdQuery().isPresent() && !filter.sessionIdQuery().get().isBlank()) {
            where.append(" AND LOWER(session_id) LIKE ?");
            params.add("%" + filter.sessionIdQuery().get().trim().toLowerCase() + "%");
        }
        if (filter.analysisIdQuery().isPresent() && !filter.analysisIdQuery().get().isBlank()) {
            where.append(" AND LOWER(analysis_id) LIKE ?");
            params.add("%" + filter.analysisIdQuery().get().trim().toLowerCase() + "%");
        }
        if (filter.scientificOrigin().isPresent()) {
            where.append(" AND scientific_origin = ?");
            params.add(filter.scientificOrigin().get().contractValue());
        }
        if (filter.ingestionModality().isPresent() && !filter.ingestionModality().get().isBlank()) {
            where.append(" AND ingestion_modality = ?");
            params.add(filter.ingestionModality().get().trim());
        }
        if (filter.contractVersion().isPresent() && !filter.contractVersion().get().isBlank()) {
            where.append(" AND contract_version = ?");
            params.add(filter.contractVersion().get().trim());
        }
        if (filter.operationalStatus().isPresent()) {
            where.append(" AND operational_status = ?");
            params.add(filter.operationalStatus().get().contractValue());
        }
        if (filter.scientificOutcome().isPresent()) {
            where.append(" AND scientific_outcome = ?");
            params.add(filter.scientificOutcome().get().contractValue());
        }
        if (filter.importedFromUtc().isPresent() && !filter.importedFromUtc().get().isBlank()) {
            where.append(" AND imported_at_utc >= ?");
            params.add(filter.importedFromUtc().get().trim());
        }
        if (filter.importedToUtc().isPresent() && !filter.importedToUtc().get().isBlank()) {
            String to = filter.importedToUtc().get().trim();
            // Quando informado apenas YYYY-MM-DD, inclui todo o dia UTC.
            String upperBound = to.length() == 10 ? to + "T23:59:59.999999999Z" : to;
            where.append(" AND imported_at_utc <= ?");
            params.add(upperBound);
        }

        String orderColumn = switch (sortField) {
            case IMPORTED_AT -> "imported_at_utc";
            case SESSION_ID -> "session_id";
            case ANALYSIS_ID -> "analysis_id";
            case CONTRACT_VERSION -> "contract_version";
            case SCIENTIFIC_OUTCOME -> "scientific_outcome";
        };
        String dir = sortDirection == HistoryModels.SortDirection.ASC ? "ASC" : "DESC";

        String countSql = "SELECT COUNT(*) FROM analysis_run" + where;
        String selectSql = "SELECT " + ANALYSIS_SELECT_COLUMNS + " FROM analysis_run" + where
                + " ORDER BY " + orderColumn + " " + dir + ", analysis_id ASC LIMIT ? OFFSET ?";

        try (Connection conn = connectionFactory.openConnection()) {
            long total;
            try (PreparedStatement countPs = conn.prepareStatement(countSql)) {
                bindParams(countPs, params);
                try (ResultSet rs = countPs.executeQuery()) {
                    total = rs.next() ? rs.getLong(1) : 0L;
                }
            }

            List<CatalogModels.CatalogAnalysisEntry> items = new ArrayList<>();
            try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
                bindParams(selectPs, params);
                selectPs.setInt(params.size() + 1, pageSize);
                selectPs.setInt(params.size() + 2, pageIndex * pageSize);
                try (ResultSet rs = selectPs.executeQuery()) {
                    while (rs.next()) {
                        items.add(mapAnalysisEntry(rs));
                    }
                }
            }

            return new HistoryModels.HistoryPage(items, pageIndex, pageSize, total);
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar histórico paginado no SQLite: " + e.getMessage(), e);
        }
    }

    private static void bindParams(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            ps.setObject(i + 1, params.get(i));
        }
    }

    private static CatalogModels.CatalogSession mapSession(ResultSet rs) throws SQLException {
        return new CatalogModels.CatalogSession(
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
        );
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
                    scientific_origin, ingestion_modality, source_session_ref, operational_status,
                    scientific_outcome, is_scientifically_valid, sample_rate_hz, fft_size,
                    center_frequency_hz, frequency_axis_kind, units, candidate_count,
                    created_at_utc, completed_at_utc, imported_at_utc, content_sha256, config_sha256,
                    software_name, software_version, window_name, estimator_version, detector_version,
                    bin_spacing_hz, valid_windows, frequency_reference, doppler_correction,
                    package_relpath, import_state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entry.analysisId());
            ps.setString(2, entry.sessionId());
            ps.setString(3, entry.contractVersion());
            ps.setString(4, entry.identityOrigin().name());
            setNullableString(ps, 5, entry.producerAnalysisId());
            ps.setString(6, entry.scientificOrigin().contractValue());
            setNullableString(ps, 7, entry.ingestionModality());
            setNullableString(ps, 8, entry.sourceSessionRef());
            setNullableString(ps, 9, entry.operationalStatus().map(OperationalStatus::contractValue));
            ps.setString(10, entry.scientificOutcome().contractValue());
            if (entry.scientificallyValid().isPresent()) {
                ps.setInt(11, entry.scientificallyValid().get() ? 1 : 0);
            } else {
                ps.setNull(11, Types.INTEGER);
            }
            ps.setDouble(12, entry.sampleRateHz());
            ps.setInt(13, entry.fftSize());
            setNullableDouble(ps, 14, entry.centerFrequencyHz());
            ps.setString(15, entry.frequencyAxisKind().contractValue());
            ps.setString(16, entry.units());
            ps.setInt(17, entry.candidateCount());
            setNullableString(ps, 18, entry.createdAtUtc());
            setNullableString(ps, 19, entry.completedAtUtc());
            ps.setString(20, entry.importedAtUtc());
            ps.setString(21, entry.contentSha256());
            setNullableString(ps, 22, entry.configSha256());
            setNullableString(ps, 23, entry.softwareName());
            setNullableString(ps, 24, entry.softwareVersion());
            setNullableString(ps, 25, entry.windowName());
            setNullableString(ps, 26, entry.estimatorVersion());
            setNullableString(ps, 27, entry.detectorVersion());
            setNullableDouble(ps, 28, entry.binSpacingHz());
            setNullableInt(ps, 29, entry.validWindows());
            setNullableString(ps, 30, entry.frequencyReference());
            setNullableString(ps, 31, entry.dopplerCorrection());
            ps.setString(32, entry.packageRelpath());
            ps.setString(33, importState);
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
                Optional.ofNullable(rs.getString("ingestion_modality")),
                Optional.ofNullable(rs.getString("source_session_ref")),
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
                Optional.ofNullable(rs.getString("window_name")),
                Optional.ofNullable(rs.getString("estimator_version")),
                Optional.ofNullable(rs.getString("detector_version")),
                getNullableDouble(rs, "bin_spacing_hz"),
                getNullableInt(rs, "valid_windows"),
                Optional.ofNullable(rs.getString("frequency_reference")),
                Optional.ofNullable(rs.getString("doppler_correction")),
                rs.getString("package_relpath")
        );
    }

    private static void setNullableInt(PreparedStatement ps, int index, Optional<Integer> value) throws SQLException {
        if (value != null && value.isPresent()) {
            ps.setInt(index, value.get());
        } else {
            ps.setNull(index, Types.INTEGER);
        }
    }

    private static Optional<Integer> getNullableInt(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? Optional.empty() : Optional.of(value);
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

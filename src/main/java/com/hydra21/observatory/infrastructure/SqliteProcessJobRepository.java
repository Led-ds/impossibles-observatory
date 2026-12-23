package com.hydra21.observatory.infrastructure;

import com.hydra21.observatory.application.ProcessJobRepository;
import com.hydra21.observatory.domain.OrchestrationModels;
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
 * Implementação JDBC SQLite para persistência de jobs orquestrados ({@code process_job}).
 */
public class SqliteProcessJobRepository implements ProcessJobRepository {

    private static final String SELECT_COLS = """
            job_id, job_type, job_status, command_line, parameters_json, module_version,
            process_pid, process_start_instant, session_id, analysis_id, work_dir,
            log_file_path, created_at_utc, started_at_utc, ended_at_utc, exit_code, failure_reason
            """;

    private final SqliteConnectionFactory connectionFactory;

    public SqliteProcessJobRepository(SqliteConnectionFactory connectionFactory) {
        this.connectionFactory = Objects.requireNonNull(connectionFactory, "connectionFactory não pode ser nulo");
    }

    @Override
    public void insert(OrchestrationModels.ProcessJobRecord job) {
        String sql = """
                INSERT INTO process_job (
                    job_id, job_type, job_status, command_line, parameters_json, module_version,
                    process_pid, process_start_instant, session_id, analysis_id, work_dir,
                    log_file_path, created_at_utc, started_at_utc, ended_at_utc, exit_code, failure_reason
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, job.jobId());
            ps.setString(2, job.jobType().name());
            ps.setString(3, job.jobStatus().name());
            ps.setString(4, job.commandLine());
            setNullableString(ps, 5, job.parametersJson());
            setNullableString(ps, 6, job.moduleVersion());
            setNullableLong(ps, 7, job.processPid());
            setNullableString(ps, 8, job.processStartInstant());
            setNullableString(ps, 9, job.sessionId());
            setNullableString(ps, 10, job.analysisId());
            ps.setString(11, job.workDir());
            ps.setString(12, job.logFilePath());
            ps.setString(13, job.createdAtUtc());
            setNullableString(ps, 14, job.startedAtUtc());
            setNullableString(ps, 15, job.endedAtUtc());
            setNullableInt(ps, 16, job.exitCode());
            setNullableString(ps, 17, job.failureReason());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao inserir job no SQLite: " + e.getMessage(), e);
        }
    }

    @Override
    public void markRunning(String jobId, Long pid, String processStartInstant, String startedAtUtc) {
        String sql = """
                UPDATE process_job
                SET job_status = 'RUNNING', process_pid = ?, process_start_instant = ?, started_at_utc = ?
                WHERE job_id = ?
                """;
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (pid != null) {
                ps.setLong(1, pid);
            } else {
                ps.setNull(1, Types.INTEGER);
            }
            if (processStartInstant != null) {
                ps.setString(2, processStartInstant);
            } else {
                ps.setNull(2, Types.VARCHAR);
            }
            ps.setString(3, startedAtUtc);
            ps.setString(4, jobId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao atualizar job para RUNNING: " + e.getMessage(), e);
        }
    }

    @Override
    public void markTerminal(
            String jobId,
            OrchestrationModels.JobStatus status,
            Integer exitCode,
            String sessionId,
            String analysisId,
            String endedAtUtc,
            String failureReason
    ) {
        String sql = """
                UPDATE process_job
                SET job_status = ?, exit_code = ?, session_id = COALESCE(?, session_id),
                    analysis_id = COALESCE(?, analysis_id), ended_at_utc = ?, failure_reason = ?
                WHERE job_id = ?
                """;
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            if (exitCode != null) {
                ps.setInt(2, exitCode);
            } else {
                ps.setNull(2, Types.INTEGER);
            }
            ps.setString(3, sessionId);
            ps.setString(4, analysisId);
            ps.setString(5, endedAtUtc);
            ps.setString(6, failureReason);
            ps.setString(7, jobId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao finalizar job no SQLite: " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<OrchestrationModels.ProcessJobRecord> findById(String jobId) {
        String sql = "SELECT " + SELECT_COLS + " FROM process_job WHERE job_id = ?";
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, jobId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar job no SQLite: " + e.getMessage(), e);
        }
    }

    @Override
    public List<OrchestrationModels.ProcessJobRecord> listRecent(int limit) {
        String sql = "SELECT " + SELECT_COLS + " FROM process_job ORDER BY created_at_utc DESC, job_id ASC LIMIT ?";
        List<OrchestrationModels.ProcessJobRecord> list = new ArrayList<>();
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao listar jobs recentes no SQLite: " + e.getMessage(), e);
        }
        return list;
    }

    @Override
    public List<OrchestrationModels.ProcessJobRecord> findNonTerminalJobs() {
        String sql = "SELECT " + SELECT_COLS + " FROM process_job WHERE job_status IN ('PENDING', 'RUNNING')";
        List<OrchestrationModels.ProcessJobRecord> list = new ArrayList<>();
        try (Connection conn = connectionFactory.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(map(rs));
            }
        } catch (SQLException e) {
            throw new SpectrumException("Erro ao consultar jobs não terminais no SQLite: " + e.getMessage(), e);
        }
        return list;
    }

    private static OrchestrationModels.ProcessJobRecord map(ResultSet rs) throws SQLException {
        long pidRaw = rs.getLong("process_pid");
        Optional<Long> pidOpt = rs.wasNull() ? Optional.empty() : Optional.of(pidRaw);
        int exitRaw = rs.getInt("exit_code");
        Optional<Integer> exitOpt = rs.wasNull() ? Optional.empty() : Optional.of(exitRaw);

        return new OrchestrationModels.ProcessJobRecord(
                rs.getString("job_id"),
                OrchestrationModels.JobType.valueOf(rs.getString("job_type")),
                OrchestrationModels.JobStatus.valueOf(rs.getString("job_status")),
                rs.getString("command_line"),
                Optional.ofNullable(rs.getString("parameters_json")),
                Optional.ofNullable(rs.getString("module_version")),
                pidOpt,
                Optional.ofNullable(rs.getString("process_start_instant")),
                Optional.ofNullable(rs.getString("session_id")),
                Optional.ofNullable(rs.getString("analysis_id")),
                rs.getString("work_dir"),
                rs.getString("log_file_path"),
                rs.getString("created_at_utc"),
                Optional.ofNullable(rs.getString("started_at_utc")),
                Optional.ofNullable(rs.getString("ended_at_utc")),
                exitOpt,
                Optional.ofNullable(rs.getString("failure_reason"))
        );
    }

    private static void setNullableString(PreparedStatement ps, int idx, Optional<String> val) throws SQLException {
        if (val != null && val.isPresent()) {
            ps.setString(idx, val.get());
        } else {
            ps.setNull(idx, Types.VARCHAR);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int idx, Optional<Long> val) throws SQLException {
        if (val != null && val.isPresent()) {
            ps.setLong(idx, val.get());
        } else {
            ps.setNull(idx, Types.INTEGER);
        }
    }

    private static void setNullableInt(PreparedStatement ps, int idx, Optional<Integer> val) throws SQLException {
        if (val != null && val.isPresent()) {
            ps.setInt(idx, val.get());
        } else {
            ps.setNull(idx, Types.INTEGER);
        }
    }
}

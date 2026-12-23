-- Migração V003: Tabela process_job para rastreabilidade, estados operacionais e recuperação
-- de execuções orquestradas locais (Herculoids-Capture e SpaceGhost-Spectrum) — IO-005.
-- Nota: V001 e V002 permanecem inalteradas.

CREATE TABLE IF NOT EXISTS process_job (
    job_id TEXT PRIMARY KEY NOT NULL,
    job_type TEXT NOT NULL CHECK (job_type IN ('CAPTURE_REPLAY', 'SCIENTIFIC_ANALYSIS', 'PIPELINE_REPLAY_AND_ANALYSIS')),
    job_status TEXT NOT NULL CHECK (job_status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'TIMED_OUT', 'INTERRUPTED')),
    command_line TEXT NOT NULL,
    parameters_json TEXT,
    module_version TEXT,
    process_pid INTEGER,
    process_start_instant TEXT,
    session_id TEXT,
    analysis_id TEXT,
    work_dir TEXT NOT NULL,
    log_file_path TEXT NOT NULL,
    created_at_utc TEXT NOT NULL,
    started_at_utc TEXT,
    ended_at_utc TEXT,
    exit_code INTEGER,
    failure_reason TEXT
);

CREATE INDEX IF NOT EXISTS idx_process_job_created_at ON process_job(created_at_utc DESC);
CREATE INDEX IF NOT EXISTS idx_process_job_status ON process_job(job_status);

-- Migração V001: Esquema inicial do catálogo persistente SQLite do Impossibles-Observatory (IO-002.B).
-- Regras:
--   - SQLite armazena exclusivamente catálogo, metadados e referências aos artefatos em disco.
--   - Nenhum vetor espectral ou dado I/Q bruto é armazenado em tabelas SQL.
--   - Integridade referencial (PRAGMA foreign_keys = ON) obrigatória em todas as conexões.

CREATE TABLE IF NOT EXISTS observation_session (
    session_id TEXT PRIMARY KEY NOT NULL,
    scientific_origin TEXT NOT NULL CHECK (scientific_origin IN ('synthetic', 'file_iq')),
    source_session_ref TEXT,
    acquisition_start_utc TEXT,
    center_frequency_hz REAL,
    sample_rate_hz REAL NOT NULL CHECK (sample_rate_hz > 0),
    capture_manifest_sha256 TEXT,
    raw_data_sha256 TEXT,
    first_imported_at_utc TEXT NOT NULL,
    last_updated_at_utc TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS analysis_run (
    analysis_id TEXT PRIMARY KEY NOT NULL,
    session_id TEXT NOT NULL,
    contract_version TEXT NOT NULL CHECK (contract_version IN ('spectrum/v1', 'analysis/1')),
    identity_origin TEXT NOT NULL CHECK (identity_origin IN ('PRODUCER', 'LOCAL_CONTENT_HASH')),
    producer_analysis_id TEXT,
    scientific_origin TEXT NOT NULL CHECK (scientific_origin IN ('synthetic', 'file_iq')),
    operational_status TEXT CHECK (operational_status IS NULL OR operational_status IN ('OK', 'DEGRADED', 'FAILED')),
    scientific_outcome TEXT NOT NULL CHECK (scientific_outcome IN ('CANDIDATE', 'NO_CANDIDATE', 'INCONCLUSIVE')),
    is_scientifically_valid INTEGER CHECK (is_scientifically_valid IS NULL OR is_scientifically_valid IN (0, 1)),
    sample_rate_hz REAL NOT NULL CHECK (sample_rate_hz > 0),
    fft_size INTEGER NOT NULL CHECK (fft_size >= 1),
    center_frequency_hz REAL,
    frequency_axis_kind TEXT NOT NULL CHECK (frequency_axis_kind IN ('relative_baseband_hz', 'absolute_observed_hz')),
    units TEXT NOT NULL,
    candidate_count INTEGER NOT NULL CHECK (candidate_count >= 0),
    created_at_utc TEXT,
    completed_at_utc TEXT,
    imported_at_utc TEXT NOT NULL,
    content_sha256 TEXT NOT NULL,
    config_sha256 TEXT,
    software_name TEXT,
    software_version TEXT,
    package_relpath TEXT NOT NULL UNIQUE,
    import_state TEXT NOT NULL DEFAULT 'COMMITTED' CHECK (import_state IN ('STAGING', 'COMMITTED')),
    FOREIGN KEY (session_id) REFERENCES observation_session(session_id) ON DELETE RESTRICT
);

CREATE TABLE IF NOT EXISTS artifact_reference (
    artifact_id INTEGER PRIMARY KEY AUTOINCREMENT,
    analysis_id TEXT NOT NULL,
    session_id TEXT NOT NULL,
    role TEXT NOT NULL,
    relative_path TEXT NOT NULL,
    sha256 TEXT NOT NULL,
    byte_count INTEGER NOT NULL CHECK (byte_count > 0),
    media_type TEXT NOT NULL,
    UNIQUE (analysis_id, relative_path),
    FOREIGN KEY (analysis_id) REFERENCES analysis_run(analysis_id) ON DELETE CASCADE,
    FOREIGN KEY (session_id) REFERENCES observation_session(session_id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_analysis_run_session_id ON analysis_run(session_id);
CREATE INDEX IF NOT EXISTS idx_analysis_run_imported_at ON analysis_run(imported_at_utc DESC);
CREATE INDEX IF NOT EXISTS idx_artifact_ref_analysis_id ON artifact_reference(analysis_id);

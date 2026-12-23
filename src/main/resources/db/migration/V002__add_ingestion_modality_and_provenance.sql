-- Migração V002: Adiciona modalidade de entrada (ingestion_modality) distinta da origem declarada
-- e metadados adicionais de proveniência/processamento para histórico (IO-003) e comparação (IO-004).
-- Nota: V001 permanece inalterada para preservar checksums de bancos já migrados.

ALTER TABLE analysis_run ADD COLUMN ingestion_modality TEXT CHECK (ingestion_modality IS NULL OR ingestion_modality IN ('synthetic', 'file_iq'));
ALTER TABLE analysis_run ADD COLUMN source_session_ref TEXT;
ALTER TABLE analysis_run ADD COLUMN window_name TEXT;
ALTER TABLE analysis_run ADD COLUMN estimator_version TEXT;
ALTER TABLE analysis_run ADD COLUMN detector_version TEXT;
ALTER TABLE analysis_run ADD COLUMN bin_spacing_hz REAL;
ALTER TABLE analysis_run ADD COLUMN valid_windows INTEGER;
ALTER TABLE analysis_run ADD COLUMN frequency_reference TEXT;
ALTER TABLE analysis_run ADD COLUMN doppler_correction TEXT;

CREATE INDEX IF NOT EXISTS idx_analysis_run_origin ON analysis_run(scientific_origin);
CREATE INDEX IF NOT EXISTS idx_analysis_run_contract ON analysis_run(contract_version);
CREATE INDEX IF NOT EXISTS idx_analysis_run_outcome ON analysis_run(scientific_outcome);

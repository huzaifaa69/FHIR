-- ============================================================
-- V12: Cached AI Patient Summaries (invalidated by records_hash)
-- ============================================================

CREATE TABLE ai_summary_cache (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    patient_id    UUID NOT NULL UNIQUE REFERENCES patients(id) ON DELETE CASCADE,
    records_hash  VARCHAR(64) NOT NULL,
    summary_json  TEXT NOT NULL,
    audit_log_id  UUID REFERENCES ai_audit_logs(id) ON DELETE SET NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_summary_cache_patient_id ON ai_summary_cache (patient_id);

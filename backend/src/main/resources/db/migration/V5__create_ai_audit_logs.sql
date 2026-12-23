-- ============================================================
-- V5: AI Audit Logs
-- ============================================================
-- Stores metadata about AI summary invocations without logging
-- patient clinical content (PHI) or full prompts.
-- ============================================================

CREATE TABLE ai_audit_logs (
    id                UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_email        VARCHAR(255) NOT NULL,
    patient_id        UUID NOT NULL,
    action            VARCHAR(255) NOT NULL,
    model             VARCHAR(255) NOT NULL,
    success           BOOLEAN NOT NULL,
    error_message     VARCHAR(255),
    source_references VARCHAR(2000),
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_audit_logs_patient_id ON ai_audit_logs (patient_id);
CREATE INDEX idx_ai_audit_logs_user_email ON ai_audit_logs (user_email);
CREATE INDEX idx_ai_audit_logs_created_at ON ai_audit_logs (created_at);

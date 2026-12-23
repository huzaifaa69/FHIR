-- ============================================================
-- V8: AI Summary Pilot Evaluation Feedback
-- ============================================================
-- Records clinician accuracy ratings (accurate / inaccurate)
-- linked to an AI audit log entry without storing patient content.
-- ============================================================

CREATE TABLE ai_summary_feedback (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    audit_log_id  UUID REFERENCES ai_audit_logs(id) ON DELETE SET NULL,
    patient_id    UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    user_email    VARCHAR(255) NOT NULL,
    accurate      BOOLEAN NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_summary_feedback_patient_id ON ai_summary_feedback (patient_id);
CREATE INDEX idx_ai_summary_feedback_audit_log_id ON ai_summary_feedback (audit_log_id);

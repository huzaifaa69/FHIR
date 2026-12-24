-- ============================================================
-- V10: AI Audit Log Prompt Size & Latency Metrics (Metadata Only)
-- ============================================================

ALTER TABLE ai_audit_logs
    ADD COLUMN prompt_eval_count INTEGER,
    ADD COLUMN eval_count INTEGER,
    ADD COLUMN duration_ms BIGINT,
    ADD COLUMN num_ctx INTEGER,
    ADD COLUMN prompt_truncated BOOLEAN;

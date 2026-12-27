-- ============================================================
-- V13: Patient Consent Tracking & Metadata-Only Access Audit
-- ============================================================
-- patient_consents records per-patient consent status for clinic pilot mode.
-- patient_access_audit_logs records who viewed/updated/deleted a patient
-- (metadata only — never stores patient names, clinical data, or PHI).
-- ============================================================

CREATE TABLE patient_consents (
    id               UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    patient_id       UUID NOT NULL UNIQUE REFERENCES patients(id) ON DELETE CASCADE,
    consent_recorded BOOLEAN NOT NULL DEFAULT false,
    consent_date     TIMESTAMP WITH TIME ZONE,
    recorded_by      VARCHAR(255),
    note             TEXT,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_patient_consents_patient_id ON patient_consents (patient_id);

CREATE TABLE patient_access_audit_logs (
    id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_email  VARCHAR(255) NOT NULL,
    patient_id  UUID NOT NULL,
    action      VARCHAR(100) NOT NULL,
    outcome     VARCHAR(50) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_patient_access_audit_patient_id ON patient_access_audit_logs (patient_id);
CREATE INDEX idx_patient_access_audit_user_email ON patient_access_audit_logs (user_email);
CREATE INDEX idx_patient_access_audit_created_at ON patient_access_audit_logs (created_at);

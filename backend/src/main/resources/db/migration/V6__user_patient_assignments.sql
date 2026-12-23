-- ============================================================
-- V6: User-Patient Access Assignments
-- ============================================================
-- Links non-admin users (STAFF, PROVIDER) to the specific
-- patients they are authorized to access.
-- ============================================================

CREATE TABLE user_patient_assignments (
    id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    patient_id  UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_user_patient_assignment UNIQUE (user_id, patient_id)
);

CREATE INDEX idx_user_patient_assignments_user_id ON user_patient_assignments (user_id);
CREATE INDEX idx_user_patient_assignments_patient_id ON user_patient_assignments (patient_id);

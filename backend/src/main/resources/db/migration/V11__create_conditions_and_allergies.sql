-- ============================================================
-- V11: Conditions (Diagnoses) and Allergies (AllergyIntolerance)
-- ============================================================

-- ---------- Conditions ----------
CREATE TABLE conditions (
    id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id             VARCHAR(255) UNIQUE,
    patient_id          UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    code                VARCHAR(100),
    display             TEXT,
    clinical_status     VARCHAR(50),
    verification_status VARCHAR(50),
    onset_date          TIMESTAMP WITH TIME ZONE,
    recorded_date       TIMESTAMP WITH TIME ZONE,
    last_synced_at      TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_conditions_patient_id ON conditions (patient_id);
CREATE INDEX idx_conditions_fhir_id ON conditions (fhir_id);

-- ---------- Allergies ----------
CREATE TABLE allergies (
    id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id             VARCHAR(255) UNIQUE,
    patient_id          UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    substance_code      VARCHAR(100),
    substance_display   TEXT,
    clinical_status     VARCHAR(50),
    criticality         VARCHAR(50),
    reaction_text       TEXT,
    recorded_date       TIMESTAMP WITH TIME ZONE,
    last_synced_at      TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_allergies_patient_id ON allergies (patient_id);
CREATE INDEX idx_allergies_fhir_id ON allergies (fhir_id);

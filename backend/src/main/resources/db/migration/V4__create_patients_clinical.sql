-- ============================================================
-- V4: Patients and Clinical Data (Normalized Cache)
-- ============================================================

-- ---------- Patients ----------
CREATE TABLE patients (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id       VARCHAR(255) UNIQUE, -- The ID from the upstream FHIR EHR
    first_name    VARCHAR(100),
    last_name     VARCHAR(100),
    birth_date    DATE,
    gender        VARCHAR(50),
    active        BOOLEAN DEFAULT true,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_patients_fhir_id ON patients (fhir_id);
CREATE INDEX idx_patients_last_name ON patients (last_name);

-- ---------- Encounters ----------
CREATE TABLE encounters (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id       VARCHAR(255) UNIQUE,
    patient_id    UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    status        VARCHAR(50),
    class_code    VARCHAR(50), -- AMB, IMP, EMER, etc.
    start_time    TIMESTAMP WITH TIME ZONE,
    end_time      TIMESTAMP WITH TIME ZONE,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_encounters_patient_id ON encounters (patient_id);
CREATE INDEX idx_encounters_fhir_id ON encounters (fhir_id);

-- ---------- Observations ----------
CREATE TABLE observations (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id       VARCHAR(255) UNIQUE,
    patient_id    UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    encounter_id  UUID REFERENCES encounters(id) ON DELETE SET NULL,
    status        VARCHAR(50),
    category      VARCHAR(100), -- vital-signs, laboratory, etc.
    code          VARCHAR(100), -- LOINC code
    code_display  VARCHAR(255),
    obs_value     VARCHAR(255), -- Stored as string for flexibility (e.g. "120/80", "15.5", "Positive")
    unit          VARCHAR(50),
    effective_time TIMESTAMP WITH TIME ZONE,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_observations_patient_id ON observations (patient_id);
CREATE INDEX idx_observations_fhir_id ON observations (fhir_id);
CREATE INDEX idx_observations_category ON observations (category);

-- ---------- Appointments ----------
CREATE TABLE appointments (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id       VARCHAR(255) UNIQUE,
    patient_id    UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    status        VARCHAR(50),
    description   VARCHAR(255),
    start_time    TIMESTAMP WITH TIME ZONE,
    end_time      TIMESTAMP WITH TIME ZONE,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_appointments_patient_id ON appointments (patient_id);
CREATE INDEX idx_appointments_start_time ON appointments (start_time);

-- ---------- Medications ----------
CREATE TABLE medications (
    id            UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    fhir_id       VARCHAR(255) UNIQUE,
    patient_id    UUID NOT NULL REFERENCES patients(id) ON DELETE CASCADE,
    status        VARCHAR(50),
    intent        VARCHAR(50),
    medication_code VARCHAR(100), -- RxNorm code
    medication_display VARCHAR(255),
    dosage_instruction TEXT,
    authored_on   TIMESTAMP WITH TIME ZONE,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_medications_patient_id ON medications (patient_id);

-- ============================================================
-- V2: Users, Roles, and Permissions
-- ============================================================

-- ---------- Roles ----------
CREATE TABLE roles (
    id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name        VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(255),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

-- ---------- Permissions ----------
CREATE TABLE permissions (
    id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    name        VARCHAR(100) NOT NULL UNIQUE,
    description VARCHAR(255),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

-- ---------- Users ----------
CREATE TABLE users (
    id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    email               VARCHAR(255) NOT NULL UNIQUE,
    password_hash       VARCHAR(255) NOT NULL,
    first_name          VARCHAR(100) NOT NULL,
    last_name           VARCHAR(100) NOT NULL,
    enabled             BOOLEAN NOT NULL DEFAULT true,
    account_locked      BOOLEAN NOT NULL DEFAULT false,
    failed_login_count  INTEGER NOT NULL DEFAULT 0,
    last_login_at       TIMESTAMP WITH TIME ZONE,
    locked_until        TIMESTAMP WITH TIME ZONE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_users_email ON users (email);

-- ---------- User–Role join ----------
CREATE TABLE user_roles (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, role_id)
);

-- ---------- Role–Permission join ----------
CREATE TABLE role_permissions (
    role_id       UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);

-- ---------- Seed roles ----------
INSERT INTO roles (name, description) VALUES
    ('ADMIN',    'Full system administration'),
    ('PROVIDER', 'Healthcare provider — clinical data access'),
    ('STAFF',    'Limited support staff access');

-- ---------- Seed permissions ----------
INSERT INTO permissions (name, description) VALUES
    ('USER_MANAGE',          'Create and manage application users'),
    ('AUDIT_VIEW',           'View audit logs'),
    ('INTEGRATION_MANAGE',   'Configure FHIR integrations'),
    ('PATIENT_SEARCH',       'Search patients'),
    ('PATIENT_VIEW',         'View patient details'),
    ('OBSERVATION_VIEW',     'View observations'),
    ('APPOINTMENT_VIEW',     'View appointments'),
    ('ENCOUNTER_VIEW',       'View encounters'),
    ('MEDICATION_VIEW',      'View medications'),
    ('DOCUMENT_VIEW',        'View documents'),
    ('AI_SUMMARY',           'Generate AI patient summaries');

-- ---------- Assign permissions to roles ----------
-- ADMIN gets everything
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p WHERE r.name = 'ADMIN';

-- PROVIDER gets clinical + AI access
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name = 'PROVIDER' AND p.name IN (
    'PATIENT_SEARCH', 'PATIENT_VIEW', 'OBSERVATION_VIEW',
    'APPOINTMENT_VIEW', 'ENCOUNTER_VIEW', 'MEDICATION_VIEW',
    'DOCUMENT_VIEW', 'AI_SUMMARY'
);

-- STAFF gets limited access
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r, permissions p
WHERE r.name = 'STAFF' AND p.name IN (
    'PATIENT_SEARCH', 'APPOINTMENT_VIEW'
);

-- ============================================================
-- V1: Baseline schema setup
-- ============================================================
-- Creates shared extensions and the system_settings table.
-- User/role tables, clinical tables, and audit tables are added
-- in subsequent migrations as each module is implemented.
-- ============================================================

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- ---------- System settings ----------
CREATE TABLE system_settings (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    setting_key     VARCHAR(255) NOT NULL UNIQUE,
    setting_value   TEXT,
    description     TEXT,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_system_settings_key ON system_settings (setting_key);

-- Seed application metadata
INSERT INTO system_settings (setting_key, setting_value, description)
VALUES
    ('app.version', '0.1.0', 'Current application version'),
    ('app.disclaimer', 'This application uses synthetic data only. It is not certified for HIPAA, ONC, or production clinical use.', 'Application disclaimer');

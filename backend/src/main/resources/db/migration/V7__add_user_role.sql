-- ============================================================
-- V7: Ensure unprivileged USER role exists
-- ============================================================
-- Self-registered users receive the USER role (no clinical
-- access) until an ADMIN upgrades their role.
-- ============================================================

INSERT INTO roles (name, description)
VALUES ('USER', 'Default unprivileged account — no clinical access')
ON CONFLICT (name) DO NOTHING;

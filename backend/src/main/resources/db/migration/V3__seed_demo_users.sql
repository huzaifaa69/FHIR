-- ============================================================
-- V3: Seed demo users for local development
-- ============================================================
-- Passwords are BCrypt hashes of: Demo123!
-- These users exist ONLY for development and testing.
-- ============================================================

-- BCrypt hash for "Demo123!" (cost 10)
-- Generated via: new BCryptPasswordEncoder(10).encode("Demo123!")
INSERT INTO users (email, password_hash, first_name, last_name) VALUES
    ('admin@demo.com',    '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'System', 'Admin'),
    ('provider@demo.com', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'Jordan', 'Lee'),
    ('staff@demo.com',    '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'Casey',  'Morgan');

-- Assign roles
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r WHERE u.email = 'admin@demo.com' AND r.name = 'ADMIN';

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r WHERE u.email = 'provider@demo.com' AND r.name = 'PROVIDER';

INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u, roles r WHERE u.email = 'staff@demo.com' AND r.name = 'STAFF';

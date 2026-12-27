# Security Documentation

The FHIR Patient Insights Platform implements cookie-based authentication, CSRF protection, idle session expiry, role-based access control, database-backed patient-level isolation, pilot consent gating, metadata-only access auditing, HTTPS/TLS hardening, and AI guardrails for a supervised single-machine clinic pilot.

> **Disclaimer**: This application is a supervised pilot prototype and is not certified for HIPAA, ONC, or unsupervised production clinical use.

## Authentication & Session Security
- **HttpOnly, Secure, SameSite=Strict Cookies (`AuthCookieService`)**:
  - `POST /api/auth/login`, `POST /api/auth/register`, and `POST /api/auth/refresh` issue HS256 JWTs exclusively inside `HttpOnly`, `Secure` (enforced in `prod` and `test`; overridable for plain-HTTP local `dev`), `SameSite=Strict` cookies:
    - `access_token` (`Path=/`, 15-minute expiry)
    - `refresh_token` (`Path=/api/auth`, 24-hour expiry — never sent on clinical endpoints)
  - Raw JWT strings are **never returned in JSON bodies** (`AuthSessionResponse` returns only `expiresIn`, `idleTimeoutMinutes`, and `user`) and are **never stored in browser `localStorage`**.
  - `JwtAuthenticationFilter` reads `access_token` from the HttpOnly cookie (accepting `"type": "access"` tokens only) and falls back to `Authorization: Bearer` only for non-browser programmatic/test clients.
- **SPA CSRF Protection (`SecurityConfig`)**:
  - Enabled globally via Spring Security 6 `CookieCsrfTokenRepository.withHttpOnlyFalse()` (`XSRF-TOKEN` cookie with `SameSite=Strict` and `Secure` matching auth cookies) + `SpaCsrfTokenRequestHandler` (`X-XSRF-TOKEN` request header).
  - All state-changing endpoints (`POST`, `PUT`, `PATCH`, `DELETE`) require a valid CSRF token (`403 Forbidden` when missing or mismatched). `GET /api/auth/csrf` issues the cookie on demand.
- **Refresh Rotation & Logout**:
  - On `401`, the frontend Axios interceptor (`withCredentials: true`) coalesces concurrent requests and calls `POST /api/auth/refresh` with `X-XSRF-TOKEN`, rotating both `access_token` and `refresh_token` HttpOnly cookies seamlessly.
  - `POST /api/auth/logout` clears both HttpOnly cookies (`Max-Age=0`).
- **Idle Auto-Logout**:
  - Configurable via `app.auth.idle-timeout-minutes` (`APP_IDLE_TIMEOUT_MINUTES`, default `15`) and exposed via `/actuator/info` and `AuthSessionResponse`.
  - After inactivity exceeds the timeout, the frontend (`useIdleLogout`) calls `POST /api/auth/logout`, clears session state, and redirects to `/login?reason=idle`.
- **Password Hashing**: `BCryptPasswordEncoder(10)`.
- **Brute-Force Protection**: `LoginAttemptService` locks login attempts for 15 minutes after 5 consecutive failures.

## Transport & HTTP Security Headers (Nginx TLS)
- Production Nginx config ([frontend/nginx.ssl.conf](file:///D:/fhir-patient-insights/frontend/nginx.ssl.conf)) terminates TLS 1.2/1.3 using certificates mounted from the gitignored `certs/` folder (`scripts/make-selfsigned-cert.ps1` for LAN clinic deployments) and permanently redirects port `80` to `https://` (`301`).
- Enforces `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, and a strict offline-compatible `Content-Security-Policy` (`default-src 'self'; script-src 'self'; frame-ancestors 'none'; object-src 'none'`). External font CDNs have been removed from `frontend/index.html`.

## First-Admin Bootstrap & Roles / IDOR Protection
- **Zero Default Accounts in `prod`**: `DemoDataSeeder` runs only in `dev`/`demo` profiles, and Flyway `V3` inserts no users. Production uses the one-time `scripts/bootstrap-admin.ps1` (`AdminBootstrapService`) which creates the first `ADMIN` from environment variables (minimum 12-character password) and **refuses to run** if any `ADMIN` already exists.
- **Least-Privilege Registration**: `POST /api/auth/register` always grants the **`USER`** role (zero clinical or AI access until promoted by an `ADMIN` via `PUT /api/admin/users/{userId}/role`).
- **RBAC**: Clinical and AI endpoints enforce `@PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")`. Admin endpoints (`/api/admin/**`, `POST /api/patients/sync`) enforce `@PreAuthorize("hasRole('ADMIN')")`. `AuthService.updateUserRole` rejects demoting the last remaining `ADMIN` (`400 Bad Request`).
- **Production API Docs Disabled**: Swagger UI and `/v3/api-docs` are disabled in `application-prod.yml`.
- **Database-Backed Patient Access Control (`PatientAuthorizationService`)**:
  - `ADMIN`: All patients.
  - `STAFF` / `PROVIDER`: Strictly patients assigned in `user_patient_assignments`; unassigned requests return generic `403 Forbidden` (`"Access is denied"`) with zero patient data leaked.
  - `USER`: Denied on all clinical and AI routes.

## Pilot Consent, Access Auditing & Complete Patient Deletion
- **Consent Enforcement (`pilot.require-consent`)**: Defaults to `true` in `application-prod.yml` (`false` in `dev`/`test`). When enabled, `GET /api/patients/{id}`, clinical endpoints, and AI summary endpoints return `403 Forbidden` (`code: "CONSENT_REQUIRED"`) until consent is recorded in `patient_consents` (`PUT /api/patients/{id}/consent`).
- **Metadata-Only Access Audit (`patient_access_audit_logs`)**: Logs `user_email`, `patient_id`, `action` (`VIEW_PATIENT`, `VIEW_CLINICAL_DATA`, `AI_SUMMARY`, `UPDATE_CONSENT`, `DELETE_PATIENT`), `outcome`, and `created_at` — never storing patient names, clinical data, or PHI.
- **Complete Patient Erasure (`DELETE /api/admin/patients/{patientId}`)**: `ADMIN`-only endpoint permanently deletes the patient and all encounters, observations, medications, appointments, conditions, allergies, consent records, user assignments, AI summary cache, clinician feedback, and AI audit logs, leaving only a single non-PHI `DELETE_PATIENT` audit entry.

## AI Security & Prompt-Injection Defense
- **Authorization & Consent Before Data Access**: Both `PatientAuthorizationService.checkAccess` and `PatientConsentService.enforceConsentIfRequired` execute before reading clinical records or contacting Ollama.
- **Prompt Fencing**: `PatientContextBuilder` wraps patient data in `<PatientRecords> ... </PatientRecords>` and instructs the model to treat records strictly as data.
- **Authoritative Source Validation**: `AiSummaryStatementParser` validates every citation strictly against backend-supplied source IDs and flags uncited claims as `Unverified`.
- **Non-PHI AI Audit Logging**: `ai_audit_logs` stores token/latency metadata and resource ID references only — never prompts or clinical text.

## Secrets Management
- `docker-compose.prod.yml` requires `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, and `FHIR_PROVIDER` from a gitignored `.env` file with zero default passwords.
- Under `prod`, startup fails if `JWT_SECRET` is missing/blank/<32 chars or if `FHIR_PROVIDER=remote` lacks `FHIR_REMOTE_TOKEN`.
- `certs/`, `backups/`, `.env`, and `.demo-runtime/` are all gitignored.

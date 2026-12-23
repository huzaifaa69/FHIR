# Security Documentation

The FHIR Patient Insights Platform implements authentication, role-based access control, database-backed patient-level isolation, and AI guardrails suitable for a supervised pilot review.

> **Disclaimer**: This prototype is not HIPAA or ONC certified. Review all open items below before connecting real patient data.

## Authentication
- **Stateless JWTs**: `JwtTokenProvider` signs and validates HS256 access tokens (15-minute expiry) and refresh tokens (24-hour expiry). `JwtAuthenticationFilter` accepts only `"type": "access"` tokens on API calls.
- **Frontend Token Refresh**: The Axios response interceptor automatically exchanges the stored `refreshToken` via `POST /api/auth/refresh` on `401` (coalescing concurrent requests) instead of logging users out after 15 minutes.
- **Known Tradeoff**: Tokens are currently stored in browser `localStorage`, which is accessible to JavaScript if an XSS vulnerability occurs. Migrating tokens to `HttpOnly`, `SameSite` cookies with CSRF protection is recommended before full production rollout.
- **Password Hashing**: `BCryptPasswordEncoder(10)`.
- **Brute-Force Protection**: `LoginAttemptService` locks login attempts for 15 minutes after 5 consecutive failures.

## Roles, Self-Registration & Patient-Level Authorization (IDOR Protection)
- **Least-Privilege Registration**: `POST /api/auth/register` always grants the **`USER`** role, which has zero clinical or AI access until an **`ADMIN`** promotes the account via `PUT /api/admin/users/{userId}/role`.
- **RBAC**: Patient, clinical, and AI endpoints enforce `@PreAuthorize("hasAnyRole('STAFF', 'PROVIDER', 'ADMIN')")`. Bulk Master Patient Index sync (`POST /api/patients/sync`) and admin endpoints (`/api/admin/users/**`) enforce `@PreAuthorize("hasRole('ADMIN')")`. `AuthService.updateUserRole` rejects demoting the last remaining `ADMIN` (`400 Bad Request`).
- **Production API Docs Disabled**: In the `prod` profile (`application-prod.yml`), Swagger UI and `/v3/api-docs` are disabled (`springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`).
- **Database-Backed Patient Access Control (`PatientAuthorizationService`)**:
  - **`ADMIN`**: May access all patients.
  - **`STAFF` and `PROVIDER`**: May access **only** patients linked to their `user_id` in `user_patient_assignments` (managed by admins via `POST`/`DELETE /api/admin/users/{userId}/patients/{patientId}`).
  - **`USER`** (or disabled/unknown accounts): Denied on all clinical and AI endpoints.
  - **Enforced Everywhere**: Patient list (`GET /api/patients` returns only assigned patients), patient detail (`/{id}`, `/fhir/{fhirId}`, `/fhir/{fhirId}/sync`), all clinical endpoints (`encounters`, `observations`, `appointments`, `medications`, `sync`), AI summary, and AI feedback.
  - **No Information Leakage**: Unassigned and non-admin lookup denials return HTTP `403 Forbidden` with a generic `"Access is denied"` message containing no patient names, UUIDs, or FHIR IDs.

## AI Security & Prompt-Injection Defense
- **Authorization Before Data Access**: `PatientAiService` verifies `PatientAuthorizationService.checkAccess(username, patientId)` before reading patient records or contacting Ollama.
- **Prompt Fencing**: `PatientContextBuilder` places strict system instructions ahead of patient data enclosed in `<PatientRecords> ... </PatientRecords>` tags and instructs the model to treat everything inside `<PatientRecords>` as data only.
- **Authoritative Source Validation**: `AiSummaryStatementParser` binds statement citations strictly against the backend-constructed `SourceReference` list and discards any unverified or invented IDs. Missing-data responses are normalized to `"Not in the record"`.
- **Non-PHI Audit Logging**: `ai_audit_logs` records metadata and `ResourceType/fhirId` references only — never prompts, clinical text, or summary text. `ai_summary_feedback` records clinician `accurate` booleans without clinical content.

## Secrets Management
- No default/fallback secrets remain in `application.yml`, `application-prod.yml`, `RemoteFhirConfig`, or `docker-compose.yml`.
- Under the `prod` profile, startup fails if `JWT_SECRET` is missing, blank, or shorter than 32 characters.
- When `fhir.provider=remote`, `fhir.remote.token` is strictly required in the `prod` profile (optional in `dev`/`demo` for unauthenticated local HAPI FHIR servers).
- Demo accounts and synthetic demo patients are seeded **only** by `DemoDataSeeder` under `dev` and `demo` profiles — never in `prod`.

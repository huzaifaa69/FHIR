# REST API Documentation

All endpoints except `/api/auth/login`, `/api/auth/register`, `/api/auth/refresh`, `/api/auth/logout`, `/api/auth/csrf`, `/actuator/health`, `/actuator/info`, and OpenAPI/Swagger routes require an authenticated `access_token` HttpOnly cookie (or `Authorization: Bearer <accessToken>` header for programmatic clients).

All state-changing requests (`POST`, `PUT`, `PATCH`, `DELETE`) require CSRF protection: the `XSRF-TOKEN` cookie plus a matching `X-XSRF-TOKEN` request header (obtained via `GET /api/auth/csrf`).

Interactive OpenAPI/Swagger UI is served at `/swagger-ui.html` (spec at `/v3/api-docs`) in development (`dev`); both are disabled in the `prod` profile (`springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`).

---

## Authentication (`/api/auth`)

### `GET /api/auth/csrf` (Public)
Issues the `XSRF-TOKEN` cookie (`SameSite=Strict`, `Secure` in prod) for SPA CSRF protection.
- **Response (`200 OK`)**: `{ "status": "ok" }`

### `POST /api/auth/register` (Public, CSRF required)
Creates a new account with the unprivileged **`USER`** role (no clinical access until upgraded by an `ADMIN`) and sets `HttpOnly`, `Secure`, `SameSite=Strict` cookies (`access_token`, `refresh_token`).
- **Request**: `{ "email": "user@example.com", "password": "SecurePassword123!", "firstName": "Jane", "lastName": "Doe" }`
- **Response (`201 Created`)**: `{ "expiresIn": 900, "idleTimeoutMinutes": 15, "user": { "id": "uuid", "email": "...", "roles": ["USER"], ... } }` + `Set-Cookie` headers
- **Errors**: `400 Bad Request`, `403 Forbidden` (missing CSRF), `409 Conflict` (email already registered)

### `POST /api/auth/login` (Public, CSRF required)
Sets `HttpOnly`, `Secure`, `SameSite=Strict` cookies (`access_token`, `refresh_token`). Raw tokens are never returned in JSON.
- **Request**: `{ "email": "provider@demo.com", "password": "Demo123!" }`
- **Response (`200 OK`)**: `{ "expiresIn": 900, "idleTimeoutMinutes": 15, "user": { ... } }` + `Set-Cookie` headers
- **Errors**: `401 Unauthorized` (invalid credentials, disabled account, or temporary lockout after 5 failed attempts), `403 Forbidden` (missing CSRF)

### `POST /api/auth/refresh` (Public, CSRF required)
Reads the `HttpOnly` `refresh_token` cookie (24-hour TTL), rotates both `access_token` (15-minute TTL) and `refresh_token` cookies, and returns updated session metadata.
- **Response (`200 OK`)**: `{ "expiresIn": 900, "idleTimeoutMinutes": 15, "user": { ... } }` + rotated `Set-Cookie` headers
- **Errors**: `400 Bad Request`, `401 Unauthorized`, `403 Forbidden` (missing CSRF)

### `POST /api/auth/logout` (Public, CSRF required)
Clears `access_token` and `refresh_token` HttpOnly cookies (`Max-Age=0`).
- **Response (`204 No Content`)**

### `GET /api/auth/me` (Authenticated)
- **Response (`200 OK`)**: Current `UserDto`

---

## Patients (`/api/patients`)
Requires role **`STAFF`**, **`PROVIDER`**, or **`ADMIN`** (`USER` receives `403 Forbidden`).
Non-admin users (`STAFF`, `PROVIDER`) may only access patients assigned to them in `user_patient_assignments`; unassigned requests return `403 Forbidden` with generic `"Access is denied"` (no patient data leaked).

### `GET /api/patients`
- **Query**: `search` (optional case-insensitive name or FHIR ID filter) + Spring `Pageable` (`page`, `size`, `sort`; defaults to `lastName,asc`, `firstName,asc`)
- **Response (`200 OK`)**: `PagedResponse<PatientListItemDto>` (`content`, `totalElements`, `totalPages`, `size`, `number`). Each item includes core patient demographics plus `allergyCount`, `highCriticalityAllergyCount`, and `lastVisitDate`. Returns all patients for `ADMIN`, or only assigned patients for `STAFF`/`PROVIDER`.

### `GET /api/patients/{id}`
- **Response (`200 OK`)**: `Patient`
- **Errors**: `403 Forbidden` (unassigned), `404 Not Found` (admin only when ID absent)

### `GET /api/patients/fhir/{fhirId}`
- **Response (`200 OK`)**: `Patient`
- **Errors**: `403 Forbidden` (unassigned or unknown to non-admin), `404 Not Found` (admin only)

### `POST /api/patients/fhir/{fhirId}/sync`
- **Response (`200 OK`)**: Synced `Patient`
- **Errors**: `403 Forbidden` (non-admin without assignment to that FHIR ID), `404 Not Found`

### `POST /api/patients/sync` (`ADMIN` only)
Bulk-syncs the Master Patient Index from the active FHIR provider into the local cache.
- **Response (`200 OK`)**: `{ "synced": 2 }`
- **Errors**: `403 Forbidden` for non-admin roles (`STAFF`, `PROVIDER`, `USER`)

### `GET /api/patients/{id}/consent`
Returns the per-patient pilot consent status (`patientId`, `consentRecorded`, `consentDate`, `recordedBy`, `note`, `updatedAt`). Accessible to authorized users even before consent is recorded.

### `PUT /api/patients/{id}/consent`
Records or updates per-patient consent (`{ "consentRecorded": true, "note": "Signed clinic form #42" }`; `recordedBy` is derived from the authenticated user). Logs a metadata-only `UPDATE_CONSENT` audit entry.
- **Note on `pilot.require-consent=true`**: Until consent is recorded, `GET /api/patients/{id}`, clinical endpoints, and AI summary endpoints return `403 Forbidden` with `code: "CONSENT_REQUIRED"`.

---

## Clinical Data (`/api/patients/{patientId}/clinical`)
Requires role **`STAFF`**, **`PROVIDER`**, or **`ADMIN`** plus patient assignment (or `ADMIN`). All unassigned requests return `403 Forbidden`.

- `GET /api/patients/{patientId}/clinical/encounters` → `Encounter[]`
- `GET /api/patients/{patientId}/clinical/observations` → `Observation[]`
- `GET /api/patients/{patientId}/clinical/appointments` → `Appointment[]`
- `GET /api/patients/{patientId}/clinical/medications` → `Medication[]` (includes verbatim `dosageInstruction`)
- `GET /api/patients/{patientId}/clinical/conditions` → `Condition[]` (active and historical diagnoses)
- `GET /api/patients/{patientId}/clinical/allergies` → `Allergy[]` (allergy intolerances, criticality, and reactions; sorted by criticality `high` first, then newest `recordedDate`)
- `POST /api/patients/{patientId}/clinical/sync` → `200 OK` (syncs encounters, observations, appointments, medications, conditions, and allergies from the active FHIR provider)

---

## AI Insights (`/api/patients/{id}/ai`)
Requires role **`STAFF`**, **`PROVIDER`**, or **`ADMIN`** plus patient assignment (or `ADMIN`).

### `POST /api/patients/{id}/ai/summary/start`
Returns the code-generated **Patient snapshot** immediately (`200 OK`, no LLM call when `ai.default-overview.enabled=false`), answers code-routed clinical questions immediately (`200 OK`), returns cached LLM answers immediately (`200 OK`, `cached=true`), or queues an LLM question job on the single worker thread (`202 Accepted`, `status: "pending"`).
- **Request (optional)**: `{ "question": "...", "regenerate": false }` (`regenerate: true` refreshes the patient's cached snapshot)
- **Response (`200 OK`, instant snapshot / code-routed question / cache hit)**: `{ "status": "ready", "cached": true|false, "summary": { ..., "cached": true|false, "generatedAt": "..." }, "generatedAt": "..." }`
- **Response (`202 Accepted`, queued LLM question)**: `{ "status": "pending", "cached": false, "startedAt": "..." }`
- **Errors**: `403 Forbidden` (generic `"Access is denied"`, or `code: "CONSENT_REQUIRED"` when pilot consent is required), `404 Not Found`

### `GET /api/patients/{id}/ai/summary/status`
Polls background LLM question status or fetches a ready cached snapshot/answer for the patient.
- **Query (optional)**: `question`
- **Response (`200 OK`)**: `{ "status": "pending" | "ready" | "failed" | "idle", "cached": true|false, "summary": ..., "error": ..., "startedAt": ..., "generatedAt": ... }`
- **Errors**: `403 Forbidden`, `404 Not Found`

### `POST /api/patients/{id}/ai/summary`
Synchronous snapshot and question-answering endpoint (used by evaluation scripts, direct API clients, and tests).
- **Default snapshot (`question` omitted, `ai.default-overview.enabled=false`)**: Fully code-generated without calling Ollama (`generatedBy: "Records snapshot"`). Every statement carries `"origin": "records"` and `"verified": true`:
  1. Code-generated one-line patient intro (age, sex, exact active condition names, `Patient` + `Condition` tags)
  2. Allergies (or exact `"No allergy information recorded"`)
  3. Active conditions (with onset year)
  4. Active medications (all active medications with verbatim `dosageInstruction`)
  5. Total visits and latest visit date (`Encounter` + `System/RECORD COUNTS`)
  6. Latest numeric results across all database observations (sorted by test name, latest + up to 2 earlier values)
- **Code-routed questions (`ClinicalQuestionRouter`)**: Allergies (sorted by criticality `high` first, then newest date), medication-class questions (full active medication list + drug-class disclaimer, never yes/no), medication-indication / treatment-for-condition questions (`"any medicine for blood pressure"`, `"is he treated for diabetes"`, `"tablet for thyroid"` → full active medication list + `"The record does not state what each medicine is for; please check the list."`), out-of-scope topics not read by this app (smoking, tobacco, alcohol, family history, vaccination/immunization, surgery/procedures, occupation, diet, exercise, pregnancy → `"Not in the record. This app reads visits, lab results and vitals, medicines, diagnoses, allergies and appointments."`), specific medication queries (`"Is the patient taking X?"`, `"on X?"`, `"prescribed X?"`, `"any X?"` → `"Yes: <exact med + dosage>"` or `"<Capitalized X> is not listed among the active medications. Active medications: ..."`), named lab/vital queries (`"latest X"`, `"last X"`, `"X readings"`, `"X history"`, `"X trend"`, `"all X"`, `"Is his creatinine getting worse?"` → all readings newest first with `Observation` tags and zero worse/better wording, or `"Not in the record"` if none), visit-count/last-visit queries (`"26 visits in total, most recent on 2026-11-16"` from total DB encounters with the latest `Encounter` tag), and general medications/conditions questions are answered directly from the database without calling Ollama (`generatedBy: "Records lookup (code-routed)"`, answer statements carry `"origin": "ai"` and `"verified": true`; labeled `"Looked up from the records"` in the UI without the `"AI-generated summary"` banner).
- **LLM-backed questions**: Open-ended questions not handled by the router retrieve up to **12** newest readings for any test named in the question in addition to the bounded 20-record context (with totals-only `--- RECORD COUNTS ---`), call local Ollama (`generatedBy: "Ollama (llama3.1:8b)"`; labeled `"Written by the AI (check the sources)"` in the UI with the `"AI-generated summary"` banner), strip unknown bracket tags, validate citations, drop stray `"Not in the record"` bullets beside real statements, and replace uncited missing-data phrases or bare `"Yes"`/`"No"` responses with `"Not in the record"`.
- **Request (optional)**: `{ "question": "What is the latest HbA1c and earlier values?" }`
- **Response (`200 OK`, default snapshot example)**:
  ```json
  {
    "auditLogId": "uuid",
    "patientId": "uuid",
    "summary": "65-year-old male with Chronic kidney disease stage 3",
    "statements": [
      {
        "text": "65-year-old male with Chronic kidney disease stage 3",
        "sources": [
          { "resourceType": "Patient", "resourceId": "opd-patient-5", "date": "1961-11-03" },
          { "resourceType": "Condition", "resourceId": "opd5-cond-1", "date": "2025-05-12" }
        ],
        "verified": true,
        "origin": "records"
      },
      {
        "text": "Allergy to Ibuprofen (NSAIDs) (high criticality) — Acute kidney injury flare and gastritis.",
        "sources": [
          { "resourceType": "AllergyIntolerance", "resourceId": "opd5-alg-1", "date": "2025-05-12" }
        ],
        "verified": true,
        "origin": "records"
      },
      {
        "text": "Active conditions (1): Chronic kidney disease stage 3 (onset 2025).",
        "sources": [
          { "resourceType": "Condition", "resourceId": "opd5-cond-1", "date": "2025-05-12" }
        ],
        "verified": true,
        "origin": "records"
      },
      {
        "text": "Active medications (1): Linagliptin 5 mg Oral Tablet OD",
        "sources": [
          { "resourceType": "MedicationRequest", "resourceId": "opd5-med-1", "date": "2026-11-12" }
        ],
        "verified": true,
        "origin": "records"
      },
      {
        "text": "Visits: 4 in total, most recent on 2026-11-12",
        "sources": [
          { "resourceType": "Encounter", "resourceId": "opd5-enc-4", "date": "2026-11-12" },
          { "resourceType": "System", "resourceId": "RECORD COUNTS" }
        ],
        "verified": true,
        "origin": "records"
      },
      {
        "text": "Serum Creatinine 1.82 mg/dL on 2026-11-12 (earlier: 1.74 on 2026-05-16, 1.68 on 2025-11-08)",
        "sources": [
          { "resourceType": "Observation", "resourceId": "opd5-obs-cr-4", "date": "2026-11-12" },
          { "resourceType": "Observation", "resourceId": "opd5-obs-cr-3", "date": "2026-05-16" },
          { "resourceType": "Observation", "resourceId": "opd5-obs-cr-2", "date": "2025-11-08" }
        ],
        "verified": true,
        "origin": "records"
      }
    ],
    "sources": [
      { "resourceType": "Patient", "resourceId": "opd-patient-5", "date": "1961-11-03" },
      { "resourceType": "Observation", "resourceId": "opd5-obs-cr-4", "date": "2026-11-12" }
    ],
    "generatedBy": "Records snapshot",
    "grounded": true,
    "disclaimer": "AI-generated summary. Verify against the source records.",
    "generatedAt": "2026-12-27T09:30:00Z"
  }
  ```
- **Errors**: `403 Forbidden`, `404 Not Found`, `503 Service Unavailable` (only when an LLM-backed question is asked while Ollama is unreachable)

### `POST /api/patients/{id}/ai/summary/feedback`
Records pilot-evaluation clinician accuracy feedback without storing clinical text.
- **Request**: `{ "auditLogId": "uuid", "accurate": true }` (both fields required; `auditLogId` must belong to the same patient)
- **Response (`201 Created`)**: `{ "id": "uuid", "auditLogId": "uuid", "patientId": "uuid", "accurate": true, "createdAt": "..." }`
- **Errors**: `400 Bad Request` (missing/invalid/mismatched `auditLogId` or missing `accurate`), `403 Forbidden`, `404 Not Found`

### `GET /api/patients/{id}/ai/audit-logs/{auditLogId}`
Returns metadata-only AI summary execution telemetry (`promptEvalCount`, `evalCount`, `durationMs`, `numCtx`, `promptTruncated`) for an audit log belonging to the patient. Never returns clinical text or prompts.
- **Response (`200 OK`)**: `AiAuditLogResponse`
- **Errors**: `403 Forbidden`, `404 Not Found`

---

## Admin Management (`/api/admin/users`)
Requires role **`ADMIN`** (`403 Forbidden` for all other roles).

### `GET /api/admin/users`
Returns all user accounts with their assigned roles (`UserDto[]`, ordered by email).
- **Response (`200 OK`)**: `UserDto[]`

### `POST /api/admin/users/{userId}/patients/{patientId}`
Assigns a patient to a user (idempotent).
- **Response (`201 Created`)**: `{ "id": "uuid", "userId": "uuid", "patientId": "uuid", "createdAt": "..." }`

### `DELETE /api/admin/users/{userId}/patients/{patientId}`
Unassigns a patient from a user.
- **Response (`204 No Content`)**

### `PUT /api/admin/users/{userId}/role`
Changes a user's role (`USER`, `STAFF`, `PROVIDER`, `ADMIN`).
- **Request**: `{ "role": "PROVIDER" }`
- **Response (`200 OK`)**: Updated `UserDto`
- **Errors**: `400 Bad Request` (unknown role, or attempting to demote the last remaining `ADMIN`), `404 Not Found`

### `POST /api/admin/ai/summaries/prewarm` (`ADMIN` only)
Queues background AI summary generation on the single-worker queue for all patients (or an explicit `patientIds` list) to pre-populate `ai_summary_cache`.
- **Request (optional)**: `{ "patientIds": ["uuid-1"], "forceRegenerate": false }` (omit `patientIds` to prewarm all patients)
- **Response (`202 Accepted`)**: `{ "queued": 6, "alreadyCached": 2, "notFound": 0, "totalRequested": 8, "queuedPatientIds": [...] }`
- **Errors**: `403 Forbidden` for non-admin roles

### `DELETE /api/admin/patients/{patientId}` (`ADMIN` only)
Permanently deletes one patient and all associated clinical records, AI summary cache, clinician feedback, consent record, user assignments, and AI audit logs, writing one metadata-only `DELETE_PATIENT` audit entry containing no patient content.
- **Response (`204 No Content`)**
- **Errors**: `403 Forbidden` (non-admin), `404 Not Found`

### `GET /api/admin/audit/patient-access` (`ADMIN` only)
Returns paginated metadata-only audit logs (`userEmail`, `patientId`, `action`, `outcome`, `createdAt`) of who viewed, updated consent for, or deleted which patient.
- **Response (`200 OK`)**: `PagedResponse<PatientAccessAuditLog>`
- **Errors**: `403 Forbidden` (non-admin)

---

## Health & Environment Info (`/actuator`)

### `GET /actuator/info` (Public)
Returns application metadata plus active Spring profile and pilot configuration (`environment.profiles`, `environment.demoMode`, `environment.idleTimeoutMinutes`, `environment.requireConsent`). `demoMode` is `true` only when `dev` or `demo` is active and `prod` is not active; the frontend uses this to show or hide the synthetic-data demo banner and configure idle logout.

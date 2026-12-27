# FHIR Patient Insights Platform

## Overview
The FHIR Patient Insights Platform is a healthcare interoperability project demonstrating secure, FHIR R4-based clinical data synchronization and grounded local AI summarization. It connects to either an in-memory mock provider or any standard FHIR R4 server (such as a local HAPI FHIR server loaded with Synthea patients), caches patient demographics, conditions, allergies, encounters, observations, medications (with verbatim dosage instructions), and appointments in a React clinical dashboard, and generates grounded summaries locally via Ollama (Llama 3.1 8B) without sending patient data to external LLM APIs. Access is enforced with `HttpOnly`, `Secure`, `SameSite=Strict` JWT cookies (with refresh rotation, SPA CSRF protection, and idle auto-logout), Role-Based Access Control (`USER`, `STAFF`, `PROVIDER`, `ADMIN`), database-backed patient-level assignments (`user_patient_assignments`), per-patient pilot consent gating (`pilot.require-consent`), and metadata-only access auditing across every patient, clinical, and AI endpoint.

## Key Capabilities
- **FHIR R4 Integration**: Synchronizes Patient, Condition, AllergyIntolerance, Encounter, Observation, MedicationRequest, and Appointment resources through an abstracted `FhirProviderClient` layer (`MockFhirProviderAdapter` by default, plus `RemoteFhirProviderAdapter` for any FHIR R4 server).
- **Clinical Dashboard**: React/TypeScript UI with an automatic synthetic-data demo banner in `dev`/`demo` profiles (via `/actuator/info`, hidden in `prod`), searchable & sortable patient list with allergy counts and last visit dates, compact patient header (name, age, sex, patient ID), prominent top allergy banner (red chip for high criticality; `"No allergy information recorded"` when empty), zero-dependency inline SVG trend charts for repeated vitals and labs (exact values/units without normal/abnormal coloring), six clinical tabs (`Summary`, `Conditions`, `Visits`, `Vitals and Labs`, `Medications` with verbatim dosage text, `Appointments`), and responsive laptop/phone layouts.
- **Database-Backed Patient-Level Access Control**: `ADMIN` can access all patients; `STAFF` and `PROVIDER` can access only patients explicitly assigned to them in `user_patient_assignments`; newly self-registered `USER` accounts have no clinical access until upgraded by an `ADMIN`.
- **Admin Management Endpoints**: `ADMIN`-only APIs to assign/unassign patients to users and update user roles.
- **Grounded AI Summarization, Async Cache & Pilot Feedback**: Local Ollama summarization enclosed in `<PatientRecords>` delimiters (allergies first, active conditions, verbatim medication dosages, deterministic `[RECORD COUNTS]`, ≤12 statements, `num_predict=700`), single-worker async queue with SHA-256 `records_hash` caching (`ai_summary_cache`), 3-second polling UI with elapsed timer & `Regenerate`, admin cache prewarm (`POST /api/admin/ai/summaries/prewarm`), per-statement source citations validated strictly against backend records, `"Not in the record"` / `"No allergy information recorded"` fallbacks, unverified-statement flagging, visible clinical disclaimer, non-PHI audit logging with token/latency telemetry, and clinician accurate/inaccurate feedback persistence.
- **Automated Testing & CI/CD**: 125 backend tests (118 unit/integration tests + 7 PostgreSQL Testcontainers integration tests) with JaCoCo coverage and 26 frontend Vitest tests configured in GitHub Actions (`.github/workflows/ci.yml`).
- **Supervised Clinic Pilot Hardening**: `HttpOnly`/`Secure`/`SameSite=Strict` cookie auth + SPA CSRF (`XSRF-TOKEN` / `X-XSRF-TOKEN`) + configurable idle auto-logout (default 15 min), HTTPS TLS termination in Nginx (`frontend/nginx.ssl.conf`, `scripts/make-selfsigned-cert.ps1`) with HSTS and strict CSP, hardened `docker-compose.prod.yml` (internal-only DB, zero default passwords), one-time `ADMIN` bootstrap (`scripts/bootstrap-admin.ps1`), compressed PostgreSQL backup/restore (`scripts/backup.ps1`, `scripts/restore.ps1`), per-patient pilot consent enforcement (`pilot.require-consent`), metadata-only patient view auditing, and `ADMIN`-only complete patient erasure (`DELETE /api/admin/patients/{id}`).

## Architecture Diagram
```mermaid
flowchart TD
    U["User Browser"] -->|HTTP/HTTPS| N["Nginx Reverse Proxy"]

    N -->|Serves| R["React SPA (Vite)"]
    N -->|Proxies /api| S["Spring Boot 3 (Java 21)"]

    S --> SEC["JWT + RBAC + PatientAuthorizationService"]
    SEC --> C["Patient & Clinical Services"]
    SEC --> AI["PatientAiService"]

    C --> F["FHIR Provider Factory"]
    C --> DB[("PostgreSQL (prod) / H2 (dev)")]

    F -->|Default| M["MockFhirProviderAdapter"]
    F -.->|Configured via fhir.provider=remote| RF["RemoteFhirProviderAdapter (FHIR R4)"]

    AI --> CB["PatientContextBuilder (<PatientRecords>)"]
    AI --> PARSE["AiSummaryStatementParser"]
    AI --> LP["OllamaLlmProvider"]
    LP <--> O["Ollama (Llama 3.1 8B)"]
```

## Technology Stack
| Technology | Purpose |
|------------|---------|
| **Java 21 / Spring Boot 3.3** | Backend REST API, Spring Security, JPA, Actuator |
| **PostgreSQL 15 / Flyway (`V1`–`V13`)** | Production relational database and schema migrations |
| **H2 Database** | In-memory database for `dev` and unit/MockMvc `test` profiles |
| **HAPI FHIR R4** | FHIR R4 resource parsing, validation, and client adapter |
| **Ollama (`llama3.1:8b`)** | Local, privacy-preserving LLM for grounded summarization |
| **React 19 / TypeScript / Vite 8** | Frontend SPA with Material UI and Axios refresh-token interceptor |
| **Vitest 5 / Testing Library** | Frontend component and auth-interceptor tests |
| **Testcontainers / JaCoCo** | Real PostgreSQL integration testing and backend coverage reporting |
| **Docker & Nginx** | Multi-stage container builds and reverse proxy configuration |

## Roles & Access Control
| Role | Clinical & AI Access | Notes |
|------|----------------------|-------|
| **`USER`** | None (`403 Forbidden`) | Default role assigned on self-registration (`POST /api/auth/register`). |
| **`STAFF`** | Assigned patients only | Access governed by `user_patient_assignments`; unassigned requests return `403` with generic error messages. |
| **`PROVIDER`** | Assigned patients only | Same clinical/AI endpoints as `STAFF`, strictly scoped to assigned patients. |
| **`ADMIN`** | All patients | Can bulk-sync MPI (`POST /api/patients/sync`), assign/unassign patients (`POST`/`DELETE /api/admin/users/{userId}/patients/{patientId}`), and change user roles (`PUT /api/admin/users/{userId}/role`, protecting the last remaining `ADMIN`). |

## Documentation
- [docs/PILOT_CHECKLIST.md](docs/PILOT_CHECKLIST.md) — Supervised single-machine clinic pilot install, BitLocker/backup encryption, Windows hardening, teardown, and one-page staff briefing
- [docs/DEMO.md](docs/DEMO.md) — 10-minute mentor presentation walkthrough and troubleshooting guide
- [testdata/DEMO_PATIENTS.md](testdata/DEMO_PATIENTS.md) — Synthetic Hyderabad OPD demo patient profiles (`opd-patient-1`–`opd-patient-8`)
- [DEPLOYMENT.md](DEPLOYMENT.md) — Local development, environment variables, Docker Compose, and CI setup
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — System, auth, FHIR sync, access control, and AI flows
- [docs/SECURITY.md](docs/SECURITY.md) — Cookie auth, CSRF, RBAC, patient-level ACL, consent, audit, TLS, and AI guardrails
- [docs/API.md](docs/API.md) — REST API reference (OpenAPI/Swagger UI available at `/swagger-ui.html` in `dev` only)
- [docs/AI.md](docs/AI.md) — Grounded summarization pipeline, `<PatientRecords>` fencing, citations, and feedback
- [docs/DATABASE.md](docs/DATABASE.md) — Flyway migrations (`V1`–`V13`) and entity-relationship diagram
- [docs/RESUME_PROJECT.md](docs/RESUME_PROJECT.md) — Accurate project summary and technical talking points

## Quick Start (Fresh Clone)

### 1. Install Prerequisites
- **Java 21** (JDK 21)
- **Node.js 22+** (includes `npm`)
- **Ollama** (https://ollama.com) with the `llama3.1:8b` model pulled:
  ```powershell
  ollama pull llama3.1:8b
  ```

### 2. Start the Demo
From the repository root (PowerShell on Windows):
```powershell
.\scripts\start-demo.ps1
```

This single command checks Ollama and `llama3.1:8b`, builds and starts the backend (`dev` profile, `mock` FHIR provider, in-memory H2 + 8 synthetic Hyderabad OPD patients), installs frontend dependencies if missing and starts the Vite UI, waits for both to be healthy, logs in as `admin@demo.com` to prewarm AI summaries, and prints the app URL (`http://localhost:5173`) and demo accounts.

- Pass `-WaitForPrewarm` if you want the script to wait until all demo patient summaries finish caching before opening the browser.
- Stop both servers cleanly at any time with:
  ```powershell
  .\scripts\stop-demo.ps1
  ```
- Follow [docs/DEMO.md](docs/DEMO.md) for a 10-minute guided walkthrough.

Demo accounts seeded **only** in `dev` and `demo` profiles (password: `Demo123!`), including 8 synthetic Hyderabad OPD demo patients (`opd-patient-1`–`opd-patient-8`, documented in [testdata/DEMO_PATIENTS.md](testdata/DEMO_PATIENTS.md)) requiring no HAPI FHIR or Docker:
- `admin@demo.com` (`ADMIN` — all patients + user assignment, bulk sync, prewarm)
- `provider@demo.com` (`PROVIDER` — assigned all 8 OPD demo patients + `mock-patient-1`, `mock-patient-2` in mock mode, or all 20 Synthea patients via setup script)
- `staff@demo.com` (`STAFF` — assigned `opd-patient-1`–`opd-patient-4` + `mock-patient-1` in mock mode, or 10 of 20 Synthea patients via setup script)
- `user@demo.com` (`USER` — no clinical access)

## Synthetic Test Data (Synthea + Local HAPI FHIR)
To test the app with 20 realistic synthetic patients (seed `42`, ages `40-85`) instead of the built-in mock adapter, use the optional `testdata` Docker Compose profile (`hapiproject/hapi:latest` on port `8090`) and the repeatable PowerShell script in [`scripts/setup-synthea-testdata.ps1`](scripts/setup-synthea-testdata.ps1). Generated Synthea files live in `testdata/` (gitignored).

```powershell
# 1. Start the backend connected to the local HAPI FHIR server (dev/demo profile; no bearer token required outside prod)
cd backend
$env:FHIR_PROVIDER="remote"
$env:FHIR_REMOTE_BASE_URL="http://localhost:8090/fhir"
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"

# 2. In a second terminal from the repo root, download Synthea, generate 20 patients,
#    start HAPI FHIR (--profile testdata), load the bundles, sync all 20 patients & clinical records
#    as admin@demo.com, and assign 20 to provider@demo.com and 10 to staff@demo.com:
.\scripts\setup-synthea-testdata.ps1
```

Re-run with `-SkipDownload -SkipGenerate` to reload/resync existing bundles, or `-ResetHapi` to start from a fresh HAPI FHIR container.

## Known Limitations & Pilot Review Items
- **Remote FHIR Authentication**: `RemoteFhirProviderAdapter` uses a configured bearer token (`FHIR_REMOTE_TOKEN`, strictly required in `prod` profile and optional in `dev`/`demo` for local HAPI testing); SMART-on-FHIR OAuth 2.0 launch flows are not yet implemented.
- **Self-Signed LAN TLS**: Single-machine clinic pilots use a self-signed LAN certificate (`scripts/make-selfsigned-cert.ps1`) that must be imported into Windows Trusted Root Certification Authorities on clinic PCs (see [docs/PILOT_CHECKLIST.md](docs/PILOT_CHECKLIST.md)).
- **Compliance & Data**: Not HIPAA/ONC certified. `DemoDataSeeder` runs only under `dev`/`demo` profiles; production deployments (`docker-compose.prod.yml`) require explicit `.env` secrets, one-time `scripts/bootstrap-admin.ps1`, and enforce `PILOT_REQUIRE_CONSENT=true` by default.

# FHIR Patient Insights Platform

## Overview
The FHIR Patient Insights Platform is a healthcare interoperability prototype designed to demonstrate secure, FHIR R4-based integration with EHR ecosystems (including a ModMed-oriented adapter architecture). It synchronizes and caches a patient's clinical data—encounters, observations, medications, and appointments—in a React clinical dashboard and provides grounded local AI summarization via Ollama (Llama 3.1 8B) without sending patient data to external LLM APIs. Access is enforced with JWT authentication (with refresh-token rotation), Role-Based Access Control (`USER`, `STAFF`, `PROVIDER`, `ADMIN`), and database-backed patient-level assignments (`user_patient_assignments`) across every patient, clinical, and AI endpoint.

## Key Capabilities
- **FHIR R4 Integration**: Synchronizes Patient, Encounter, Observation, MedicationRequest, and Appointment resources through an abstracted `FhirProviderClient` layer (`MockFhirProviderAdapter` by default, plus a `ModMedFhirProviderAdapter` tested against WireMock).
- **Clinical Dashboard**: React/TypeScript UI displaying patient demographics, encounters, vitals & labs, medications, appointments, and grounded AI summaries.
- **Database-Backed Patient-Level Access Control**: `ADMIN` can access all patients; `STAFF` and `PROVIDER` can access only patients explicitly assigned to them in `user_patient_assignments`; newly self-registered `USER` accounts have no clinical access until upgraded by an `ADMIN`.
- **Admin Management Endpoints**: `ADMIN`-only APIs to assign/unassign patients to users and update user roles.
- **Grounded AI Summarization & Pilot Feedback**: Local Ollama summarization enclosed in `<PatientRecords>` delimiters, per-statement source citations validated strictly against backend records, `"Not in the record"` fallback for missing data, visible clinical disclaimer, non-PHI audit logging, and clinician accurate/inaccurate feedback persistence.
- **Automated Testing & CI/CD**: 66 backend tests (65 H2/unit/integration tests + 1 PostgreSQL Testcontainers integration test) with JaCoCo coverage and 10 frontend Vitest tests configured in GitHub Actions (`.github/workflows/ci.yml`).
- **Containerized Deployment Config**: Multi-stage Dockerfiles, `docker-compose.yml`, and Nginx reverse proxy configuration (structural config committed; local Docker runtime was not verified because Docker Engine was unavailable on the dev machine).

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
    F -.->|Configured via fhir.provider=modmed| MM["ModMedFhirProviderAdapter"]

    AI --> CB["PatientContextBuilder (<PatientRecords>)"]
    AI --> PARSE["AiSummaryStatementParser"]
    AI --> LP["OllamaLlmProvider"]
    LP <--> O["Ollama (Llama 3.1 8B)"]
```

## Technology Stack
| Technology | Purpose |
|------------|---------|
| **Java 21 / Spring Boot 3.3** | Backend REST API, Spring Security, JPA, Actuator |
| **PostgreSQL 15 / Flyway (`V1`–`V8`)** | Production relational database and schema migrations |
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
- [DEPLOYMENT.md](DEPLOYMENT.md) — Local development, environment variables, Docker Compose, and CI setup
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — System, auth, FHIR sync, access control, and AI flows
- [docs/SECURITY.md](docs/SECURITY.md) — Authentication, RBAC, patient-level ACL, secrets, and AI guardrails
- [docs/API.md](docs/API.md) — REST API reference (OpenAPI/Swagger UI available at `/swagger-ui.html`)
- [docs/AI.md](docs/AI.md) — Grounded summarization pipeline, `<PatientRecords>` fencing, citations, and feedback
- [docs/DATABASE.md](docs/DATABASE.md) — Flyway migrations (`V1`–`V8`) and entity-relationship diagram
- [docs/RESUME_PROJECT.md](docs/RESUME_PROJECT.md) — Accurate project summary and technical talking points

## Local Quick Start (`dev` Profile)
```bash
# Terminal 1 — Backend (H2 in-memory DB + DemoDataSeeder)
cd backend
./gradlew bootRun --args="--spring.profiles.active=dev"   # Windows: .\gradlew.bat bootRun --args="--spring.profiles.active=dev"

# Terminal 2 — Frontend (requires Node 22+)
cd frontend
npm ci
npm run dev
```

Demo accounts seeded **only** in `dev` and `demo` profiles (password: `Demo123!`):
- `admin@demo.com` (`ADMIN` — all patients)
- `provider@demo.com` (`PROVIDER` — assigned `mock-patient-1`, `mock-patient-2`)
- `staff@demo.com` (`STAFF` — assigned `mock-patient-1`)
- `user@demo.com` (`USER` — no clinical access)

## Known Limitations & Pilot Review Items
- **Token Storage**: Access and refresh JWTs are stored in browser `localStorage` (automatic silent refresh is implemented, but `localStorage` has XSS exposure; migrate to `HttpOnly`, `SameSite` cookies before production).
- **Docker Verification**: Dockerfiles, `nginx.conf`, and `docker-compose.yml` are committed, but local Docker runtime (`docker compose up`, `nginx -t` in container, and local Testcontainers execution) was not executed locally because Docker Engine was unavailable.
- **ModMed Integration**: Prototype adapter tested against WireMock only — no live ModMed production credentials or OAuth 2.0 SMART launch flow are connected.
- **Compliance & Data**: Not HIPAA/ONC certified. `DemoDataSeeder` runs only under `dev`/`demo` profiles; production deployments require explicit `JWT_SECRET` (≥ 32 chars) and `DB_PASSWORD` environment variables.

# Resume & Portfolio Reference

Accurate project summary and talking points matching the verified implementation.

## A. Project Title
**FHIR Patient Insights Platform**

## B. One-Line Description
A FHIR R4 healthcare interoperability dashboard and grounded local-AI clinical summarization prototype built with Spring Boot (Java 21), React/TypeScript, PostgreSQL, and Ollama, secured with JWT refresh rotation, RBAC, and database-backed patient-level access control.

## C. High-Impact Resume Bullets
- Architected a **Java 21 / Spring Boot 3** backend with **HAPI FHIR R4** integration abstracting EHR access across a synthetic mock provider and a **ModMed**-oriented adapter (verified via WireMock contract tests), syncing patients, encounters, observations, medications, and appointments into PostgreSQL via Flyway (`V1`–`V8`).
- Enforced defense-in-depth healthcare access control combining **JWT access/refresh authentication**, **RBAC** (`USER`, `STAFF`, `PROVIDER`, `ADMIN` with unprivileged self-registration), and database-backed **patient-level assignment checks** (`user_patient_assignments`) across every patient, clinical, and AI endpoint to prevent cross-patient IDOR.
- Built a grounded **AI summarization pipeline** over local **Ollama (Llama 3.1 8B)** using `<PatientRecords>` prompt fencing, backend-validated per-statement source citations (`ResourceType/id | date`), `"Not in the record"` fallback for missing data, metadata-only non-PHI audit logging, and persisted clinician accuracy feedback.
- Developed a **React / TypeScript / Material UI** clinical dashboard supporting patient sync, encounters, vitals & labs, medications, appointments, silent JWT refresh-token rotation, and clinician AI summary evaluation.
- Configured automated verification via **GitHub Actions** covering **62 backend tests** (including PostgreSQL Testcontainers + JaCoCo) and **10 frontend Vitest tests**, along with multi-stage Dockerfiles and Nginx reverse-proxy configuration.

## D. 30-Second Elevator Pitch
"I built a FHIR R4 patient insights prototype designed for third-party EHR integrations. A Spring Boot backend syncs encounters, observations, medications, and appointments into PostgreSQL and enforces strict database-backed patient-level access control so clinicians only see patients assigned to them. It also integrates a local Ollama LLM that summarizes only the authorized records inside `<PatientRecords>` tags, links each statement back to backend-verified FHIR resource IDs, logs metadata without PHI, and lets clinicians record accurate/inaccurate feedback."

## E. Anticipated Interview Questions
1. **"How do you prevent IDOR / cross-patient data access?"**
   *Answer*: Every patient, clinical, and AI endpoint checks `PatientAuthorizationService` against the `user_patient_assignments` table before loading clinical records or contacting the LLM. `GET /api/patients` filters to assigned patients only, and unassigned lookups return a generic `403 Forbidden` with no patient identifiers in the error body.
2. **"How do you keep the LLM from hallucinating sources or acting as a doctor?"**
   *Answer*: The LLM never touches the DB or FHIR. `PatientContextBuilder` injects bounded records with `[ResourceType/id | date]` tags inside `<PatientRecords>`, instructs the model to summarize only and never diagnose or suggest treatment, and `AiSummaryStatementParser` drops any citation not in the backend's authoritative source list while normalizing missing-info answers to `"Not in the record"`.
3. **"Is this connected to live ModMed production or certified for real PHI?"**
   *Answer*: No—it is a prototype. The ModMed adapter is tested with WireMock against the FHIR R4 contract, demo accounts/patients seed only under `dev`/`demo` profiles, and migrating JWT storage from `localStorage` to `HttpOnly` cookies plus full HIPAA/ONC compliance governance would be required before production.

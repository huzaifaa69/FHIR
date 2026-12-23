# Architecture Documentation

This document describes the implemented workflows of the FHIR Patient Insights Platform.

## A. Overall System Architecture
The application is a three-tier system: React/TypeScript SPA, stateless Spring Boot REST API, and PostgreSQL (H2 in `dev`/`test`), integrated with an abstracted FHIR R4 provider and an optional local Ollama LLM.

```mermaid
graph LR
    Client["React Browser Client"] -->|HTTP/HTTPS| Nginx["Nginx Reverse Proxy"]
    Nginx -->|Serves SPA| Static["Static Assets"]
    Nginx -->|Proxies /api & /actuator| Spring["Spring Boot API"]
    Spring --> DB[("PostgreSQL")]
    Spring --> FHIR["FhirProviderFactory (Mock / Remote FHIR R4)"]
    Spring --> AI["OllamaLlmProvider"]
```

## B. Authentication & Refresh Token Flow
Authentication uses stateless HS256 JWTs: 15-minute access tokens and 24-hour refresh tokens.

```mermaid
sequenceDiagram
    participant User
    participant Frontend
    participant AuthController
    participant DB
    participant JwtFilter

    User->>Frontend: Submit credentials
    Frontend->>AuthController: POST /api/auth/login
    AuthController->>DB: Verify BCrypt password & lockout
    DB-->>AuthController: Valid user + roles
    AuthController-->>Frontend: accessToken (15m) + refreshToken (24h)
    Frontend->>Frontend: Store tokens in localStorage
    Frontend->>JwtFilter: GET /api/patients (Bearer accessToken)
    alt Access token expired (401)
        Frontend->>AuthController: POST /api/auth/refresh
        AuthController-->>Frontend: New accessToken + refreshToken
        Frontend->>JwtFilter: Retry original request
    end
```

## C. FHIR Synchronization Flow
The backend syncs patient demographics (`PatientSyncService`) and clinical data (`ClinicalService`) from the active `FhirProviderClient` into local normalized tables.

```mermaid
sequenceDiagram
    participant Controller
    participant Authz as PatientAuthorizationService
    participant ClinicalService
    participant FhirFactory as FhirProviderFactory
    participant Provider as FhirProviderClient
    participant DB

    Controller->>Authz: checkAccess(username, patientId)
    Authz-->>Controller: Authorized
    Controller->>ClinicalService: syncClinicalData(patientId)
    ClinicalService->>FhirFactory: getDefaultClient()
    FhirFactory-->>ClinicalService: Mock or Remote FHIR R4 adapter
    ClinicalService->>Provider: searchEncounters / Observations / Appointments / Medications
    Provider-->>ClinicalService: FhirSearchResult
    ClinicalService->>DB: Upsert normalized clinical rows
    ClinicalService-->>Controller: 200 OK
```

## D. Patient-Level Authorization (IDOR Protection) Flow
Every patient, clinical, and AI endpoint enforces both role checks and database-backed patient assignments (`user_patient_assignments`).

```mermaid
flowchart TD
    Req["Incoming Request (/api/patients/...)"] --> Role{"Role in STAFF, PROVIDER, ADMIN?"}
    Role -->|No (e.g. USER)| Deny["403 Forbidden (Access is denied)"]
    Role -->|Yes| Admin{"Role is ADMIN?"}
    Admin -->|Yes| Allow["Allow (all patients)"]
    Admin -->|No (STAFF / PROVIDER)| Assigned{"Row in user_patient_assignments?"}
    Assigned -->|Yes| Allow
    Assigned -->|No| Deny
```

## E. AI Summarization & Pilot Feedback Flow
The LLM never accesses the database or FHIR directly.

```mermaid
sequenceDiagram
    participant UI as AiSummaryPanel
    participant Ctrl as PatientAiController
    participant Svc as PatientAiService
    participant Authz as PatientAuthorizationService
    participant CB as PatientContextBuilder
    participant LLM as OllamaLlmProvider
    participant Parser as AiSummaryStatementParser
    participant Audit as AiAuditService

    UI->>Ctrl: POST /api/patients/{id}/ai/summary
    Ctrl->>Svc: generatePatientSummary(id, username, req)
    Svc->>Authz: checkAccess(username, id)
    Svc->>LLM: isAvailable()
    Svc->>CB: buildContext(patient, obs, enc, med, question)
    CB-->>Svc: Prompt (<PatientRecords>) + authoritative SourceReferences
    Svc->>LLM: generateText(prompt)
    LLM-->>Svc: Raw model output
    Svc->>Parser: parse(rawOutput, authoritativeSources)
    Parser-->>Svc: Cited statements / "Not in the record"
    Ctrl->>Audit: logAiAction (metadata & resource IDs only, no PHI)
    Ctrl-->>UI: AiSummaryResponse (auditLogId, statements, sources, disclaimer)
    UI->>Ctrl: POST /api/patients/{id}/ai/summary/feedback (accurate: true/false)
    Ctrl-->>UI: 201 Created (saved in ai_summary_feedback)
```

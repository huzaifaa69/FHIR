# Architecture Documentation

This document provides a deep dive into the architectural workflows of the FHIR Patient Insights Platform.

## A. Overall System Architecture
The application is a standard three-tier architecture utilizing an SPA frontend, a stateless REST API backend, and a relational database, augmented by external integrations (FHIR API and Local LLM).

```mermaid
graph LR
    Client[React Browser Client] -->|HTTPs| Nginx[Nginx Reverse Proxy]
    Nginx -->|Serves| Static[Static Assets]
    Nginx -->|Proxies /api| Spring[Spring Boot API]
    Spring --> DB[(PostgreSQL)]
    Spring --> FHIR[FHIR EHR Provider]
    Spring --> AI[Ollama LLM]
```

## B. Authentication & Authorization Flow
Authentication relies on stateless JSON Web Tokens (JWT).

```mermaid
sequenceDiagram
    participant User
    participant Frontend
    participant AuthController
    participant DB
    participant SecurityFilter
    
    User->>Frontend: Submit Login Credentials
    Frontend->>AuthController: POST /api/auth/login
    AuthController->>DB: Verify BCrypt Password
    DB-->>AuthController: Valid
    AuthController-->>Frontend: Return JWT (Access Token)
    Frontend->>Frontend: Store in localStorage
    User->>Frontend: Request Patient Data
    Frontend->>SecurityFilter: GET /api/patients (Bearer JWT)
    SecurityFilter->>SecurityFilter: Validate Signature & Expiry
    SecurityFilter->>Frontend: Proceed to Controller
```

## C. FHIR Synchronization Flow
The backend synchronizes data from the external FHIR provider and caches it locally to ensure fast reads and reduce API limits.

```mermaid
sequenceDiagram
    participant Controller
    participant ClinicalService
    participant FhirFactory
    participant MockModMed[FHIR Provider]
    participant DB
    
    Controller->>ClinicalService: syncClinicalData(patientId)
    ClinicalService->>FhirFactory: getDefaultClient()
    FhirFactory-->>ClinicalService: FhirProviderClient
    ClinicalService->>MockModMed: searchEncounters(criteria)
    MockModMed-->>ClinicalService: FhirSearchResult<Encounter>
    ClinicalService->>DB: Save/Update Encounters
    ClinicalService->>MockModMed: searchObservations(criteria)
    MockModMed-->>ClinicalService: FhirSearchResult<Observation>
    ClinicalService->>DB: Save/Update Observations
    ClinicalService-->>Controller: Success
```

## D. Patient Authorization (IDOR Protection) Flow
Every request to a patient-specific endpoint is bounded by a strict authorization check.

```mermaid
flowchart TD
    Req[Incoming Request: GET /patients/{id}/data]
    Auth[Spring Security Context]
    Check{Is User Authorized for Patient?}
    
    Req --> Auth
    Auth --> Check
    Check -->|Yes| Fetch[Fetch Data from DB]
    Check -->|No| Reject[403 Forbidden / 404 Not Found]
```

## E. AI Summarization Flow
The AI module never queries the database or FHIR directly. It only receives data explicitly handed to it by authorized services.

```mermaid
sequenceDiagram
    participant Frontend
    participant AiController
    participant AuthCheck[IDOR Check]
    participant Context[PatientContextBuilder]
    participant LLM[Ollama Llama 3.1]
    
    Frontend->>AiController: POST /ai/summary
    AiController->>AuthCheck: Verify Access
    AuthCheck-->>AiController: Authorized
    AiController->>Context: buildContext(patientId)
    Context-->>AiController: Formatted String + Resource IDs
    AiController->>LLM: Generate Summary (Strict System Prompt)
    LLM-->>AiController: Markdown Summary
    AiController->>AiController: Log Audit Event (No PHI)
    AiController-->>Frontend: Summary + Authoritative Source IDs
```

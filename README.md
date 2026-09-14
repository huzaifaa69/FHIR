# FHIR Patient Insights Platform

## Overview
The FHIR Patient Insights Platform is a robust healthcare interoperability prototype designed to demonstrate secure, FHIR-based integration with modern electronic health record (EHR) ecosystems (such as ModMed). It aggregates a patient's clinical data—including encounters, observations, appointments, and medications—into a streamlined clinical dashboard. Furthermore, it leverages a grounded Local AI architecture (Ollama with Llama 3.1) to securely summarize authorized patient records without exposing Protected Health Information (PHI) to external LLM APIs. The entire platform is guarded by a strict Role-Based Access Control (RBAC) and JWT authentication framework to prevent cross-patient data leakage (IDOR).

## Key Capabilities
- **FHIR R4 Integration**: Synchronizes standard clinical resources from an abstracted FHIR provider.
- **Patient Dashboard**: Clean, clinical-grade React dashboard for viewing encounters, observations, and medications.
- **ModMed Adapter Architecture**: Designed with an abstraction layer that permits a mock FHIR implementation or a targeted ModMed adapter.
- **JWT & RBAC Security**: Strict patient-level data authorization prevents IDOR attacks and mandates proper provider roles.
- **Grounded AI Summarization**: Local AI reads only the authorized clinical context (retrieved safely from the backend) to summarize patient history.
- **Prompt-Injection Defenses & Audit Logging**: Safe context generation and deterministic source tracking ensure the AI cannot invent resources or act as a diagnostic tool.
- **Automated Testing & CI/CD**: 33 backend tests (with Testcontainers and JaCoCo coverage) and 6 frontend component tests governed by GitHub Actions.
- **Docker Deployment**: Multi-stage, production-oriented Docker configuration featuring Nginx reverse-proxying.

## Architecture Diagram
```mermaid
flowchart TD
    User([User Browser]) -->|HTTPS| Nginx[Nginx Reverse Proxy]
    
    subgraph Frontend
        Nginx -->|Serves| React[React SPA (Vite)]
    end
    
    subgraph Backend Container
        Nginx -->|Proxies /api| SpringBoot[Spring Boot 3 (Java 21)]
        SpringBoot --> Security[JWT & RBAC Security]
        Security --> ClinicalService[Clinical Data Service]
        ClinicalService --> FhirFactory[FHIR Provider Factory]
        Security --> PatientAiService[Patient AI Service]
        PatientAiService --> ContextBuilder[Patient Context Builder]
        PatientAiService --> LlmProvider[LLM Provider Abstraction]
    end
    
    subgraph External Dependencies
        FhirFactory -->|FHIR API| MockFhir[Mock FHIR Provider]
        FhirFactory -.->|FHIR API| ModMed[ModMed FHIR Adapter]
        ClinicalService <--> Postgres[(PostgreSQL)]
        LlmProvider <--> Ollama[Ollama / Llama 3.1 8B]
    end
    
    style ModMed stroke-dasharray: 5 5
```

## Technology Stack
| Technology | Purpose |
|------------|---------|
| **Java 21 / Spring Boot** | Backend REST API, Security, Business Logic |
| **PostgreSQL / Flyway** | Relational Database & Schema Migrations |
| **HAPI FHIR R4** | Parsing and mapping FHIR healthcare resources |
| **Ollama (Llama 3.1)** | Local, privacy-preserving LLM for summarization |
| **React 18 / Vite** | Fast, responsive frontend Single Page Application |
| **Material UI** | Professional, accessible clinical interface components |
| **Testcontainers** | Integration testing against real PostgreSQL instances |
| **Docker & Nginx** | Production-oriented containerized deployment |

## Project Architecture
The project is strictly divided into two primary workspaces:
- `backend/`: A Gradle-based Spring Boot application utilizing domain-driven package structuring (`com.fhirplatform.patient`, `com.fhirplatform.clinical`, `com.fhirplatform.ai`).
- `frontend/`: A Vite-based React application utilizing feature-based folder structuring (`src/features/ai`, `src/features/patient`) and MUI themes.

## Security & AI Principles
Security is treated as a first-class citizen. 
1. **Authorization**: JWT-based authentication mandates users hold the `PROVIDER` role for clinical access. Bounded IDOR checks ensure a provider can only access data explicitly linked to their authorized patients.
2. **AI Guardrails**: The LLM is restricted to a summarizing role. The system constructs a bounded context from database records. Deterministic tracking ensures every statement is linked to an authoritative FHIR resource ID. Raw PHI is excluded from systemic AI audit logs.

## FHIR & ModMed Integration
This platform features a **FHIR Provider Abstraction** layer (`FhirProviderClient`). By default, it operates against a synthetic **Mock FHIR Provider** to simulate EHR payloads without real credentials. The architecture contains a dedicated ModMed adapter, demonstrating how this application can integrate into the ModMed API ecosystem. 
*Note: This is a prototype architecture. It is NOT connected to a live ModMed production environment and contains no real ModMed credentials.*

## Local Development & Docker Deployment
For exhaustive instructions on running the application locally (via H2 and Vite) or via Docker Compose (PostgreSQL and Nginx), please refer to the [DEPLOYMENT.md](DEPLOYMENT.md) documentation.

*Note: During development, Docker runtime orchestration verification was environment-blocked, meaning local `docker-compose up` was structurally validated but not executed in a live Docker Engine environment.*

## Known Limitations & Future Improvements
- **Authentication**: JWTs are currently stored in `localStorage` for SPA convenience. A future production-hardening phase should migrate this to secure, `HttpOnly`, `SameSite` cookies to mitigate XSS risks.
- **AI Hardware**: The LLM relies on local Ollama processing. Production deployment would require dedicated GPU infrastructure or a secure BAA-covered cloud AI provider.
- **Synthetic Data**: All current implementation and testing rely on synthetic mock data. Real EHR integration requires live API credentials and staging environment validation.

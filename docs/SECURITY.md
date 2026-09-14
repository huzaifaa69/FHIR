# Security Documentation

The FHIR Patient Insights Platform implements a defense-in-depth approach to secure simulated Protected Health Information (PHI). 

> **Disclaimer**: All project data is synthetic/demo data. This prototype is not HIPAA/ONC certified for live clinical use.

## Authentication
- **JSON Web Tokens (JWT)**: Authentication is completely stateless. The `JwtTokenProvider` validates the HMAC SHA-256 signature and expiration on every request via the `JwtAuthenticationFilter`.
- **Known Production Tradeoff**: Currently, the JWT is stored in the browser's `localStorage`. In a production hardening phase, this must be migrated to `HttpOnly`, `SameSite` cookies to prevent Cross-Site Scripting (XSS) extraction.
- **Password Hashing**: BCrypt (strength 10) hashes all provider passwords stored in PostgreSQL.
- **Brute-Force Protection**: The system locks out authentication attempts after 5 consecutive failures for a predefined duration (default 15 minutes).

## Authorization & IDOR Protection
- **Role-Based Access Control (RBAC)**: All clinical APIs enforce `@PreAuthorize("hasRole('PROVIDER')")`. 
- **Patient Authorization**: A critical IDOR (Insecure Direct Object Reference) mitigation. Providers cannot arbitrarily access `/api/patients/{uuid}`. The `PatientAuthorizationService` intercepts these requests to guarantee the authenticated provider holds documented clinical access to that specific `uuid`.

## AI Security & Prompt Injection Defense
- **Data Boundary**: The AI (Ollama) is isolated from direct database/FHIR access. Bounded context restricts the LLM to only read what the backend explicitly extracts for the authorized patient.
- **Prompt Injection Defense**: Explicit delimiters (`<clinical_context>`) and strict system prompt guidelines ("DO NOT invent resources, DO NOT answer general questions") limit model hallucination and hijacking.
- **Audit Logging**: Every AI request is logged to the `ai_audit_logs` table (Timestamp, User, Target Patient, Success/Failure, Model used). Raw PHI and full prompt transcripts are intentionally *excluded* from this audit log to minimize the blast radius of log leakage.
- **Source Tracking**: The AI returns data that is strictly mapped back to authoritative FHIR source IDs by the backend.

## Secrets Management
- No API keys, JWT secrets, database passwords, or ModMed credentials are hard-coded in the source.
- Production deployments must inject these via environment variables (see `.env.example`).

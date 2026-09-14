# Resume & Portfolio Reference

This document provides quick-reference points for adding this project to a resume, GitHub portfolio, or discussing it in technical interviews (such as for ModMed).

## A. Project Title
**FHIR Patient Insights Platform**

## B. One-Line Description
A secure, FHIR-integrated healthcare dashboard leveraging grounded Local AI to summarize clinical records with strict patient-level access controls.

## C. High-Impact Resume Bullets
- Architected a **Spring Boot (Java 21)** backend with **FHIR R4** integration, abstracting EHR providers to support synthetic mock environments and **ModMed**-oriented integration adapters.
- Engineered a grounded **AI summarization engine** using local **Ollama (Llama 3.1)**, utilizing contextual boundary fencing and deterministic source-tracking to prevent LLM hallucinations while avoiding external PHI leakage.
- Secured patient data using **JWT** authentication and granular **RBAC**, implementing an intercepting authorization layer to prevent cross-patient **IDOR** (Insecure Direct Object Reference) vulnerabilities.
- Developed a highly responsive **React/TypeScript** frontend utilizing **Vite** and **Material UI**, providing dynamic clinical dashboards for encounters, observations, and medications.
- Established a production-grade deployment pipeline using **Docker Compose**, **Nginx** reverse proxies, and automated CI/CD via **GitHub Actions** enforcing **33 backend integration tests** via **Testcontainers** and JaCoCo coverage.

## D. 30-Second Elevator Pitch
"I built a FHIR-compliant patient insights platform that acts as a prototype for EHR integrations. It syncs encounters, observations, and medications using Spring Boot and PostgreSQL. The standout feature is a local, privacy-preserving AI that summarizes patient history without sending PHI to cloud providers like OpenAI. It's fully containerized, rigorously tested against IDOR vulnerabilities, and features a clean React dashboard."

## E. 2-Minute Technical Explanation
"The backend is a Spring Boot application running on Java 21, backed by PostgreSQL. I used HAPI FHIR to build an abstraction layer capable of swapping between a Mock provider and a ModMed adapter without changing business logic. 
For security, I implemented stateless JWTs and a strict patient-authorization service—if a provider requests patient X's data, the service verifies explicit access before any DB query executes, preventing IDOR. 
The AI component solves the 'hallucination' problem in healthcare by using a *bounded context*. Instead of letting the LLM access the database, the backend pulls authorized FHIR records, constructs a deterministic prompt, and asks a local Llama 3.1 instance (via Ollama) to summarize *only* that text. 
The frontend is a Vite-powered React app using MUI, served in production via an Nginx container that reverse-proxies API requests to bypass CORS issues entirely. Everything is validated by a CI pipeline running Testcontainers for real DB integration tests."

## F. Anticipated Interview Questions
1. **"Why use a local LLM instead of OpenAI API?"**
   *Answer*: To avoid transmitting PHI (Protected Health Information) to third-party endpoints. In a real environment, HIPAA mandates strict BAA (Business Associate Agreements) for cloud providers. Local execution (or an isolated VPC deployment) guarantees data sovereignty.
2. **"How do you prevent the AI from giving a wrong medical diagnosis?"**
   *Answer*: System prompt fencing. The AI is explicitly told it is a summarizer, not a doctor. Furthermore, it doesn't query the database—it only reads the strict context I inject into the prompt.
3. **"How does the ModMed integration architecture work?"**
   *Answer*: I built a `FhirProviderClient` interface. The implementation can be swapped via an environment variable. While I tested with synthetic data via a Mock provider, the adapter class is structurally ready to accept ModMed OAuth endpoints and FHIR base URLs.
4. **"Where do you store the JWT?"**
   *Answer*: Currently in `localStorage` for the prototype. In a hardened production rollout, I would migrate this to HttpOnly, SameSite cookies to mitigate XSS attacks.
5. **"How did you test this?"**
   *Answer*: I used Testcontainers to spin up a real PostgreSQL 15 database during Gradle test execution. This ensures Flyway migrations and JPA queries are identical to production, bypassing the inconsistencies of H2.

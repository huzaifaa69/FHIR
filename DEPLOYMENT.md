# FHIR Patient Insights Platform — Deployment Guide

This guide covers running the application in local development (`dev`), production-oriented Docker Compose (`prod`), and CI.

## Prerequisites
- **Java 21** (Temurin / OpenJDK 21)
- **Node.js 22+** (required by Vitest 5 / Vite 8)
- **Docker & Docker Compose** (for containerized deployment and PostgreSQL Testcontainers)
- **Ollama** (optional, for local AI summarization with `llama3.1:8b`)

---

## 1. Local Development (`dev` Profile — H2 + Mock FHIR)

The `dev` profile (`application-dev.yml`) uses an in-memory H2 database (`flyway.enabled=false`, Hibernate `ddl-auto=update`), the synthetic `MockFhirProviderAdapter`, and `DemoDataSeeder` (which seeds roles, demo accounts, 3 synthetic patients, and initial patient assignments).

### Backend
```bash
cd backend
# macOS / Linux
./gradlew bootRun --args="--spring.profiles.active=dev"

# Windows PowerShell
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

### Frontend
```bash
cd frontend
npm ci
npm run dev
```
The frontend reads `VITE_API_URL=http://localhost:8080` from `frontend/.env.development` and runs on `http://localhost:5173`.

### Demo Accounts (`dev` and `demo` Profiles Only)
Password for all demo accounts: `Demo123!` (never seeded in `prod`).
- `admin@demo.com` — `ADMIN` (access to all patients, role management, patient assignment)
- `provider@demo.com` — `PROVIDER` (assigned `mock-patient-1` and `mock-patient-2`)
- `staff@demo.com` — `STAFF` (assigned `mock-patient-1`)
- `user@demo.com` — `USER` (no clinical access)

---

## 2. Production Configuration & Required Environment Variables

Production (`SPRING_PROFILES_ACTIVE=prod`) uses PostgreSQL with Flyway migrations (`V1`–`V8`), Hibernate `ddl-auto=validate`, and disables the H2 console and `DemoDataSeeder`.

There are **no default/fallback secrets** in `application.yml`, `application-prod.yml`, `RemoteFhirConfig`, or `docker-compose.yml`. The backend refuses to start in `prod` if `JWT_SECRET` is missing or shorter than 32 characters.

| Variable | Required in `prod` | Description |
|----------|--------------------|-------------|
| `DB_HOST`, `DB_PORT`, `DB_NAME` | Yes (defaults: `localhost`, `5432`, `fhirplatform`) | PostgreSQL connection details |
| `DB_USERNAME`, `DB_PASSWORD` | Yes (`DB_PASSWORD` has no fallback) | PostgreSQL credentials |
| `JWT_SECRET` | Yes (≥ 32 chars, no fallback) | HMAC-SHA256 signing key for access & refresh JWTs |
| `FHIR_PROVIDER` | Optional (default: `mock`) | `mock` or `remote` |
| `FHIR_REMOTE_BASE_URL` / `FHIR_REMOTE_TOKEN` | Token required in `prod` when `FHIR_PROVIDER=remote` | Upstream FHIR R4 base URL and bearer token (token optional in `dev`/`demo` for local HAPI FHIR) |
| `OLLAMA_BASE_URL` | Optional (default: `http://localhost:11434`) | Ollama server URL (use `http://host.docker.internal:11434` in Docker) |
| `OLLAMA_MODEL` | Optional (default: `llama3.1:8b`) | Ollama model tag |

---

## 3. Docker Compose Deployment

> **Verification Status**: `frontend/nginx.conf` (`nginx -t`), full-stack `docker compose up --build -d --wait`, `/actuator/health`, frontend serving, login through Nginx, and the optional `testdata` HAPI FHIR profile (`hapiproject/hapi:latest`) have all been verified locally on Docker Desktop.

```bash
cp .env.example .env
# Edit .env and set strong DB_PASSWORD and JWT_SECRET (>= 32 chars)
docker compose up -d --build
```

- **Frontend**: `http://localhost` (served by Nginx on port 80)
- **Backend API**: Reverse-proxied internally by Nginx from `/api/` and `/actuator/` to `http://backend:8080`
- **PostgreSQL**: Persisted in the `postgres_data` volume on the private `fhir-network` bridge (port 5432 is not exposed to the host)
- **Optional HAPI FHIR Test Server (`testdata` profile)**: Not started by default. Start it with `docker compose --profile testdata up -d hapi-fhir` (exposes `http://localhost:8090/fhir`) or run `.\scripts\setup-synthea-testdata.ps1` to generate and load 20 Synthea patients automatically.

---

## 4. Ollama AI Configuration

```bash
ollama pull llama3.1:8b
ollama serve
```
If Ollama is stopped or unreachable, patient and clinical workflows remain unaffected; `POST /api/patients/{id}/ai/summary` returns `503 Service Unavailable` and the UI displays an unavailable notice.

---

## 5. Verification, Tests & CI/CD

GitHub Actions (`.github/workflows/ci.yml`) runs on pushes and pull requests to `main`:
- **Backend job (`ubuntu-latest`, Temurin JDK 21)**: `./gradlew test bootJar jacocoTestReport` (including PostgreSQL Testcontainers on Docker-enabled CI runners)
- **Frontend job (`ubuntu-latest`, Node 22)**: `npm ci`, `npm run test`, `npm run build`

Run locally:
```bash
# Backend tests + executable JAR + JaCoCo report
cd backend
./gradlew test bootJar jacocoTestReport   # Windows: .\gradlew.bat test bootJar jacocoTestReport

# Frontend tests + production build
cd frontend
npm run test
npm run build
```

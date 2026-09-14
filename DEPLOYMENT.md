# FHIR Patient Insights Platform Deployment

This document provides instructions for deploying and running the FHIR Patient Insights Platform in both development and production-like Docker environments.

## Prerequisites
- **Java 21** (for local backend development)
- **Node 20+** (for local frontend development)
- **Docker & Docker Compose** (for containerized deployment and testcontainers)
- **Ollama** (optional, for local LLM AI generation)

---

## 1. Local Development (Implemented & Tested)

### Backend
The backend runs seamlessly using an in-memory H2 database for local development.

```bash
cd backend
./gradlew bootRun
```

### Frontend
```bash
cd frontend
npm ci
npm run dev
```
The frontend proxy routes directly to `http://localhost:8080` in local dev.

### FHIR & Synthetic Data
By default, the backend runs with a synthetic FHIR Mock provider (`FHIR_PROVIDER=mock`). This does not require any external clinical credentials. ModMed integration is structured but requires actual credentials to function.

---

## 2. Docker Deployment (Implemented & Environment Blocked)

We provide a robust `docker-compose.yml` for isolated container deployment using PostgreSQL, Nginx, and a Java 21 JRE runtime.

> **Status: Environment Blocked**
> The Dockerfiles and Compose configurations have been fully implemented. However, during the most recent verification cycle, the local Docker Desktop Engine was unreachable. Thus, while the structural design is sound, the `docker compose up -d` workflow was blocked from runtime execution.

### Step 1: Environment Variables
Create an `.env` file in the root directory based on `.env.example`:

```bash
cp .env.example .env
```
Edit `.env` and set secure values, particularly for `JWT_SECRET` and `DB_PASSWORD`.

### Step 2: Build and Start
```bash
docker-compose up -d --build
```

### Step 3: Accessing the Application
- **Frontend**: `http://localhost` (served via Nginx)
- **Backend API**: Nginx automatically reverse proxies `/api/*` requests to the internal backend container.

---

## 3. Ollama AI Configuration (Implemented & Tested)

The application uses an AI capability (via Ollama) to summarize patient records.
The default model is `llama3.1:8b`.

- **Local Machine**: If Ollama is running on the host machine, the Docker container connects via `http://host.docker.internal:11434`.
- **Unavailable AI**: If Ollama is turned off or not reachable, the core application will continue to function normally. The AI summary feature is fully tested to display a graceful "Service Unavailable" message to the end-user.

---

## 4. Running Verification and Tests (Implemented & Tested)

### CI/CD Pipeline
A GitHub Action is implemented in `.github/workflows/ci.yml` to automatically build and test both the frontend and backend on `push` and `pull_request` to the `main` branch.

### Manual Verification
Run the comprehensive test suites locally:

```bash
# Backend Tests (Requires Docker Engine for Testcontainers)
cd backend
./gradlew test jacocoTestReport

# Frontend Tests
cd frontend
npm run test

# Frontend Production Build Check
npm run build
```

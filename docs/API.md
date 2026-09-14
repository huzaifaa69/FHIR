# REST API Documentation

The FHIR Patient Insights Platform exposes standard RESTful JSON endpoints.
All API endpoints (except `/api/auth/*`) require a valid `Bearer <JWT>` token in the `Authorization` header.

## Authentication (Public)

### POST `/api/auth/login`
- **Purpose**: Authenticate a provider and retrieve a JWT.
- **Body**: `{ "email": "doctor@demo.com", "password": "password123" }`
- **Response (200 OK)**: `{ "token": "ey..." }`
- **Errors**: `401 Unauthorized` (Invalid credentials)

### POST `/api/auth/register`
- **Purpose**: Register a new provider account.
- **Body**: `{ "firstName": "Jane", "lastName": "Doe", "email": "jane@demo.com", "password": "secure" }`

---

## Patient & Clinical Data (Requires `PROVIDER` role)

### GET `/api/patients`
- **Purpose**: Retrieve a list of patients the authenticated provider is authorized to view.
- **Response (200 OK)**: `[ { "id": "uuid", "firstName": "John", "lastName": "Doe", ... } ]`

### GET `/api/patients/{id}`
- **Purpose**: Retrieve details for a specific patient.
- **Errors**: `403 Forbidden` (If the provider is not authorized for this specific patient).

### GET `/api/patients/{id}/encounters`
- **Purpose**: Retrieve clinical encounters for the patient.

### GET `/api/patients/{id}/observations`
- **Purpose**: Retrieve clinical observations (vitals, labs).

### GET `/api/patients/{id}/medications`
- **Purpose**: Retrieve medication requests.

### POST `/api/patients/{id}/sync`
- **Purpose**: Trigger a synchronization with the upstream FHIR provider (ModMed/Mock) to fetch the latest clinical data.
- **Response (200 OK)**: Empty body upon successful DB update.

---

## AI Insights (Requires `PROVIDER` role)

### POST `/api/patients/{id}/ai/summary`
- **Purpose**: Generate a grounded clinical summary based strictly on the patient's records.
- **Body**: `{ "question": "Summarize recent lab observations" }` (Optional)
- **Response (200 OK)**: 
  ```json
  {
    "patientId": "uuid",
    "summary": "The patient recently had a normal blood pressure reading...",
    "sources": [
      { "resourceType": "Observation", "resourceId": "obs-123" }
    ],
    "generatedBy": "llama3.1:8b",
    "success": true,
    "generatedAt": "2026-09-14T20:00:00Z"
  }
  ```
- **Errors**:
  - `403 Forbidden` (IDOR blocked)
  - `503 Service Unavailable` (Ollama backend is unreachable)

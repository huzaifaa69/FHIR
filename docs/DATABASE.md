# Database Documentation

The FHIR Patient Insights Platform utilizes **PostgreSQL** as the primary production relational database. Schema migrations are deterministically managed using **Flyway**.

## Flyway Migrations
Database schemas are defined in `backend/src/main/resources/db/migration/`. 
- Development environments run against H2 natively using these identical migration scripts.
- The `Testcontainers` suite verifies these migrations execute flawlessly against a real PostgreSQL 15 instance during CI builds.

## ER Diagram & Core Tables

```mermaid
erDiagram
    USERS ||--o{ PATIENT_AUTHORIZATIONS : grants
    USERS {
        uuid id PK
        varchar email
        varchar password_hash
        varchar first_name
        varchar last_name
        varchar role
    }
    
    PATIENT ||--o{ ENCOUNTER : has
    PATIENT ||--o{ OBSERVATION : has
    PATIENT ||--o{ MEDICATION_REQUEST : has
    PATIENT ||--o{ PATIENT_AUTHORIZATIONS : authorized_for
    PATIENT {
        uuid id PK
        varchar fhir_id
        varchar first_name
        varchar last_name
        date birth_date
        varchar gender
    }
    
    ENCOUNTER {
        uuid id PK
        uuid patient_id FK
        varchar fhir_id
        varchar status
        timestamp start_time
    }
    
    OBSERVATION {
        uuid id PK
        uuid patient_id FK
        varchar fhir_id
        varchar code
        varchar display
        varchar value
        timestamp effective_time
    }
    
    MEDICATION_REQUEST {
        uuid id PK
        uuid patient_id FK
        varchar fhir_id
        varchar medication
        varchar status
        timestamp authored_on
    }
    
    AI_AUDIT_LOG {
        uuid id PK
        varchar username
        uuid patient_id
        varchar action
        varchar model
        boolean success
        timestamp created_at
    }
```

## Security Configurations
- The database is deployed inside the isolated `fhir-network` Docker bridge.
- Port `5432` is intentionally NOT bound to the host machine in `docker-compose.yml`, preventing external brute-force attacks against the raw PostgreSQL socket. Only the backend container can route to it.

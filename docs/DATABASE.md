# Database Documentation

PostgreSQL 15 is the production relational database, managed with **Flyway** migrations (`backend/src/main/resources/db/migration/`). Local `dev` and unit `test` profiles use H2 in-memory with Hibernate DDL (`flyway.enabled: false`), while `PostgresIntegrationTest` runs Flyway + Hibernate `ddl-auto: validate` against a real PostgreSQL 15 container via Testcontainers whenever Docker is available.

## Flyway Migrations
| Migration | Purpose |
|-----------|---------|
| `V1__baseline.sql` | Enables `uuid-ossp`/`pgcrypto` extensions and creates `system_settings` |
| `V2__users_roles_permissions.sql` | Creates `roles`, `permissions`, `users`, `user_roles`, `role_permissions` and seeds `ADMIN`, `PROVIDER`, `STAFF` roles & permissions |
| `V3__seed_demo_users.sql` | Reserved no-op (`SELECT 1;`); demo accounts are seeded only by `DemoDataSeeder` in `dev`/`demo` profiles |
| `V4__create_patients_clinical.sql` | Creates `patients`, `encounters`, `observations`, `appointments`, `medications` |
| `V5__create_ai_audit_logs.sql` | Creates `ai_audit_logs` (metadata-only AI audit log, no PHI text) |
| `V6__user_patient_assignments.sql` | Creates `user_patient_assignments` (`user_id`, `patient_id`, `created_at`, unique pair) |
| `V7__add_user_role.sql` | Ensures the unprivileged `USER` role exists for self-registration |
| `V8__ai_summary_feedback.sql` | Creates `ai_summary_feedback` (clinician accurate/inaccurate evaluation ratings) |
| `V9__widen_observation_value_to_text.sql` | Widens `observations.obs_value` from `VARCHAR(255)` to `TEXT` so full survey answers are stored without truncation |
| `V10__add_ai_audit_metrics.sql` | Adds nullable prompt size, token, latency, and truncation metadata columns to `ai_audit_logs` |
| `V11__create_conditions_and_allergies.sql` | Creates `conditions` and `allergies` tables with `TEXT` free-text columns (`display`, `substance_display`, `reaction_text`) |
| `V12__create_ai_summary_cache.sql` | Creates `ai_summary_cache` (`patient_id` unique FK with `ON DELETE CASCADE`, `records_hash`, `summary_json TEXT`, `audit_log_id`, `created_at`) |

## Entity-Relationship Diagram

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : assigned_to
    roles ||--o{ role_permissions : grants
    permissions ||--o{ role_permissions : included_in
    users ||--o{ user_patient_assignments : authorized_for
    patients ||--o{ user_patient_assignments : assigned_to
    patients ||--o{ encounters : has
    patients ||--o{ observations : has
    encounters ||--o{ observations : linked_to
    patients ||--o{ appointments : has
    patients ||--o{ medications : has
    patients ||--o{ conditions : has
    patients ||--o{ allergies : has
    patients ||--o| ai_summary_cache : caches_summary
    patients ||--o{ ai_summary_feedback : evaluated_for
    ai_audit_logs ||--o{ ai_summary_feedback : rated_by

    users {
        uuid id PK
        varchar email UK
        varchar password_hash
        varchar first_name
        varchar last_name
        boolean enabled
        boolean account_locked
        int failed_login_count
        timestamptz locked_until
        timestamptz last_login_at
    }

    roles {
        uuid id PK
        varchar name UK
        varchar description
    }

    user_patient_assignments {
        uuid id PK
        uuid user_id FK
        uuid patient_id FK
        timestamptz created_at
    }

    patients {
        uuid id PK
        varchar fhir_id UK
        varchar first_name
        varchar last_name
        date birth_date
        varchar gender
        boolean active
    }

    encounters {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        varchar status
        varchar class_code
        timestamptz start_time
        timestamptz end_time
    }

    observations {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        uuid encounter_id FK
        varchar category
        varchar code
        varchar code_display
        text obs_value
        varchar unit
        timestamptz effective_time
    }

    appointments {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        varchar status
        varchar description
        timestamptz start_time
        timestamptz end_time
    }

    medications {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        varchar status
        varchar medication_code
        varchar medication_display
        text dosage_instruction
        timestamptz authored_on
    }

    conditions {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        varchar code
        text display
        varchar clinical_status
        varchar verification_status
        timestamptz onset_date
        timestamptz recorded_date
    }

    allergies {
        uuid id PK
        varchar fhir_id UK
        uuid patient_id FK
        varchar substance_code
        text substance_display
        varchar clinical_status
        varchar criticality
        text reaction_text
        timestamptz recorded_date
    }

    ai_audit_logs {
        uuid id PK
        varchar user_email
        uuid patient_id
        varchar action
        varchar model
        boolean success
        varchar error_message
        varchar source_references
        int prompt_eval_count
        int eval_count
        bigint duration_ms
        int num_ctx
        boolean prompt_truncated
        timestamptz created_at
    }

    ai_summary_feedback {
        uuid id PK
        uuid audit_log_id FK
        uuid patient_id FK
        varchar user_email
        boolean accurate
        timestamptz created_at
    }

    ai_summary_cache {
        uuid id PK
        uuid patient_id FK
        varchar records_hash
        text summary_json
        uuid audit_log_id FK
        timestamptz created_at
    }
```

## Network & Security Notes
- In `docker-compose.yml`, PostgreSQL runs on the private `fhir-network` bridge and port `5432` is not published to the host.
- `DB_PASSWORD` is required via environment variable (`${DB_PASSWORD:?...}`) with no fallback.

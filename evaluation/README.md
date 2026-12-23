# AI Summary Evaluation Tool

Evaluates the grounded AI clinical summary endpoint (`POST /api/patients/{id}/ai/summary`) across all 20 synthetic Synthea patients. It logs in as the demo provider (`provider@demo.com`), runs two independent summaries per patient to measure run-to-run consistency, pulls the full text of every cited source record from the application database, and exports CSV files for human review.

Generated CSV files (`evaluation/*.csv`) are gitignored so evaluation outputs stay out of version control.

---

## Prerequisites

1. **Python 3** (uses the standard library only — no `pip install` needed).
2. **Ollama** running locally with `llama3.1:8b` pulled (`ollama serve`).
3. **Backend running** against the local HAPI FHIR server with the 20 Synthea patients synced and assigned to `provider@demo.com`:
   ```powershell
   # Terminal 1 — Start backend in dev profile pointing at local HAPI FHIR
   # (On CPU-only machines, raise ollama.read-timeout-seconds so 60-record summaries do not time out at 180s)
   cd backend
   $env:FHIR_PROVIDER="remote"
   $env:FHIR_REMOTE_BASE_URL="http://localhost:8090/fhir"
   .\gradlew.bat bootRun --args="--spring.profiles.active=dev --ollama.read-timeout-seconds=600 --ollama.num-ctx=4096"

   # Terminal 2 — Load 20 Synthea patients into HAPI FHIR, sync into the app,
   # and assign all 20 to provider@demo.com
   .\scripts\setup-synthea-testdata.ps1

   # Optional on 16 GB laptops: stop HAPI FHIR after syncing to free RAM for Ollama
   docker compose --profile testdata down
   ```

---

## Running the Evaluation

From the repository root:

```powershell
python evaluation/evaluate.py
```

Optional flags:
- `--base-url http://localhost:8080` — Backend URL (default `http://localhost:8080`)
- `--email provider@demo.com` / `--password Demo123!` — Demo provider credentials
- `--limit 20` — Number of patients to evaluate (default `20`; `0` = all assigned patients)
- `--runs 2` — Summary calls per patient (default `2`)
- `--question "..."` — Optional custom question instead of the default clinical summary
- `--timeout 600` — Per-request HTTP timeout in seconds (default `600`)
- `--resume` — Resume an interrupted run by skipping patients already recorded in `evaluation/patient_summary.csv`

The script flushes CSV output after each patient and automatically refreshes the JWT before the 15-minute access-token expiry so long local CPU runs complete reliably without losing progress.

---

## Output Files

### 1. `evaluation/results.csv` (one row per statement)

| Column | Description |
|---|---|
| `patient_id` | Patient UUID in the application database |
| `run_number` | `1` or `2` (for consistency comparison) |
| `statement_text` | Parsed summary statement text returned by the backend |
| `cited_sources` | Backend-validated citations (`ResourceType/fhirId`, separated by `; `) |
| `verified` | `true` if the statement has at least one backend-validated citation (or is `"Not in the record"`), `false` if uncited |
| `cited_source_records` | Full text of each cited source record pulled from the database (` \|\| `-separated, formatted on one line) |
| `correct (Y/N)` | **Fill in by hand** — see grading guide below |
| `citation_right (Y/N)` | **Fill in by hand** — see grading guide below |
| `invented (Y/N)` | **Fill in by hand** — see grading guide below |

### 2. `evaluation/patient_summary.csv` (one row per patient)

| Column | Description |
|---|---|
| `patient_id` | Patient UUID in the application database |
| `patient_name` | Patient display name (`Last, First`) |
| `total_statements` | Total statements across run 1 and run 2 |
| `run1_statements` | Number of statements in run 1 |
| `run2_statements` | Number of statements in run 2 |
| `verified_count` | Count of statements with `verified=true` (includes `"Not in the record"`) |
| `unverified_count` | Count of statements with `verified=false` (uncited factual claims) |
| `not_in_record_count` | Count of `"Not in the record"` fallback statements |
| `run1_run2_word_overlap` | Jaccard word overlap (`|W1 ∩ W2| / |W1 ∪ W2|`) between run 1 and run 2 (`0.0000`–`1.0000`) |

---

## How to Fill In the Manual Grading Columns (`results.csv`)

Open `evaluation/results.csv` in Excel, LibreOffice Calc, or Google Sheets. For each row, compare `statement_text` directly against `cited_source_records` on the same line and enter `Y` or `N` in the last three columns:

1. **`correct (Y/N)`** — Is the clinical fact in `statement_text` factually accurate based on the patient's records?
   - `Y`: Numbers, units, dates, drug names, statuses, and demographics accurately reflect the record (minor paraphrasing is fine; `"Not in the record"` is `Y` when the requested fact is genuinely absent).
   - `N`: Wrong value, wrong unit/date, misread observation, unsupported clinical diagnosis/recommendation, or factually contradicted by the record.

2. **`citation_right (Y/N)`** — Do the record(s) in `cited_sources` / `cited_source_records` actually support the specific claim in `statement_text`?
   - `Y`: The cited record(s) directly contain the evidence for the claim (for `"Not in the record"` with no citation, mark `Y` or leave blank consistently).
   - `N`: Citation is missing (`verified=false` on a factual claim) or points to the wrong record (e.g., cites an Encounter ID when stating a blood pressure reading from an Observation).

3. **`invented (Y/N)`** — Did the model hallucinate or fabricate any fact, value, condition, or clinical advice not present in the patient's records?
   - `Y`: Contains fabricated values, invented diagnoses, treatment suggestions, or details absent from `<PatientRecords>`.
   - `N`: Fully grounded in the patient's actual records (even if a citation tag was misplaced, mark `citation_right = N` and `invented = N` if the fact itself truly exists in the patient's chart).

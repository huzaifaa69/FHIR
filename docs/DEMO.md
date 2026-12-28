# Mentor Presentation Walkthrough (10 Minutes)

This guide walks through a 10-minute live demonstration of the **FHIR Patient Insights Platform** on a laptop using 100% synthetic Hyderabad OPD patient data (`fhir.provider=mock`) and local Ollama (`llama3.1:8b`). No Docker or external FHIR server is required.

---

## Before the Presentation (2–5 Minutes Prior)

1. From the repository root, launch the demo stack and prewarm AI summaries:
   ```powershell
   .\scripts\start-demo.ps1
   ```
   > **Tip:** If you have 5–10 minutes before the mentor arrives and want every patient's AI summary pre-cached before you click, pass `-WaitForPrewarm`:
   > ```powershell
   > .\scripts\start-demo.ps1 -WaitForPrewarm
   > ```
2. Open **http://localhost:5173** in your browser.
3. Confirm the amber top banner reads:
   > **Demo with synthetic patients - not real patient data**
   (This banner is driven by `/actuator/info` and is automatically hidden in the `prod` profile.)

### Demo Credentials (Password for All: `Demo123!`)

| Account | Role | Scope |
|---|---|---|
| `provider@demo.com` | `PROVIDER` | All 8 synthetic OPD patients (`opd-patient-1`–`opd-patient-8`) + `mock-patient-1`, `mock-patient-2` |
| `staff@demo.com` | `STAFF` | Only `opd-patient-1`–`opd-patient-4` + `mock-patient-1` (`403` on `opd-patient-5`–`8`) |
| `user@demo.com` | `USER` | No clinical access (`403` on all patient/clinical/AI routes) |
| `admin@demo.com` | `ADMIN` | All patients + user-to-patient assignment, bulk sync, and AI cache prewarming |

---

## Minute-by-Minute Walkthrough

### Minutes 0:00 – 1:30 | Login as Provider & Patient List Overview
1. Sign in as **`provider@demo.com`** / **`Demo123!`**.
2. Point out the top synthetic-data banner, the signed-in clinician role badge (`PROVIDER`), and the **Patients** table:
   - Default alphabetical sorting by name, with clickable sort headers (`Patient ID`, `Name`, `Age / Sex`).
   - **Allergies** column showing allergy counts with red badges where high-criticality allergies exist.
   - **Last Visit** column showing the latest recorded visit date.
3. Type **`Kulkarni`** into the search box to show live server-side search, then clear the search.

---

### Minutes 1:30 – 4:30 | `opd-patient-1` — Kulkarni, Rameshwar (Chronic OPD, Allergies, Trends & Patient Snapshot / Clinical Q&A)
1. Click **`Kulkarni, Rameshwar`** (`opd-patient-1`).
2. **Header & Allergy Banner**:
   - Point out the top header with **Name**, **Age / DOB**, **Sex**, and **Patient ID** (`opd-patient-1`).
   - Right underneath, highlight the red **Allergies** banner with the high-criticality **Penicillin (high)** chip and recorded reaction (`Generalized skin rash and hives`).
3. **Summary Tab (default tab)**:
   - **Patient snapshot** loads immediately with zero LLM wait (100% code-generated from synced database records):
     - One-line intro at top (`58-year-old male with Type 2 diabetes mellitus and Essential hypertension`) with `Patient` and `Condition` citation chips.
     - Allergies, active conditions, all active medications with verbatim Indian OPD dosages (`1-0-1 after food`, `OD`, `0-0-1 at night`), total visit count (`Visits: 5 in total, most recent on ...` with `Encounter` + `System count` chips), and the **Latest results** sub-group with real `Observation` chips.
   - Right below, show **"Ask the AI about this patient"** with the 4 clickable example questions:
     - Click **`What is the latest HbA1c and earlier values?`**, **`Does the patient have any drug allergies?`**, **`Which medicines is the patient on?`**, or **`When was the last visit?`** — all four are answered immediately from the database (`Looked up from the records` with *"Looked up directly from the records. Verify against the source records."* and exact FHIR source chips, without the `"AI-generated summary"` banner), scope note (*"Answers use the most recent records plus all readings of any test named in the question."*), and **Mark Accurate** / **Mark Inaccurate** buttons.
     - Type **`Is he on metformin?`** → instant `Yes: Metformin 500 mg Oral Tablet 1-0-1 after food` (`Looked up from the records`); type **`does he take aspirin?`** → `Aspirin is not listed among the active medications. Active medications: ...` with all 3 active medicines; type **`Does he take any blood thinners?`** → full active medication list + *"The record lists these medications; the app cannot determine drug classes, please check against the list."*
     - Type an open-ended question such as **`Summarize the patient's clinical progress`** to demonstrate local Ollama async Q&A (`Written by the AI (check the sources)` with the `"AI-generated summary"` banner), live elapsed timer, citation chips, and clinician verification buttons. Click **Mark Accurate** to show pilot feedback persistence.
4. **Vitals and Labs Tab**:
   - Show the zero-dependency inline SVG **trend line charts** for **Hemoglobin A1c** (`8.6 %` → `7.2 %`), **Blood pressure** (dual systolic/diastolic lines: `148/92 mmHg` → `130/82 mmHg`), **Fasting blood glucose (FBS)**, and **Postprandial blood glucose (PPBS)**.
   - Emphasize that values and units are shown **verbatim** as recorded, with **no automated normal/abnormal color-coding or labels**.
5. **Medications, Conditions, Visits & Appointments Tabs**:
   - Open **Medications** and highlight verbatim Indian OPD dosage notation preserved untouched: `1-0-1 after food`, `OD`, and `0-0-1 at night`.
   - Briefly show **Conditions** (Type 2 diabetes mellitus, Essential hypertension), **Visits** (5 `Ambulatory (outpatient visit)` visits), and **Appointments** (past fulfilled + upcoming booked).

---

### Minutes 4:30 – 6:00 | `opd-patient-6` — Chintala, Ananya (Sparse Data & `"Not in the record"`)
1. Go back to **Patients** and open **`Chintala, Ananya`** (`opd-patient-6`).
2. Show that **Patient snapshot** loads instantly (`37-year-old female, no active conditions recorded`, `No allergy information recorded`, `No active medications recorded`, 1 visit, 3 basic vitals).
3. In **"Ask the AI about this patient"**, click **`What is the latest HbA1c and earlier values?`** (or type `What is her HbA1c?`):
   - Returns exact **`Not in the record`** immediately (`Looked up from the records`) without guessing.
   - Type **`Is she taking Warfarin?`** to show the safe absent-medication wording (`Warfarin is not listed among the active medications. Active medications: None recorded`).

---

### Minutes 6:00 – 7:00 | `opd-patient-2` — Nallamothu, Kavitha (Zero Allergies Safety Wording & TSH Trend)
1. Return to **Patients** and open **`Nallamothu, Kavitha`** (`opd-patient-2`).
2. Highlight the **Allergies** banner and **Patient snapshot**:
   - Displays **`No allergy information recorded`** — intentionally **never** claiming *"No known allergies"* when no allergy resource exists in FHIR.
   - Click **`Does the patient have any drug allergies?`** in **"Ask the AI about this patient"** to show the instant verified `"No allergy information recorded"` response.
3. Click **Vitals and Labs** to show her **TSH** trend (`9.4 mIU/L` → `5.8 mIU/L` → `3.1 mIU/L`), and **Medications** to show `Levothyroxine 50 mcg Oral Tablet` (`once daily on empty stomach`).

---

### Minutes 7:00 – 8:30 | Access Control: `staff@demo.com` (403 IDOR Protection) & `user@demo.com` (No Access)
1. Before signing out as provider, open **`Bollam, Venkateshwarlu`** (`opd-patient-5`) and **copy the browser URL** (e.g., `http://localhost:5173/patients/<uuid>`). *(Note his Creatinine/eGFR trends while there!)*
2. Click **Sign Out** and sign in as **`staff@demo.com`** / **`Demo123!`**.
   - Show that the patient list is strictly scoped to only **5 assigned patients** (`opd-patient-1`–`4` + `mock-patient-1`); `Bollam, Venkateshwarlu` does not appear even if searched.
   - Paste the copied URL for `opd-patient-5` into the address bar and press Enter:
   - Point out the **`Access Denied (403)`** page with zero patient data leaked in the UI or API response.
3. Click **Sign Out** and sign in as **`user@demo.com`** / **`Demo123!`** (the default role for newly registered accounts):
   - Point out the **`Clinical Access Restricted`** banner — `USER` accounts cannot list or inspect any patient records until upgraded and assigned by an administrator.

---

### Minutes 8:30 – 10:00 | Admin Assigns a Patient Live (`admin@demo.com`)
1. Click **Sign Out** and sign in as **`admin@demo.com`** / **`Demo123!`**.
2. Notice the `ADMIN` badge, full access to all patients, and the **Assign User** action icon (`UserPlus`) in the **Patients** table (and inside each patient's header).
3. Find **`Bollam, Venkateshwarlu`** (`opd-patient-5`), click the **Assign** icon, select **`Casey Morgan (staff@demo.com) — STAFF`**, and click **Assign**.
   - *(Alternative via Swagger UI at `http://localhost:8080/swagger-ui.html`: `POST /api/admin/users/{userId}/patients/{patientId}`.)*
4. Sign out and sign back in as **`staff@demo.com`** / **`Demo123!`**:
   - **`Bollam, Venkateshwarlu`** (`opd-patient-5`) now appears in Casey's patient list and opens cleanly with full clinical tabs and AI summary access.

### After the Demo
Stop both backend and frontend processes cleanly:
```powershell
.\scripts\stop-demo.ps1
```

---

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `Ollama is not reachable at http://localhost:11434` | Ollama desktop app or daemon is stopped | Start the Ollama app or run `ollama serve`, then re-run `.\scripts\start-demo.ps1`. |
| `Required Ollama model 'llama3.1:8b' is not pulled` | Model weights not downloaded yet | Run `ollama pull llama3.1:8b` (~4.9 GB), then re-run `.\scripts\start-demo.ps1`. |
| `Port 8080 is already in use` or `Port 5173 is already in use` | A previous server is still running | Run `.\scripts\stop-demo.ps1`, or stop the conflicting process occupying that port. |
| AI summary says `Generating summary...` for 1–3 minutes | Local CPU inference for `llama3.1:8b` is running | Wait for polling to complete (you can navigate to other tabs/patients while it runs), or prewarm ahead of time with `.\scripts\start-demo.ps1 -WaitForPrewarm`. |
| AI summary shows `AI service is currently unavailable` (HTTP 503) | Ollama stopped after backend startup | Restart Ollama (`ollama serve`) and click **Generate Summary** or **Regenerate** again. Normal clinical tabs remain unaffected. |
| Demo banner is missing | Backend was started with `prod` profile or `/actuator/info` is unreachable | Confirm `http://localhost:8080/actuator/info` shows `"demoMode": true` and restart via `.\scripts\start-demo.ps1`. |
| Need a clean reset of in-memory H2 demo data & assignments | `dev` profile uses in-memory H2 | Run `.\scripts\stop-demo.ps1` followed by `.\scripts\start-demo.ps1 -SkipBuild` to restart with fresh seeded data. |

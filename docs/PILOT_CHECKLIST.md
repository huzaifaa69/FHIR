# Supervised Clinic Pilot Checklist (Single-Machine Deployment)

This runbook prepares a dedicated clinic computer to run the **FHIR Patient Insights Platform** safely inside the clinic's local network (LAN) during a supervised pilot. All clinical records and AI inference stay strictly on the clinic computer — **no patient data is sent to external cloud LLM APIs**.

> **Important Notice:** This platform is a supervised pilot prototype and is **not** certified for HIPAA, ONC, ABDM/DISHA, or unsupervised clinical decision-making. Every AI summary must be verified against the original chart records.

---

## 1. Windows Account Setup (Do This First)

1. **Create two separate Windows accounts** on the clinic computer:
   - **Clinic Administrator (`ClinicAdmin`)** — local Administrator used only for installation, updates, backups, and emergency recovery. Protected by a strong 14+ character passphrase.
   - **Clinic Workstation (`ClinicStaff`)** — **Standard User** (non-administrator) used for day-to-day browser operation.
2. **Disable auto-login and Guest accounts** (`Settings -> Accounts`).
3. **Configure automatic screen lock (≤ 5 minutes)** via `Settings -> Personalization -> Lock screen -> Screen timeout` and enable *Require sign-in after wake*.
4. **Lock down Windows Defender Firewall**:
   - Keep Windows Defender Antivirus and automatic security updates enabled.
   - Allow inbound TCP **80** and **443** **only** from the clinic's private LAN subnet (or keep localhost-only if clinicians use the app directly on this machine). Never expose ports 80, 443, 5432, 8080, or 11434 to the public internet.
5. **Confirm PostgreSQL and Backend are not exposed**: `docker-compose.prod.yml` binds **only** ports `80` and `443` (Nginx TLS proxy). PostgreSQL (`5432`) and Spring Boot (`8080`) stay strictly inside the private Docker network.

---

## 2. Full-Disk Encryption (BitLocker)

1. Open **Manage BitLocker** (requires Windows 11 Pro / Enterprise with TPM 2.0) as `ClinicAdmin`.
2. Turn on **BitLocker** for the OS drive (`C:`) and any data drive (`D:`) hosting Docker volumes, `.env`, `certs/`, or `backups/`.
3. Choose **Encrypt entire drive** if the machine was previously used.
4. Print or save the **48-digit BitLocker Recovery Key** into the clinic's locked physical safe (never store it on the same PC or in an unencrypted USB stick).
5. Verify protection status from an elevated PowerShell prompt:
   ```powershell
   manage-bde -status
   ```
   Confirm `Conversion Status: Fully Encrypted` and `Protection Status: Protection On`.

---

## 3. Install & Launch Steps for the Clinic Computer

### 3.1 Install Prerequisites
1. **Docker Desktop for Windows** (WSL 2 backend; configure to start automatically on login if the clinic PC reboots overnight).
2. **Git for Windows** (provides `git` and `openssl.exe` for TLS certificate generation).
3. **Ollama** (https://ollama.com) with the local model pulled once:
   ```powershell
   ollama pull llama3.1:8b
   ```

### 3.2 Clone & Configure Secrets (`.env`)
```powershell
git clone https://github.com/huzaifaa69/FHIR.git C:\ClinicPilot\fhir-patient-insights
cd C:\ClinicPilot\fhir-patient-insights
Copy-Item .env.example .env
```
Open `.env` (gitignored) and replace **every** placeholder with strong unique values:
- `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD` (at least 20 random characters)
- `JWT_SECRET` (at least 32 random characters; generate with PowerShell):
  ```powershell
  [Convert]::ToBase64String((1..48 | ForEach-Object { Get-Random -Maximum 256 }))
  ```
- `APP_COOKIE_SECURE=true`, `APP_COOKIE_SAME_SITE=Strict`, `APP_IDLE_TIMEOUT_MINUTES=15`
- `PILOT_REQUIRE_CONSENT=true`
- `FHIR_PROVIDER=remote`, `FHIR_REMOTE_BASE_URL=<clinic-fhir-url>`, `FHIR_REMOTE_TOKEN=<bearer-token>`
- `OLLAMA_BASE_URL=http://host.docker.internal:11434`, `OLLAMA_MODEL=llama3.1:8b`

Restrict NTFS permissions on `.env` to `ClinicAdmin` only:
```powershell
icacls .env /inheritance:r /grant:r "$($env:USERNAME):(R,W)"
```

### 3.3 Generate & Trust the Clinic LAN HTTPS Certificate
```powershell
.\scripts\make-selfsigned-cert.ps1
```
This writes `certs\server.crt` and `certs\server.key` (gitignored) with SANs for `localhost`, the computer hostname, and the clinic LAN IP. Restrict private key ACLs and trust the certificate on clinic browsers (run PowerShell as Administrator):
```powershell
icacls certs\server.key /inheritance:r /grant:r "$($env:USERNAME):(R,W)"
Import-Certificate -FilePath .\certs\server.crt -CertStoreLocation Cert:\LocalMachine\Root
```

### 3.4 Start the Production Stack
```powershell
docker compose -f docker-compose.prod.yml --env-file .env up -d --build
```
Wait until all three containers report `(healthy)`:
```powershell
docker compose -f docker-compose.prod.yml ps
```
Verify HTTP redirects to HTTPS (`301`) and security headers are present:
- Open `https://localhost` (or `https://<clinic-pc-ip>`).
- Confirm **no** demo banner is displayed (production profile hides it automatically) and `/swagger-ui.html` returns `404` (disabled in `prod`).

### 3.5 Bootstrap the First `ADMIN` Account (One-Time Only)
No default accounts exist in the `prod` profile. Run the one-time bootstrap script once:
```powershell
.\scripts\bootstrap-admin.ps1
```
Enter the clinic administrator's email and a strong password (minimum 12 characters).
- If run a second time, the command **refuses to execute** because an `ADMIN` already exists.
- Sign in as the new `ADMIN` to create or promote clinician (`PROVIDER`) and reception/nursing (`STAFF`) accounts and assign patients.

---

## 4. Backups, Backup Folder Encryption & Restore Drills

### 4.1 Encrypting the Backup Folder
Always store database backups inside an encrypted location — **never** on an unencrypted drive or personal cloud sync folder:
- **Option A (Recommended — Encrypted External Drive):** Dedicate an external USB SSD encrypted with **BitLocker To Go** (`Manage BitLocker -> Turn on BitLocker` on the USB drive, e.g. `E:\ClinicBackups`), and pass `-BackupDir "E:\ClinicBackups"` to `scripts\backup.ps1`.
- **Option B (Windows EFS on BitLocker System Drive):** Lock NTFS permissions and enable Encrypting File System (EFS) on the local `backups\` folder as `ClinicAdmin`:
  ```powershell
  New-Item -ItemType Directory -Force -Path C:\ClinicPilot\fhir-patient-insights\backups | Out-Null
  icacls C:\ClinicPilot\fhir-patient-insights\backups /inheritance:r /grant:r "$($env:USERNAME):(OI)(CI)F"
  cipher /e C:\ClinicPilot\fhir-patient-insights\backups
  ```
  *(Export the EFS recovery certificate via `certmgr.msc` and store it with the BitLocker recovery key.)*
- **Option C (Archive Encryption for Off-Site Copies):** Before moving any `.sql.gz` file off the clinic PC, wrap it in an AES-256 encrypted archive (e.g., `7z a -t7z -mhe=on -p backup.7z fhir-backup-*.sql.gz`).

### 4.2 Running Backups (Manual & Scheduled)
Manual compressed backup (keeps the last 14 backups by default):
```powershell
.\scripts\backup.ps1 -BackupDir "E:\ClinicBackups" -KeepLast 14
```
Schedule a nightly 9:00 PM backup via Windows Task Scheduler (run as `ClinicAdmin`):
```powershell
$action = New-ScheduledTaskAction -Execute "powershell.exe" `
  -Argument "-NoProfile -ExecutionPolicy Bypass -File C:\ClinicPilot\fhir-patient-insights\scripts\backup.ps1 -BackupDir E:\ClinicBackups -KeepLast 14"
$trigger = New-ScheduledTaskTrigger -Daily -At 9:00PM
Register-ScheduledTask -TaskName "FHIR-Pilot-Nightly-Backup" -Action $action -Trigger $trigger -RunLevel Highest
```

### 4.3 Testing & Performing Restores
- Run the automated disposable-container backup/restore self-test at install time and monthly:
  ```powershell
  .\scripts\test-backup-restore.ps1
  ```
- To restore a backup onto the clinic database (prompts you to type `RESTORE` to confirm):
  ```powershell
  .\scripts\restore.ps1 -BackupFile "E:\ClinicBackups\fhir-backup-YYYYMMDD-HHMMSS.sql.gz"
  ```

---

## 5. Pilot Governance: Consent, Audit & Individual Deletion

- **Consent Gate (`PILOT_REQUIRE_CONSENT=true`):** Patient detail charts, clinical tabs, and AI summaries refuse to open (`403 CONSENT_REQUIRED`) until staff record documented patient consent via the **Record Consent** dialog (`PUT /api/patients/{id}/consent`).
- **Access Audit Trail:** Every patient chart open, consent denial, consent update, and deletion is logged (metadata only — user email, patient UUID, action, outcome, timestamp; zero clinical text) in `patient_access_audit_logs`. Admins can review via `GET /api/admin/audit/patient-access`.
- **Deleting a Single Patient (Withdrawal / Request):** Sign in as `ADMIN`, open the patient chart, click **Delete Patient**, and type `DELETE` (or call `DELETE /api/admin/patients/{patientId}`). This permanently erases the patient and all clinical records, AI summary cache, feedback, consent, assignments, and AI audit logs, leaving only one non-PHI `DELETE_PATIENT` timestamp row.

---

## 6. Stopping & Deleting All Data at the End of the Pilot

Execute these steps as `ClinicAdmin` when the pilot concludes and all data must be permanently destroyed:

1. **Stop containers AND permanently delete Docker database volumes:**
   ```powershell
   cd C:\ClinicPilot\fhir-patient-insights
   docker compose -f docker-compose.prod.yml --env-file .env down -v --remove-orphans
   ```
2. **Verify no PostgreSQL Docker volumes remain:**
   ```powershell
   docker volume ls | Select-String "fhir|postgres"
   ```
   *(Output must be empty; if any pilot volume remains, remove it with `docker volume rm <name>`.)*
3. **Delete local secrets, TLS private keys, and backup files:**
   ```powershell
   Remove-Item -Recurse -Force .\backups, .\certs, .\.env -ErrorAction SilentlyContinue
   ```
   Also delete all `fhir-backup-*.sql.gz` files from any external encrypted backup drive (`E:\ClinicBackups`) and empty the Windows Recycle Bin.
4. **Overwrite free disk space (optional extra assurance on HDDs/SSDs):**
   ```powershell
   cipher /w:C:\ClinicPilot
   ```
5. **Remove the scheduled backup task and self-signed certificate from Windows Trust Store:**
   ```powershell
   Unregister-ScheduledTask -TaskName "FHIR-Pilot-Nightly-Backup" -Confirm:$false -ErrorAction SilentlyContinue
   Get-ChildItem Cert:\LocalMachine\Root | Where-Object { $_.Subject -like "*Clinic Pilot (Local LAN)*" } | Remove-Item
   ```
6. **Confirm Ollama contains no patient data:** Ollama model weights (`llama3.1:8b`) are read-only static files and do not retain patient records across sessions. Uninstall Ollama or run `ollama rm llama3.1:8b` if no longer needed.

---

## 7. One-Page Clinic Staff Briefing (Print & Post at Workstation)

### Patient Insights Pilot — Rules for Clinic Staff

1. **Use Your Own Login Only:** Never share your email or password with another doctor, nurse, or receptionist. Every patient chart view is logged under your account.
2. **Lock & Sign Out:** Click **Sign Out** when leaving the desk. The app automatically signs you out after **15 minutes of inactivity**, and Windows locks the screen after 5 minutes.
3. **Obtain Patient Consent First:** Before opening a patient's chart or generating an AI summary in the pilot, confirm documented patient consent and record it in the **Record Consent** prompt. If a patient declines or withdraws consent, inform the Clinic Administrator immediately so their pilot record can be deleted.
4. **Verify Every AI Summary:** AI summaries are **reading aids only** — they do **not** diagnose conditions or recommend treatments. Always check the citation chips and original tabs (Allergies, Conditions, Medications, Vitals & Labs) before making any clinical decision.
   - Pay special attention to any item marked **Unverified**.
   - **"No allergy information recorded"** means allergies are missing from the record — it does **not** mean the patient has no allergies. Always ask the patient.
   - Use **Mark Accurate** / **Mark Inaccurate** to help evaluate summary quality during the pilot.
5. **Only Assigned Patients:** You will only see patients assigned to you. Attempting to open another clinician's patient shows an Access Denied (`403`) message. Ask the Clinic Administrator if an assignment needs to be updated.
6. **Keep Patient Data Inside the Clinic:** Never take phone photos of the screen, paste clinical text into external websites or ChatGPT/WhatsApp, or copy files onto personal USB drives.
7. **Report Problems Immediately:** If you notice an incorrect medication dosage, wrong allergy, unexpected error, or missing patient, stop relying on the summary and notify the Clinic Administrator right away.

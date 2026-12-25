# Synthetic Hyderabad OPD Demo Dataset (`opd-patient-1` – `opd-patient-8`)

All patients listed below are **100% fictional, synthetic FHIR R4 demo records** stored under `backend/src/main/resources/mock-fhir/opd-patient-1.json` through `opd-patient-8.json`.

- **Synthetic markers:** Every `Patient` carries `identifier.system = "synthetic-demo"` (`SYNTH-OPD-001` – `SYNTH-OPD-008`). No phone numbers, street addresses, Aadhaar/ABHA numbers, or real patient data exist anywhere in these files.
- **No HAPI FHIR or Docker required:** Loaded automatically by `MockFhirProviderAdapter` (`fhir.provider=mock`, the default) and synced with full clinical records at startup by `DemoDataSeeder` in `dev` and `demo` profiles only (never in `prod`).
- **Date window:** All clinical events fall between **January 2025 and December 2026** (including one past fulfilled appointment and one upcoming booked appointment).

---

## Demo Accounts & Patient Assignments (`dev` / `demo` profile, password `Demo123!`)

| Account | Role | Assigned OPD Demo Patients | Also Assigned Legacy Mock Patients |
|---|---|---|---|
| `admin@demo.com` | `ADMIN` | All 8 (`opd-patient-1` – `opd-patient-8`) | All 3 (`mock-patient-1` – `mock-patient-3`) |
| `provider@demo.com` | `PROVIDER` | All 8 (`opd-patient-1` – `opd-patient-8`) | `mock-patient-1`, `mock-patient-2` |
| `staff@demo.com` | `STAFF` | First 4 (`opd-patient-1` – `opd-patient-4`); gets `403` on `5–8` | `mock-patient-1` |
| `user@demo.com` | `USER` | None (`403` on all clinical endpoints) | None |

---

## Patient Profiles & Test Scenarios

| FHIR ID | Fictional Patient | Age / Sex | Conditions | Allergies | Encounters | Observations | Medications | Appointments | What It Tests / Demonstrates |
|---|---|---|---|---|---|---|---|---|---|
| `opd-patient-1` | Kulkarni, Rameshwar | 58 / Male | 2 active (Type 2 diabetes mellitus, Essential hypertension) | 1 active (**Penicillin**, criticality `high`, hives/rash) | 5 AMB (12 mo) | 19 (4 HbA1c: 8.6→7.2%, FBS/PPBS, 3 BP, lipid profile, weight, pulse) | 3 active: Metformin 500 mg `"1-0-1 after food"`, Telmisartan 40 mg `"OD"`, Atorvastatin 10 mg `"0-0-1 at night"` | 2 (1 past, 1 future) | Typical chronic-care Hyderabad OPD visit, lab trends, verbatim Indian dosage schedules, high-criticality allergy banner & AI allergy-first ordering |
| `opd-patient-2` | Nallamothu, Kavitha | 45 / Female | 1 active (Primary hypothyroidism) | **0** | 3 AMB | 8 (3 TSH: 9.4→5.8→3.1 mIU/L, weight, BP, pulse, Hb) | 1 active: Levothyroxine 50 mcg `"once daily on empty stomach"` | 2 (1 past, 1 future) | **Zero allergy records** — verifies top banner and AI summary state `"No allergy information recorded"` and never `"No known allergies"` |
| `opd-patient-3` | Vemulapalli, Srinivasulu | 52 / Male | 2 active (Essential hypertension, Dyslipidemia) | 1 active (**Sulfa drug**, criticality `low`, rash) | 3 AMB | 10 (3 BP, full lipid profile, FBS, pulse, weight) | 2 active: Amlodipine 5 mg `"OD"`, Rosuvastatin 10 mg `"0-0-1 at night"` | 2 (1 past, 1 future) | Hypertension + lipid management with moderate drug rash allergy |
| `opd-patient-4` | Siddiqui, Farhana | 35 / Female | 1 active (Bronchial asthma) | 1 active (**House dust mites**, criticality `low`, wheezing/nasal congestion) | 4 AMB (seasonal monsoon/winter) | 9 (3 SpO2, 3 PEFR: 320→410 L/min, pulse, BP, WBC) | 2 active: Salbutamol 100 mcg Inhaler `"SOS"`, Montelukast 10 mg `"0-0-1"` | 2 (1 past, 1 future) | Seasonal OPD asthma follow-up with verbatim `"SOS"` and `"0-0-1"` dosage text |
| `opd-patient-5` | Bollam, Venkateshwarlu | 65 / Male | 3 active (CKD stage 3, Type 2 diabetes mellitus, Essential hypertension) | 1 active (**Ibuprofen / NSAIDs**, criticality `high`) | 4 AMB | 14 (4 Creatinine: 1.55→1.82 mg/dL, 4 eGFR: 48→39, 2 Hb: 11.2→10.8 g/dL, HbA1c, FBS, BP, weight) | 6 active (Linagliptin `"OD"`, Glimepiride `"1-0-0 before breakfast"`, Telmisartan `"OD"`, Amlodipine `"0-0-1"`, Atorvastatin `"0-0-1 at night"`, Sodium Bicarbonate `"1-0-1 after food"`) | 2 (1 past, 1 future) | Multi-morbidity CKD + diabetes renal trend tracking and NSAID high-criticality allergy alert |
| `opd-patient-6` | Chintala, Ananya | 37 / Female | 0 | **0** | 1 AMB | **3** (`< 5`: BP, pulse, weight) | 0 | 2 (1 past, 1 future) | New patient with sparse vitals only — tests `"Not in the record"` fallback for unrecorded labs/medications and `"No allergy information recorded"` |
| `opd-patient-7` | Gaddam, Narasimha | 62 / Male | 2 active (Type 2 diabetes mellitus, Essential hypertension) | 1 active (**Aspirin**, criticality `low`, gastric upset) | **26** AMB (`> 25`) | **42** (`> 30`: 12 BP, 12 pulse, 4 HbA1c/FBS/PPBS, SpO2, weight, lipids, Hb, creatinine) | 3 active (Metformin `"1-0-1 after food"`, Telmisartan `"OD"`, Atorvastatin 20 mg `"0-0-1 at night"`) | 2 (1 past, 1 future) | Heavy longitudinal chart — tests `ai.max-records-per-type=20` cap and deterministic `[RECORD COUNTS]` (`20 of 26` encounters, `20 of 42` observations) |
| `opd-patient-8` | Subramanian, Lakshmi | 72 / Female | 3 total (**2 active**: Hypertension, Osteoarthritis of knee; **1 resolved**: Community-acquired pneumonia) | **3 active** (**Penicillin** `high`/severe anaphylaxis, **Sulfamethoxazole** `low`/mild rash, **Diclofenac** `low`/moderate urticaria) | 4 AMB | 10 (2 BP, pulse, SpO2, weight, FBS, Hb, platelets, creatinine, TSH) | **7 active** (Telmisartan `"OD"`, Amlodipine `"0-0-1"`, Atorvastatin `"0-0-1 at night"`, Calcium + Vit D3 `"0-1-0 after lunch"`, Pantoprazole `"1-0-0 before breakfast"`, Paracetamol `"SOS"`, Vitamin B12 `"OD"`) | 2 (1 past, 1 future) | Geriatric polypharmacy, multiple allergies with high-criticality banner escalation, and active-only vs resolved condition filtering in AI context |

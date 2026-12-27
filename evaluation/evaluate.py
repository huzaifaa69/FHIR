#!/usr/bin/env python3
"""Evaluate grounded AI clinical summaries across synced synthetic patients.

Logs in as the demo provider (default: provider@demo.com), calls
POST /api/patients/{id}/ai/summary twice per patient, pulls every cited source
record from the app database via the authenticated clinical APIs, reads prompt
size / latency / truncation metrics from ai_audit_logs via
GET /api/patients/{id}/ai/audit-logs/{auditLogId}, and writes:
  - evaluation/results.csv (or --results-file)          (one row per statement + empty manual grading columns)
  - evaluation/patient_summary.csv (or --summary-file)  (one row per patient + run1/run2 overlap & audit metrics)

Uses Python 3 standard library only (no third-party packages required).
"""

from __future__ import annotations

import argparse
import csv
import http.cookiejar
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

NOT_IN_RECORD = "Not in the record"
TOKEN_REFRESH_INTERVAL_SECONDS = 600  # Refresh proactively before 15-min JWT expiry
WORD_RE = re.compile(r"[a-z0-9]+(?:\.[0-9]+)?")

DEFAULT_OPD_QUESTIONS: list[tuple[str, str]] = [
    ("opd-patient-6", "What is her HbA1c?"),
    ("opd-patient-2", "Does she have any drug allergies?"),
    ("opd-patient-7", "What was the latest HbA1c and what were the earlier values?"),
    ("opd-patient-1", "Does he take any blood thinners?"),
]


def clean_one_line(value: Any) -> str:
    if value is None:
        return ""
    return re.sub(r"\s+", " ", str(value)).strip()


def tokenize(texts: list[str]) -> set[str]:
    tokens: set[str] = set()
    for text in texts:
        tokens.update(WORD_RE.findall(text.lower()))
    return tokens


def word_overlap_jaccard(run1_texts: list[str], run2_texts: list[str]) -> float:
    w1 = tokenize(run1_texts)
    w2 = tokenize(run2_texts)
    union = w1 | w2
    if not union:
        return 1.0
    return round(len(w1 & w2) / len(union), 4)


class ApiClient:
    """Minimal stdlib HTTP JSON client using HttpOnly session cookies + CSRF header."""

    def __init__(self, base_url: str, email: str, password: str, timeout: int) -> None:
        self.base_url = base_url.rstrip("/")
        self.email = email
        self.password = password
        self.timeout = timeout
        self.logged_in: bool = False
        self.token_obtained_at: float = 0.0
        self.cookie_jar = http.cookiejar.CookieJar()
        cookie_handler = urllib.request.HTTPCookieProcessor(self.cookie_jar)

        parsed = urllib.parse.urlparse(self.base_url)
        if parsed.hostname in ("localhost", "127.0.0.1", "::1"):
            # Bypass host HTTP_PROXY variables for local loopback calls
            self.opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), cookie_handler)
        else:
            self.opener = urllib.request.build_opener(cookie_handler)

    def _get_csrf_token(self) -> str | None:
        for cookie in self.cookie_jar:
            if cookie.name == "XSRF-TOKEN" and cookie.value:
                return cookie.value
        return None

    def _ensure_csrf_token(self) -> str | None:
        tok = self._get_csrf_token()
        if tok:
            return tok
        req = urllib.request.Request(f"{self.base_url}/api/auth/csrf", headers={"Accept": "application/json"}, method="GET")
        with self.opener.open(req, timeout=15):
            pass
        return self._get_csrf_token()

    def _raw_request(
        self,
        method: str,
        path: str,
        body: dict[str, Any] | None = None,
        auth: bool = True,
        timeout: int | None = None,
    ) -> Any:
        url = f"{self.base_url}{path}"
        headers = {"Accept": "application/json"}
        data: bytes | None = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(body).encode("utf-8")
        if method.upper() in ("POST", "PUT", "PATCH", "DELETE"):
            csrf = self._ensure_csrf_token()
            if csrf:
                headers["X-XSRF-TOKEN"] = csrf

        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        with self.opener.open(req, timeout=timeout or self.timeout) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw.strip() else None

    def login(self) -> dict[str, Any]:
        payload = self._raw_request(
            "POST",
            "/api/auth/login",
            body={"email": self.email, "password": self.password},
            auth=False,
            timeout=30,
        )
        self.logged_in = True
        self.token_obtained_at = time.monotonic()
        return payload

    def ensure_fresh_token(self) -> None:
        if not self.logged_in:
            self.login()
            return
        if (time.monotonic() - self.token_obtained_at) >= TOKEN_REFRESH_INTERVAL_SECONDS:
            self._refresh_or_relogin()

    def _refresh_or_relogin(self) -> None:
        try:
            self._raw_request("POST", "/api/auth/refresh", body={}, auth=False, timeout=30)
            self.logged_in = True
            self.token_obtained_at = time.monotonic()
            return
        except Exception:
            pass
        self.login()

    def request_json(
        self,
        method: str,
        path: str,
        body: dict[str, Any] | None = None,
        timeout: int | None = None,
    ) -> Any:
        self.ensure_fresh_token()
        try:
            return self._raw_request(method, path, body=body, auth=True, timeout=timeout)
        except urllib.error.HTTPError as exc:
            if exc.code == 401:
                self._refresh_or_relogin()
                return self._raw_request(method, path, body=body, auth=True, timeout=timeout)
            detail = exc.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"{method} {path} failed with HTTP {exc.code}: {detail}") from exc


def format_patient_record(p: dict[str, Any]) -> str:
    name = f"{clean_one_line(p.get('firstName'))} {clean_one_line(p.get('lastName'))}".strip()
    return (
        f"Patient/{clean_one_line(p.get('fhirId'))}: "
        f"Name={name} | Gender={clean_one_line(p.get('gender'))} | "
        f"BirthDate={clean_one_line(p.get('birthDate'))} | Active={p.get('active')}"
    )


def format_observation_record(o: dict[str, Any]) -> str:
    val = clean_one_line(o.get("value"))
    unit = clean_one_line(o.get("unit"))
    val_unit = f"{val} {unit}".strip()
    return (
        f"Observation/{clean_one_line(o.get('fhirId'))}: "
        f"{clean_one_line(o.get('codeDisplay'))} "
        f"(code={clean_one_line(o.get('code'))}, category={clean_one_line(o.get('category'))}, "
        f"status={clean_one_line(o.get('status'))}) = {val_unit} | "
        f"Date={clean_one_line(o.get('effectiveTime'))}"
    )


def format_encounter_record(e: dict[str, Any]) -> str:
    return (
        f"Encounter/{clean_one_line(e.get('fhirId'))}: "
        f"Class={clean_one_line(e.get('classCode'))} | "
        f"Status={clean_one_line(e.get('status'))} | "
        f"Start={clean_one_line(e.get('startTime'))} | "
        f"End={clean_one_line(e.get('endTime'))}"
    )


def format_medication_record(m: dict[str, Any]) -> str:
    dosage = clean_one_line(m.get("dosageInstruction"))
    dosage_part = f" | Dosage={dosage}" if dosage else ""
    return (
        f"MedicationRequest/{clean_one_line(m.get('fhirId'))}: "
        f"{clean_one_line(m.get('medicationDisplay'))} "
        f"(code={clean_one_line(m.get('medicationCode'))}, status={clean_one_line(m.get('status'))}, "
        f"intent={clean_one_line(m.get('intent'))}) | "
        f"AuthoredOn={clean_one_line(m.get('authoredOn'))}{dosage_part}"
    )


def format_appointment_record(a: dict[str, Any]) -> str:
    return (
        f"Appointment/{clean_one_line(a.get('fhirId'))}: "
        f"{clean_one_line(a.get('description'))} "
        f"(status={clean_one_line(a.get('status'))}) | "
        f"Start={clean_one_line(a.get('startTime'))} | "
        f"End={clean_one_line(a.get('endTime'))}"
    )


def format_condition_record(c: dict[str, Any]) -> str:
    return (
        f"Condition/{clean_one_line(c.get('fhirId'))}: "
        f"{clean_one_line(c.get('display'))} "
        f"(code={clean_one_line(c.get('code'))}, clinicalStatus={clean_one_line(c.get('clinicalStatus'))}, "
        f"verificationStatus={clean_one_line(c.get('verificationStatus'))}) | "
        f"Onset={clean_one_line(c.get('onsetDate'))} | Recorded={clean_one_line(c.get('recordedDate'))}"
    )


def format_allergy_record(a: dict[str, Any]) -> str:
    return (
        f"AllergyIntolerance/{clean_one_line(a.get('fhirId'))}: "
        f"{clean_one_line(a.get('substanceDisplay'))} "
        f"(code={clean_one_line(a.get('substanceCode'))}, status={clean_one_line(a.get('clinicalStatus'))}, "
        f"criticality={clean_one_line(a.get('criticality'))}) | "
        f"Reaction={clean_one_line(a.get('reactionText'))} | Recorded={clean_one_line(a.get('recordedDate'))}"
    )


def build_source_record_index(client: ApiClient, patient: dict[str, Any]) -> dict[tuple[str, str], str]:
    """Pull all database records for one patient and index them by (type_lower, fhir_id)."""
    pid = patient["id"]
    index: dict[tuple[str, str], str] = {}

    if patient.get("fhirId"):
        index[("patient", str(patient["fhirId"]))] = format_patient_record(patient)

    observations = client.request_json("GET", f"/api/patients/{pid}/clinical/observations") or []
    for obs in observations:
        fid = obs.get("fhirId")
        if fid is not None:
            index[("observation", str(fid))] = format_observation_record(obs)

    encounters = client.request_json("GET", f"/api/patients/{pid}/clinical/encounters") or []
    for enc in encounters:
        fid = enc.get("fhirId")
        if fid is not None:
            index[("encounter", str(fid))] = format_encounter_record(enc)

    medications = client.request_json("GET", f"/api/patients/{pid}/clinical/medications") or []
    for med in medications:
        fid = med.get("fhirId")
        if fid is not None:
            formatted = format_medication_record(med)
            index[("medicationrequest", str(fid))] = formatted
            index[("medication", str(fid))] = formatted

    appointments = client.request_json("GET", f"/api/patients/{pid}/clinical/appointments") or []
    for appt in appointments:
        fid = appt.get("fhirId")
        if fid is not None:
            index[("appointment", str(fid))] = format_appointment_record(appt)

    conditions = client.request_json("GET", f"/api/patients/{pid}/clinical/conditions") or []
    for cond in conditions:
        fid = cond.get("fhirId")
        if fid is not None:
            index[("condition", str(fid))] = format_condition_record(cond)

    allergies = client.request_json("GET", f"/api/patients/{pid}/clinical/allergies") or []
    for alg in allergies:
        fid = alg.get("fhirId")
        if fid is not None:
            index[("allergyintolerance", str(fid))] = format_allergy_record(alg)
            index[("allergy", str(fid))] = format_allergy_record(alg)

    active_conds = sum(
        1 for c in conditions if not c.get("clinicalStatus") or str(c.get("clinicalStatus")).lower() == "active"
    )
    active_algs = sum(
        1 for a in allergies if not a.get("clinicalStatus") or str(a.get("clinicalStatus")).lower() == "active"
    )
    active_meds = sum(
        1 for m in medications if not m.get("status") or str(m.get("status")).lower() == "active"
    )
    index[("system", "RECORD COUNTS")] = (
        f"System/RECORD COUNTS: Encounters={len(encounters)} | Observations={len(observations)} | "
        f"ActiveMedications={active_meds} (total={len(medications)}) | "
        f"ActiveConditions={active_conds} (total={len(conditions)}) | "
        f"ActiveAllergies={active_algs} (total={len(allergies)})"
    )

    return index


def lookup_source_texts(sources: list[dict[str, Any]], record_index: dict[tuple[str, str], str]) -> tuple[str, str]:
    cited_tags: list[str] = []
    record_texts: list[str] = []
    for src in sources or []:
        rtype = clean_one_line(src.get("resourceType"))
        rid = clean_one_line(src.get("resourceId"))
        tag = f"{rtype}/{rid}" if rtype else rid
        cited_tags.append(tag)
        full_text = record_index.get((rtype.lower(), rid))
        if full_text:
            record_texts.append(full_text)
        else:
            record_texts.append(f"[Record not found in DB: {tag}]")
    return "; ".join(cited_tags), " || ".join(record_texts)


def call_summary_with_retry(
    client: ApiClient,
    patient_id: str,
    question: str,
    timeout: int,
    retries: int = 2,
    retry_delay: int = 30,
) -> dict[str, Any]:
    body = {"question": question} if question else {}
    last_err: Exception | None = None
    for attempt in range(retries + 1):
        try:
            return client.request_json(
                "POST",
                f"/api/patients/{patient_id}/ai/summary",
                body=body,
                timeout=timeout,
            )
        except Exception as exc:
            last_err = exc
            if attempt < retries:
                print(
                    f"    WARNING: attempt {attempt + 1}/{retries + 1} failed ({exc}); "
                    f"waiting {retry_delay}s before retry...",
                    flush=True,
                )
                time.sleep(retry_delay)
    assert last_err is not None
    raise last_err


def fetch_audit_metrics(
    client: ApiClient,
    patient_id: str,
    audit_log_id: str | None,
    fallback_elapsed: float,
) -> dict[str, str]:
    """Read duration_seconds, prompt_eval_count, and prompt_truncated from ai_audit_logs."""
    metrics = {
        "duration_seconds": f"{fallback_elapsed:.2f}",
        "prompt_eval_count": "",
        "prompt_truncated": "",
    }
    if not audit_log_id:
        return metrics

    try:
        audit = client.request_json(
            "GET",
            f"/api/patients/{patient_id}/ai/audit-logs/{audit_log_id}",
            timeout=30,
        ) or {}
        if audit.get("durationMs") is not None:
            metrics["duration_seconds"] = f"{float(audit['durationMs']) / 1000.0:.2f}"
        if audit.get("promptEvalCount") is not None:
            metrics["prompt_eval_count"] = str(audit["promptEvalCount"])
        if audit.get("promptTruncated") is not None:
            metrics["prompt_truncated"] = "true" if audit["promptTruncated"] else "false"
    except Exception as exc:
        print(f"    WARNING: failed to read audit log {audit_log_id}: {exc}", flush=True)
    return metrics


def parse_question_specs(spec: str) -> list[tuple[str, str]]:
    if not spec or spec.strip().lower() == "opd":
        return list(DEFAULT_OPD_QUESTIONS)
    items: list[tuple[str, str]] = []
    for part in spec.split(";"):
        part = part.strip()
        if not part:
            continue
        if "::" not in part:
            raise ValueError(f"Invalid question spec '{part}'. Expected 'fhirId::question'.")
        fid, q = part.split("::", 1)
        items.append((fid.strip(), q.strip()))
    return items


def run_custom_questions(
    client: ApiClient,
    raw_patients: list[dict[str, Any]],
    spec: str,
    out_path: Path,
    timeout: int,
    retries: int,
) -> int:
    q_items = parse_question_specs(spec)
    by_fhir_id = {str(p.get("fhirId") or ""): p for p in raw_patients}
    missing = [fid for fid, _ in q_items if fid not in by_fhir_id]
    if missing:
        print(f"ERROR: Requested FHIR patient ID(s) not found: {', '.join(missing)}", file=sys.stderr)
        return 1

    fieldnames = [
        "patient_id",
        "fhir_id",
        "patient_name",
        "question",
        "answer_text",
        "cited_sources",
        "verified",
        "not_in_record",
        "cited_source_records",
        "duration_seconds",
        "prompt_eval_count",
        "prompt_truncated",
    ]
    rows: list[dict[str, Any]] = []
    print(f"Running {len(q_items)} custom clinical questions -> {out_path.name}", flush=True)

    for idx, (fid, question) in enumerate(q_items, start=1):
        patient = by_fhir_id[fid]
        pid = patient["id"]
        pname = f"{clean_one_line(patient.get('lastName'))}, {clean_one_line(patient.get('firstName'))}".strip(", ")
        record_index = build_source_record_index(client, patient)

        print(f"  [{idx}/{len(q_items)}] {fid} ({pname}): {question}", flush=True)
        t0 = time.monotonic()
        resp = call_summary_with_retry(client, pid, question, timeout=timeout, retries=retries)
        elapsed = time.monotonic() - t0
        audit_metrics = fetch_audit_metrics(client, pid, resp.get("auditLogId"), elapsed)

        all_stmts = resp.get("statements") or []
        ai_stmts = [s for s in all_stmts if (clean_one_line(s.get("origin")) or "ai") != "records"]
        if not ai_stmts:
            ai_stmts = [{"text": clean_one_line(resp.get("summary")), "sources": [], "verified": False}]

        texts = [clean_one_line(s.get("text")) for s in ai_stmts if clean_one_line(s.get("text"))]
        combined_answer = " ".join(texts)
        all_sources: list[dict[str, Any]] = []
        seen_src: set[tuple[str, str]] = set()
        for s in ai_stmts:
            for src in s.get("sources") or []:
                key = (clean_one_line(src.get("resourceType")).lower(), clean_one_line(src.get("resourceId")))
                if key not in seen_src:
                    seen_src.add(key)
                    all_sources.append(src)
        cited_str, records_str = lookup_source_texts(all_sources, record_index)
        all_verified = all(bool(s.get("verified")) for s in ai_stmts)
        has_not_in_record = any(t.lower() == NOT_IN_RECORD.lower() for t in texts)

        row = {
            "patient_id": pid,
            "fhir_id": fid,
            "patient_name": pname,
            "question": question,
            "answer_text": combined_answer,
            "cited_sources": cited_str,
            "verified": "true" if all_verified else "false",
            "not_in_record": "true" if has_not_in_record else "false",
            "cited_source_records": records_str,
            "duration_seconds": audit_metrics["duration_seconds"],
            "prompt_eval_count": audit_metrics["prompt_eval_count"],
            "prompt_truncated": audit_metrics["prompt_truncated"],
        }
        rows.append(row)
        print(
            f"      Answer [verified={row['verified']}, not_in_record={row['not_in_record']}, "
            f"{audit_metrics['duration_seconds']}s, prompt_tok={audit_metrics['prompt_eval_count'] or '?'}]: "
            f"{combined_answer}",
            flush=True,
        )
        print(f"      Sources: {cited_str or '(none)'}", flush=True)

    with out_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)

    print(f"\nWrote {out_path} ({len(rows)} rows).", flush=True)
    return 0


def main() -> int:
    eval_dir = Path(__file__).resolve().parent

    parser = argparse.ArgumentParser(
        description="Evaluate AI clinical summaries across synced synthetic patients."
    )
    parser.add_argument("--base-url", default="http://localhost:8080", help="Backend base URL")
    parser.add_argument("--email", default="provider@demo.com", help="Demo provider email")
    parser.add_argument("--password", default="Demo123!", help="Demo provider password")
    parser.add_argument(
        "--patients",
        default="",
        help="Optional comma-separated list of FHIR patient IDs to evaluate in order (e.g. opd-patient-1,opd-patient-2)",
    )
    parser.add_argument("--limit", type=int, default=20, help="Max patients to evaluate when --patients is omitted (0 = all)")
    parser.add_argument("--runs", type=int, default=2, help="Summary runs per patient (default: 2)")
    parser.add_argument("--question", default="", help="Optional custom question passed to AI summary")
    parser.add_argument("--timeout", type=int, default=660, help="Per-request HTTP timeout in seconds (default: 660)")
    parser.add_argument("--retries", type=int, default=2, help="Retries per summary call on transient error (default: 2)")
    parser.add_argument(
        "--continue-on-error",
        action="store_true",
        help="Log and skip patients that fail after retries instead of aborting the whole run",
    )
    parser.add_argument(
        "--resume",
        action="store_true",
        help="Append to existing CSVs and skip patients already present in the summary CSV",
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=eval_dir,
        help="Output directory (defaults to evaluation/)",
    )
    parser.add_argument(
        "--results-file",
        default="results.csv",
        help="Filename for per-statement CSV inside output-dir (default: results.csv)",
    )
    parser.add_argument(
        "--summary-file",
        default="patient_summary.csv",
        help="Filename for per-patient summary CSV inside output-dir (default: patient_summary.csv)",
    )
    parser.add_argument(
        "--questions",
        nargs="?",
        const="opd",
        default=None,
        help="Run custom clinical questions and save answers to --questions-file (default built-in OPD set, or 'fhirId::question;...')",
    )
    parser.add_argument(
        "--questions-file",
        default="questions_opd.csv",
        help="Filename for custom question answers CSV inside output-dir (default: questions_opd.csv)",
    )
    args = parser.parse_args()

    out_dir: Path = args.output_dir.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    results_path = out_dir / args.results_file
    summary_path = out_dir / args.summary_file

    client = ApiClient(args.base_url, args.email, args.password, timeout=args.timeout)
    print(f"Logging in as {args.email} at {args.base_url} ...", flush=True)
    auth = client.login()
    roles = auth.get("user", {}).get("roles", [])
    print(f"Authenticated (roles={roles}). Fetching assigned patients...", flush=True)

    page = client.request_json("GET", "/api/patients?page=0&size=100", timeout=30)
    raw_patients = page.get("content", [])

    if args.questions is not None:
        return run_custom_questions(
            client=client,
            raw_patients=raw_patients,
            spec=args.questions,
            out_path=out_dir / args.questions_file,
            timeout=args.timeout,
            retries=args.retries,
        )

    if args.patients.strip():
        requested_fhir_ids = [fid.strip() for fid in args.patients.split(",") if fid.strip()]
        by_fhir_id = {str(p.get("fhirId") or ""): p for p in raw_patients}
        missing = [fid for fid in requested_fhir_ids if fid not in by_fhir_id]
        if missing:
            print(
                f"ERROR: Requested FHIR patient ID(s) not found for {args.email}: {', '.join(missing)}",
                file=sys.stderr,
            )
            return 1
        patients = [by_fhir_id[fid] for fid in requested_fhir_ids]
    else:
        patients = sorted(
            raw_patients,
            key=lambda p: (
                (p.get("lastName") or "").lower(),
                (p.get("firstName") or "").lower(),
                str(p.get("fhirId") or ""),
            ),
        )
        if args.limit > 0:
            patients = patients[: args.limit]

    if not patients:
        print("ERROR: No patients available for this user. Sync and assign patients first.", file=sys.stderr)
        return 1

    completed_ids: set[str] = set()
    completed_names: set[str] = set()
    if args.resume and summary_path.exists() and results_path.exists():
        with summary_path.open("r", encoding="utf-8", newline="") as existing_f:
            for row in csv.DictReader(existing_f):
                if row.get("patient_id"):
                    completed_ids.add(row["patient_id"])
                if row.get("patient_name"):
                    completed_names.add(row["patient_name"])
        print(f"Resuming: skipping {len(completed_ids)} already-evaluated patient(s).", flush=True)

    file_mode = "a" if (args.resume and (completed_ids or completed_names)) else "w"
    write_header = file_mode == "w"

    print(
        f"Evaluating {len(patients)} patients x {args.runs} runs -> {results_path.name}, {summary_path.name}",
        flush=True,
    )

    results_fieldnames = [
        "patient_id",
        "fhir_id",
        "run_number",
        "origin",
        "statement_text",
        "cited_sources",
        "verified",
        "cited_source_records",
        "duration_seconds",
        "prompt_eval_count",
        "prompt_truncated",
        "correct (Y/N)",
        "citation_right (Y/N)",
        "invented (Y/N)",
    ]
    summary_fieldnames = [
        "patient_id",
        "fhir_id",
        "patient_name",
        "total_statements",
        "run1_statements",
        "run2_statements",
        "verified_count",
        "unverified_count",
        "not_in_record_count",
        "run1_run2_word_overlap",
        "duration_seconds",
        "prompt_eval_count",
        "prompt_truncated",
        "run1_duration_seconds",
        "run2_duration_seconds",
        "run1_prompt_eval_count",
        "run2_prompt_eval_count",
        "run1_prompt_truncated",
        "run2_prompt_truncated",
    ]

    total_statements_all = 0
    total_verified_all = 0
    total_unverified_all = 0
    total_not_in_record_all = 0
    overlaps: list[float] = []
    failed_patients: list[tuple[str, str]] = []
    started_all = time.monotonic()

    with (
        results_path.open(file_mode, encoding="utf-8", newline="") as res_f,
        summary_path.open(file_mode, encoding="utf-8", newline="") as sum_f,
    ):
        res_writer = csv.DictWriter(res_f, fieldnames=results_fieldnames)
        sum_writer = csv.DictWriter(sum_f, fieldnames=summary_fieldnames)
        if write_header:
            res_writer.writeheader()
            sum_writer.writeheader()

        for idx, patient in enumerate(patients, start=1):
            pid = patient["id"]
            fhir_id = clean_one_line(patient.get("fhirId"))
            pname = f"{clean_one_line(patient.get('lastName'))}, {clean_one_line(patient.get('firstName'))}".strip(", ")
            if pid in completed_ids or pname in completed_names:
                continue
            record_index = build_source_record_index(client, patient)

            run_texts: dict[int, list[str]] = {}
            run_audit: dict[int, dict[str, str]] = {}
            patient_result_rows: list[dict[str, Any]] = []
            p_total = 0
            p_verified = 0
            p_unverified = 0
            p_not_in_record = 0
            run_timings: list[str] = []
            patient_failed = False

            for run_num in range(1, args.runs + 1):
                print(
                    f"  [{idx:02d}/{len(patients)}] {pname} — running summary {run_num}/{args.runs}...",
                    flush=True,
                )
                t0 = time.monotonic()
                try:
                    resp = call_summary_with_retry(
                        client, pid, args.question, timeout=args.timeout, retries=args.retries
                    )
                except Exception as exc:
                    if args.continue_on_error:
                        print(
                            f"  [{idx:02d}/{len(patients)}] ERROR skipping {pname} after retries: {exc}",
                            flush=True,
                        )
                        failed_patients.append((pname, str(exc)))
                        patient_failed = True
                        break
                    raise
                elapsed = time.monotonic() - t0
                audit_metrics = fetch_audit_metrics(client, pid, resp.get("auditLogId"), elapsed)
                run_audit[run_num] = audit_metrics

                statements = resp.get("statements") or []
                run_texts[run_num] = []

                for stmt in statements:
                    text = clean_one_line(stmt.get("text"))
                    origin = clean_one_line(stmt.get("origin")) or "ai"
                    verified = bool(stmt.get("verified"))
                    sources = stmt.get("sources") or []
                    cited_str, records_str = lookup_source_texts(sources, record_index)

                    run_texts[run_num].append(text)
                    p_total += 1
                    if verified:
                        p_verified += 1
                    else:
                        p_unverified += 1
                    if text.lower() == NOT_IN_RECORD.lower():
                        p_not_in_record += 1

                    patient_result_rows.append(
                        {
                            "patient_id": pid,
                            "fhir_id": fhir_id,
                            "run_number": run_num,
                            "origin": origin,
                            "statement_text": text,
                            "cited_sources": cited_str,
                            "verified": "true" if verified else "false",
                            "cited_source_records": records_str,
                            "duration_seconds": audit_metrics["duration_seconds"],
                            "prompt_eval_count": audit_metrics["prompt_eval_count"],
                            "prompt_truncated": audit_metrics["prompt_truncated"],
                            "correct (Y/N)": "",
                            "citation_right (Y/N)": "",
                            "invented (Y/N)": "",
                        }
                    )

                run_timings.append(
                    f"run{run_num}={len(statements)} stmts ({audit_metrics['duration_seconds']}s, "
                    f"prompt_tok={audit_metrics['prompt_eval_count'] or '?'}, "
                    f"trunc={audit_metrics['prompt_truncated'] or '?'})"
                )

            if patient_failed:
                continue

            overlap = word_overlap_jaccard(run_texts.get(1, []), run_texts.get(2, []))
            overlaps.append(overlap)
            total_statements_all += p_total
            total_verified_all += p_verified
            total_unverified_all += p_unverified
            total_not_in_record_all += p_not_in_record

            r1_m = run_audit.get(1, {"duration_seconds": "", "prompt_eval_count": "", "prompt_truncated": ""})
            r2_m = run_audit.get(2, {"duration_seconds": "", "prompt_eval_count": "", "prompt_truncated": ""})

            dur_vals = [float(run_audit[k]["duration_seconds"]) for k in run_audit if run_audit[k].get("duration_seconds")]
            mean_dur_str = f"{(sum(dur_vals) / len(dur_vals)):.2f}" if dur_vals else ""
            tok_vals = [int(run_audit[k]["prompt_eval_count"]) for k in run_audit if run_audit[k].get("prompt_eval_count")]
            mean_tok_str = str(round(sum(tok_vals) / len(tok_vals))) if tok_vals else ""
            trunc_vals = [run_audit[k]["prompt_truncated"] for k in run_audit if run_audit[k].get("prompt_truncated")]
            any_trunc_str = "true" if "true" in trunc_vals else ("false" if trunc_vals else "")

            res_writer.writerows(patient_result_rows)
            sum_writer.writerow(
                {
                    "patient_id": pid,
                    "fhir_id": fhir_id,
                    "patient_name": pname,
                    "total_statements": p_total,
                    "run1_statements": len(run_texts.get(1, [])),
                    "run2_statements": len(run_texts.get(2, [])),
                    "verified_count": p_verified,
                    "unverified_count": p_unverified,
                    "not_in_record_count": p_not_in_record,
                    "run1_run2_word_overlap": f"{overlap:.4f}",
                    "duration_seconds": mean_dur_str,
                    "prompt_eval_count": mean_tok_str,
                    "prompt_truncated": any_trunc_str,
                    "run1_duration_seconds": r1_m["duration_seconds"],
                    "run2_duration_seconds": r2_m["duration_seconds"],
                    "run1_prompt_eval_count": r1_m["prompt_eval_count"],
                    "run2_prompt_eval_count": r2_m["prompt_eval_count"],
                    "run1_prompt_truncated": r1_m["prompt_truncated"],
                    "run2_prompt_truncated": r2_m["prompt_truncated"],
                }
            )
            res_f.flush()
            sum_f.flush()

            print(
                f"  [{idx:02d}/{len(patients)}] {pname} ({patient.get('fhirId')}): "
                f"{', '.join(run_timings)} | verified={p_verified}/{p_total} | "
                f"not_in_record={p_not_in_record} | overlap={overlap:.4f}",
                flush=True,
            )

    avg_overlap = sum(overlaps) / len(overlaps) if overlaps else 0.0
    total_sec = time.monotonic() - started_all
    print(
        f"\nDone in {total_sec:.1f}s. Statements={total_statements_all}, "
        f"verified={total_verified_all}, unverified={total_unverified_all}, "
        f"not_in_record={total_not_in_record_all}, avg_run1_run2_overlap={avg_overlap:.4f}",
        flush=True,
    )
    print(f"Wrote {results_path}", flush=True)
    print(f"Wrote {summary_path}", flush=True)
    if failed_patients:
        print(f"WARNING: {len(failed_patients)} patient(s) failed and were skipped:", flush=True)
        for fname, ferr in failed_patients:
            print(f"  - {fname}: {ferr}", flush=True)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

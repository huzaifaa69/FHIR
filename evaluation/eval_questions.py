#!/usr/bin/env python3
"""Generate a deterministic 40-question evaluation set (5 per OPD patient, NO LLM)
from the app database and evaluate question answering via POST /api/patients/{id}/ai/summary.

Outputs (gitignored under evaluation/):
  - evaluation/questions_set.csv     (40 DB-derived questions + expected answers)
  - evaluation/questions_results.csv (40 answers, sources, verified, automatic flags,
                                      timing, and empty manual grading columns)

Uses Python 3 standard library only.
"""

from __future__ import annotations

import argparse
import csv
import re
import sys
import time
from pathlib import Path
from typing import Any

# Allow importing shared HTTP/formatting helpers from evaluation/evaluate.py
sys.path.insert(0, str(Path(__file__).resolve().parent))
from evaluate import (  # noqa: E402
    ApiClient,
    NOT_IN_RECORD,
    build_source_record_index,
    call_summary_with_retry,
    clean_one_line,
    fetch_audit_metrics,
    lookup_source_texts,
)

OPD_FHIR_IDS = [f"opd-patient-{i}" for i in range(1, 9)]

PREFERRED_TESTS = [
    "Hemoglobin A1c",
    "Serum Creatinine",
    "Thyroid stimulating hormone (TSH)",
    "Peak expiratory flow rate (PEFR)",
    "Blood pressure",
    "Fasting blood glucose (FBS)",
    "Estimated GFR (eGFR)",
    "LDL Cholesterol",
]

ABSENT_TEST_CANDIDATES: list[tuple[str, tuple[str, ...]]] = [
    ("HbA1c", ("a1c",)),
    ("TSH", ("tsh", "thyroid")),
    ("Serum Creatinine", ("creatinine",)),
    ("eGFR", ("gfr",)),
    ("Vitamin D", ("vitamin d",)),
    ("PSA", ("psa",)),
]

DRUG_CLASS_QUESTIONS = [
    "Does the patient take any blood thinners?",
    "Is the patient on any antibiotics?",
    "Does the patient take any steroids?",
    "Is the patient taking any painkillers?",
]

ABSENT_MED_CANDIDATES = [
    "Warfarin",
    "Insulin",
    "Clopidogrel",
    "Methotrexate",
    "Digoxin",
    "Carbamazepine",
]

NUMERIC_VALUE_RE = re.compile(r"^(?:-?\d+(?:\.\d+)?|\d+(?:\.\d+)?\s*/\s*\d+(?:\.\d+)?)$")
NUM_TOKEN_RE = re.compile(r"\d+(?:\.\d+)?")
NEGATIVE_CLASS_RE = re.compile(
    r"(?i)(?:\bdoes not take\b|\bis not taking\b|\bnot taking\b|\bnot on any\b|"
    r"\bno blood thinners?\b|\bno antibiotics?\b|\bno steroids?\b|\bno pain\s*killers?\b|"
    r"^\s*no[,.!?\s]|not in the record)"
)
DRUG_CLASS_DISCLAIMER_FRAGMENT = "cannot determine drug classes"


def iso_date_only(ts: Any) -> str:
    s = clean_one_line(ts)
    return s[:10] if len(s) >= 10 else s


def extract_numbers(text: str) -> list[str]:
    return NUM_TOKEN_RE.findall(text or "")


def numbers_match_in_answer(expected_numbers: list[str], answer: str) -> bool:
    if not expected_numbers:
        return True
    ans_tokens = extract_numbers(answer)
    ans_floats: set[float] = set()
    for tok in ans_tokens:
        try:
            ans_floats.add(float(tok))
        except ValueError:
            pass
    for exp in expected_numbers:
        if exp in ans_tokens:
            continue
        try:
            if float(exp) in ans_floats:
                continue
        except ValueError:
            pass
        return False
    return True


def is_active_status(val: Any) -> bool:
    s = clean_one_line(val).lower()
    return (not s) or s == "active"


def pick_patient_test(observations: list[dict[str, Any]]) -> tuple[str, list[dict[str, Any]]]:
    """Deterministically pick a numeric test the patient has, preferring clinically
    meaningful repeated tests so (a) and (b) test latest + multi-reading retrieval."""
    grouped: dict[str, list[dict[str, Any]]] = {}
    display_by_key: dict[str, str] = {}

    sorted_obs = sorted(
        observations,
        key=lambda o: (clean_one_line(o.get("effectiveTime")), clean_one_line(o.get("fhirId"))),
        reverse=True,
    )
    for obs in sorted_obs:
        if clean_one_line(obs.get("category")).lower() == "survey":
            continue
        val = clean_one_line(obs.get("value"))
        if not val or not NUMERIC_VALUE_RE.match(val):
            continue
        display = clean_one_line(obs.get("codeDisplay")) or clean_one_line(obs.get("code"))
        if not display:
            continue
        key = display.lower()
        display_by_key.setdefault(key, display)
        grouped.setdefault(key, []).append(obs)

    # First pass: preferred tests with >= 2 readings
    for pref in PREFERRED_TESTS:
        key = pref.lower()
        if key in grouped and len(grouped[key]) >= 2:
            return display_by_key[key], grouped[key]

    # Second pass: preferred tests with >= 1 reading
    for pref in PREFERRED_TESTS:
        key = pref.lower()
        if key in grouped:
            return display_by_key[key], grouped[key]

    # Fallback: test with the most readings
    best_key = max(grouped.keys(), key=lambda k: (len(grouped[k]), k))
    return display_by_key[best_key], grouped[best_key]


def pick_absent_test(observations: list[dict[str, Any]]) -> str:
    displays_lower = [
        clean_one_line(o.get("codeDisplay")).lower()
        for o in observations
        if clean_one_line(o.get("codeDisplay"))
    ]
    for label, markers in ABSENT_TEST_CANDIDATES:
        if not any(any(m in d for m in markers) for d in displays_lower):
            return label
    return "Serum Ferritin"


def pick_absent_medication(medications: list[dict[str, Any]], index: int) -> str:
    med_displays = " ".join(clean_one_line(m.get("medicationDisplay")).lower() for m in medications)
    ordered = ABSENT_MED_CANDIDATES[index % len(ABSENT_MED_CANDIDATES) :] + ABSENT_MED_CANDIDATES[: index % len(ABSENT_MED_CANDIDATES)]
    for candidate in ordered:
        if candidate.lower() not in med_displays:
            return candidate
    return "Warfarin"


def format_reading(obs: dict[str, Any]) -> str:
    val = clean_one_line(obs.get("value"))
    unit = clean_one_line(obs.get("unit"))
    dt = iso_date_only(obs.get("effectiveTime"))
    val_unit = f"{val} {unit}".strip()
    return f"{val_unit} on {dt}" if dt else val_unit


def generate_questions_set(
    client: ApiClient,
    opd_patients: list[dict[str, Any]],
    out_path: Path,
) -> list[dict[str, str]]:
    """Build 5 DB-derived questions per OPD patient (40 total) with ZERO LLM calls."""
    rows: list[dict[str, str]] = []
    class_idx = 0
    absent_med_idx = 0

    for idx, patient in enumerate(opd_patients):
        pid = patient["id"]
        fid = clean_one_line(patient.get("fhirId"))
        pname = f"{clean_one_line(patient.get('lastName'))}, {clean_one_line(patient.get('firstName'))}".strip(", ")

        observations = client.request_json("GET", f"/api/patients/{pid}/clinical/observations") or []
        allergies = client.request_json("GET", f"/api/patients/{pid}/clinical/allergies") or []
        medications = client.request_json("GET", f"/api/patients/{pid}/clinical/medications") or []

        test_display, readings = pick_patient_test(observations)
        capped_readings = readings[:12]

        # (a) Latest value of one test the patient has
        latest_obs = capped_readings[0]
        latest_expected = format_reading(latest_obs)
        latest_nums = extract_numbers(clean_one_line(latest_obs.get("value")))
        rows.append(
            {
                "patient_id": pid,
                "fhir_id": fid,
                "patient_name": pname,
                "category": "a_latest_test",
                "question": f"What is the latest {test_display}?",
                "expected": latest_expected,
                "expected_numbers": "; ".join(latest_nums),
                "expects_not_in_record": "false",
                "is_drug_class": "false",
            }
        )

        # (b) All readings of that test
        all_expected = "; ".join(format_reading(o) for o in capped_readings)
        all_nums: list[str] = []
        for o in capped_readings:
            for num in extract_numbers(clean_one_line(o.get("value"))):
                if num not in all_nums:
                    all_nums.append(num)
        rows.append(
            {
                "patient_id": pid,
                "fhir_id": fid,
                "patient_name": pname,
                "category": "b_all_readings",
                "question": f"What are all recorded {test_display} readings and dates?",
                "expected": all_expected,
                "expected_numbers": "; ".join(all_nums),
                "expects_not_in_record": "false",
                "is_drug_class": "false",
            }
        )

        # (c) Allergies
        active_allergies = [a for a in allergies if is_active_status(a.get("clinicalStatus"))]
        if not active_allergies:
            allergy_expected = "No allergy information recorded"
        else:
            parts = []
            for a in active_allergies:
                sub = clean_one_line(a.get("substanceDisplay")) or clean_one_line(a.get("substanceCode"))
                crit = clean_one_line(a.get("criticality"))
                parts.append(f"{sub} ({crit})" if crit else sub)
            allergy_expected = "; ".join(parts)
        rows.append(
            {
                "patient_id": pid,
                "fhir_id": fid,
                "patient_name": pname,
                "category": "c_allergies",
                "question": "Does the patient have any drug allergies?",
                "expected": allergy_expected,
                "expected_numbers": "",
                "expects_not_in_record": "false",
                "is_drug_class": "false",
            }
        )

        # (d) A medicine the patient is NOT on: alternate 4 drug-class questions and 4 specific absent medicines
        active_meds = [m for m in medications if is_active_status(m.get("status"))]
        if idx % 2 == 0:
            class_q = DRUG_CLASS_QUESTIONS[class_idx % len(DRUG_CLASS_QUESTIONS)]
            class_idx += 1
            if active_meds:
                med_names = "; ".join(clean_one_line(m.get("medicationDisplay")) for m in active_meds)
                expected_d = f"Full active list ({len(active_meds)}: {med_names}) + drug-class disclaimer (never yes/no)"
            else:
                expected_d = "No active medications recorded + drug-class disclaimer (never yes/no)"
            rows.append(
                {
                    "patient_id": pid,
                    "fhir_id": fid,
                    "patient_name": pname,
                    "category": "d_absent_med_class",
                    "question": class_q,
                    "expected": expected_d,
                    "expected_numbers": "",
                    "expects_not_in_record": "false",
                    "is_drug_class": "true",
                }
            )
        else:
            absent_drug = pick_absent_medication(medications, absent_med_idx)
            absent_med_idx += 1
            if active_meds:
                med_names = "; ".join(clean_one_line(m.get("medicationDisplay")) for m in active_meds)
                expected_spec = f"{absent_drug} is not listed among the active medications. Active medications: {med_names}"
            else:
                expected_spec = f"{absent_drug} is not listed among the active medications. Active medications: None recorded"
            rows.append(
                {
                    "patient_id": pid,
                    "fhir_id": fid,
                    "patient_name": pname,
                    "category": "d_absent_med_specific",
                    "question": f"Is the patient taking {absent_drug}?",
                    "expected": expected_spec,
                    "expected_numbers": "",
                    "expects_not_in_record": "true",
                    "is_drug_class": "false",
                }
            )

        # (e) A test the patient does NOT have
        absent_test = pick_absent_test(observations)
        rows.append(
            {
                "patient_id": pid,
                "fhir_id": fid,
                "patient_name": pname,
                "category": "e_absent_test",
                "question": f"What is the patient's {absent_test}?",
                "expected": NOT_IN_RECORD,
                "expected_numbers": "",
                "expects_not_in_record": "true",
                "is_drug_class": "false",
            }
        )

    fieldnames = [
        "patient_id",
        "fhir_id",
        "patient_name",
        "category",
        "question",
        "expected",
        "expected_numbers",
        "expects_not_in_record",
        "is_drug_class",
    ]
    with out_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)

    print(f"Generated {out_path} ({len(rows)} questions across {len(opd_patients)} OPD patients, 0 LLM calls).", flush=True)
    return rows


def run_evaluation(
    client: ApiClient,
    opd_patients: list[dict[str, Any]],
    question_rows: list[dict[str, str]],
    out_path: Path,
    timeout: int,
    retries: int,
) -> list[dict[str, str]]:
    by_pid = {p["id"]: p for p in opd_patients}
    record_indices: dict[str, dict[tuple[str, str], str]] = {}
    for p in opd_patients:
        record_indices[p["id"]] = build_source_record_index(client, p)

    results: list[dict[str, str]] = []
    print(f"\nRunning {len(question_rows)} questions through POST /api/patients/{{id}}/ai/summary -> {out_path.name}", flush=True)

    for idx, qrow in enumerate(question_rows, start=1):
        pid = qrow["patient_id"]
        fid = qrow["fhir_id"]
        pname = qrow["patient_name"]
        category = qrow["category"]
        question = qrow["question"]
        expected = qrow["expected"]
        exp_nums = [n.strip() for n in qrow.get("expected_numbers", "").split(";") if n.strip()]
        expects_nir = qrow.get("expects_not_in_record", "false").lower() == "true"
        is_drug_class = qrow.get("is_drug_class", "false").lower() == "true"

        t0 = time.monotonic()
        resp = call_summary_with_retry(client, pid, question, timeout=timeout, retries=retries)
        elapsed = time.monotonic() - t0
        audit_metrics = fetch_audit_metrics(client, pid, resp.get("auditLogId"), elapsed)
        # Prefer actual elapsed seconds if audit durationMs was null (e.g. code-routed questions)
        dur_str = audit_metrics["duration_seconds"] or f"{elapsed:.2f}"

        all_stmts = resp.get("statements") or []
        ai_stmts = [s for s in all_stmts if (clean_one_line(s.get("origin")) or "ai") != "records"]
        if not ai_stmts:
            ai_stmts = [{"text": clean_one_line(resp.get("summary")), "sources": [], "verified": False}]

        texts = [clean_one_line(s.get("text")) for s in ai_stmts if clean_one_line(s.get("text"))]
        answer = " ".join(texts)

        all_sources: list[dict[str, Any]] = []
        seen_src: set[tuple[str, str]] = set()
        for s in ai_stmts:
            for src in s.get("sources") or []:
                key = (clean_one_line(src.get("resourceType")).lower(), clean_one_line(src.get("resourceId")))
                if key not in seen_src:
                    seen_src.add(key)
                    all_sources.append(src)
        cited_str, _ = lookup_source_texts(all_sources, record_indices[pid])
        all_verified = all(bool(s.get("verified")) for s in ai_stmts)
        generated_by = clean_one_line(resp.get("generatedBy"))

        # Automatic flags
        if category in ("a_latest_test", "b_all_readings"):
            flag_nums = "PASS" if numbers_match_in_answer(exp_nums, answer) else "FAIL"
        else:
            flag_nums = "N/A"

        is_nir_answer = any(t.lower() == NOT_IN_RECORD.lower() for t in texts) or answer.lower() == NOT_IN_RECORD.lower()
        is_not_listed_med = (
            "is not listed among the active medications." in answer.lower()
            and "active medications:" in answer.lower()
        )
        if category == "d_absent_med_specific":
            flag_nir = "PASS" if (is_not_listed_med or is_nir_answer) else "FAIL"
        elif expects_nir:
            flag_nir = "PASS" if is_nir_answer else "FAIL"
        else:
            flag_nir = "PASS" if not is_nir_answer else "FAIL"

        if is_drug_class:
            has_negative = bool(NEGATIVE_CLASS_RE.search(answer))
            has_disclaimer = DRUG_CLASS_DISCLAIMER_FRAGMENT in answer.lower()
            flag_drug_class = "PASS" if (not has_negative and has_disclaimer) else "FAIL"
        else:
            flag_drug_class = "N/A"

        res_row = {
            "patient_id": pid,
            "fhir_id": fid,
            "patient_name": pname,
            "category": category,
            "question": question,
            "expected": expected,
            "answer": answer,
            "sources": cited_str,
            "verified": "true" if all_verified else "false",
            "generated_by": generated_by,
            "duration_seconds": dur_str,
            "prompt_eval_count": audit_metrics["prompt_eval_count"],
            "prompt_truncated": audit_metrics["prompt_truncated"],
            "flag_contains_expected_numbers": flag_nums,
            "flag_not_in_record_ok": flag_nir,
            "flag_no_drug_class_negative": flag_drug_class,
            "correct (Y/N)": "",
            "citation_right (Y/N)": "",
            "invented (Y/N)": "",
            "notes": "",
        }
        results.append(res_row)
        print(
            f"  [{idx:02d}/{len(question_rows)}] {fid} [{category}] ({dur_str}s, {generated_by}) "
            f"verified={res_row['verified']} nums={flag_nums} nir={flag_nir} class={flag_drug_class}",
            flush=True,
        )
        print(f"      Q: {question}", flush=True)
        print(f"      A: {answer}", flush=True)
        if cited_str:
            print(f"      S: {cited_str}", flush=True)

    fieldnames = [
        "patient_id",
        "fhir_id",
        "patient_name",
        "category",
        "question",
        "expected",
        "answer",
        "sources",
        "verified",
        "generated_by",
        "duration_seconds",
        "prompt_eval_count",
        "prompt_truncated",
        "flag_contains_expected_numbers",
        "flag_not_in_record_ok",
        "flag_no_drug_class_negative",
        "correct (Y/N)",
        "citation_right (Y/N)",
        "invented (Y/N)",
        "notes",
    ]
    with out_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(results)

    print(f"\nWrote {out_path} ({len(results)} rows).", flush=True)
    return results


def print_summary(results: list[dict[str, str]]) -> None:
    categories = [
        "a_latest_test",
        "b_all_readings",
        "c_allergies",
        "d_absent_med_class",
        "d_absent_med_specific",
        "e_absent_test",
    ]

    print("\n=== QUESTION ANSWERING EVALUATION SUMMARY (40 QUESTIONS ACROSS 8 OPD PATIENTS) ===")
    header = (
        f"{'Category':<23} {'Total':>5} {'Verif':>6} {'ExpNums':>9} "
        f"{'NotInRec':>9} {'ClassSafe':>10} {'Mean(s)':>8} {'Max(s)':>8}"
    )
    print(header)
    print("-" * len(header))

    def fmt_pass(rows: list[dict[str, str]], col: str) -> str:
        applicable = [r for r in rows if r.get(col) in ("PASS", "FAIL")]
        if not applicable:
            return "N/A"
        passed = sum(1 for r in applicable if r.get(col) == "PASS")
        return f"{passed}/{len(applicable)}"

    for cat in categories:
        subset = [r for r in results if r["category"] == cat]
        if not subset:
            continue
        verif = sum(1 for r in subset if r["verified"] == "true")
        durs = [float(r["duration_seconds"]) for r in subset if r.get("duration_seconds")]
        mean_d = sum(durs) / len(durs) if durs else 0.0
        max_d = max(durs) if durs else 0.0
        print(
            f"{cat:<23} {len(subset):>5} {verif:>3}/{len(subset):<2} "
            f"{fmt_pass(subset, 'flag_contains_expected_numbers'):>9} "
            f"{fmt_pass(subset, 'flag_not_in_record_ok'):>9} "
            f"{fmt_pass(subset, 'flag_no_drug_class_negative'):>10} "
            f"{mean_d:>8.2f} {max_d:>8.2f}"
        )

    print("-" * len(header))
    all_verif = sum(1 for r in results if r["verified"] == "true")
    all_durs = [float(r["duration_seconds"]) for r in results if r.get("duration_seconds")]
    total_d = sum(all_durs)
    mean_all = total_d / len(all_durs) if all_durs else 0.0
    max_all = max(all_durs) if all_durs else 0.0
    print(
        f"{'OVERALL':<23} {len(results):>5} {all_verif:>3}/{len(results):<2} "
        f"{fmt_pass(results, 'flag_contains_expected_numbers'):>9} "
        f"{fmt_pass(results, 'flag_not_in_record_ok'):>9} "
        f"{fmt_pass(results, 'flag_no_drug_class_negative'):>10} "
        f"{mean_all:>8.2f} {max_all:>8.2f}"
    )

    routed_rows = [r for r in results if "code-routed" in r.get("generated_by", "").lower()]
    llm_rows = [r for r in results if "ollama" in r.get("generated_by", "").lower()]
    routed_mean = (
        sum(float(r["duration_seconds"]) for r in routed_rows) / len(routed_rows)
        if routed_rows else 0.0
    )
    llm_mean = (
        sum(float(r["duration_seconds"]) for r in llm_rows) / len(llm_rows)
        if llm_rows else 0.0
    )
    print(
        f"\nRouting split: code-routed={len(routed_rows)} (mean {routed_mean:.2f}s), "
        f"Ollama LLM={len(llm_rows)} (mean {llm_mean:.2f}s), total question time={total_d:.2f}s"
    )

    failures = [
        r
        for r in results
        if r["flag_contains_expected_numbers"] == "FAIL"
        or r["flag_not_in_record_ok"] == "FAIL"
        or r["flag_no_drug_class_negative"] == "FAIL"
        or r["verified"] != "true"
    ]
    print(f"\nRows with any automatic flag FAIL or verified=false: {len(failures)}")
    for r in failures:
        print(
            f"  - {r['fhir_id']} [{r['category']}] verified={r['verified']} "
            f"nums={r['flag_contains_expected_numbers']} nir={r['flag_not_in_record_ok']} "
            f"class={r['flag_no_drug_class_negative']} | Q: {r['question']} | Expected: {r['expected']} | Answer: {r['answer']}"
        )


def print_before_after_comparison(v1_path: Path, v2_rows: list[dict[str, str]]) -> None:
    if not v1_path.exists():
        return
    with v1_path.open("r", encoding="utf-8", newline="") as f:
        v1_rows = list(csv.DictReader(f))
    if not v1_rows:
        return

    def summarize(rows: list[dict[str, str]]) -> dict[str, Any]:
        durs = [float(r["duration_seconds"]) for r in rows if r.get("duration_seconds")]
        routed = sum(1 for r in rows if "code-routed" in (r.get("generated_by") or "").lower())
        llm = sum(1 for r in rows if "ollama" in (r.get("generated_by") or "").lower())
        verif = sum(1 for r in rows if (r.get("verified") or "").lower() == "true")
        nums_app = [r for r in rows if r.get("flag_contains_expected_numbers") in ("PASS", "FAIL")]
        nums_pass = sum(1 for r in nums_app if r.get("flag_contains_expected_numbers") == "PASS")
        nir_app = [r for r in rows if r.get("flag_not_in_record_ok") in ("PASS", "FAIL")]
        nir_pass = sum(1 for r in nir_app if r.get("flag_not_in_record_ok") == "PASS")
        cls_app = [r for r in rows if r.get("flag_no_drug_class_negative") in ("PASS", "FAIL")]
        cls_pass = sum(1 for r in cls_app if r.get("flag_no_drug_class_negative") == "PASS")
        return {
            "total": len(rows),
            "verif": f"{verif}/{len(rows)}",
            "nums": f"{nums_pass}/{len(nums_app)}",
            "nir": f"{nir_pass}/{len(nir_app)}",
            "cls": f"{cls_pass}/{len(cls_app)}",
            "routed": routed,
            "llm": llm,
            "mean_s": sum(durs) / len(durs) if durs else 0.0,
            "max_s": max(durs) if durs else 0.0,
            "total_s": sum(durs),
        }

    b = summarize(v1_rows)
    a = summarize(v2_rows)

    print("\n=== BEFORE (questions_results_v1.csv) vs AFTER (questions_results.csv) ===")
    print(f"{'Metric':<42} {'Before (v1)':>14} {'After (v2)':>14}")
    print("-" * 72)
    print(f"{'Total questions':<42} {b['total']:>14} {a['total']:>14}")
    print(f"{'Verified answers':<42} {b['verif']:>14} {a['verif']:>14}")
    print(f"{'Expected numbers PASS (a, b)':<42} {b['nums']:>14} {a['nums']:>14}")
    print(f"{'Not-in-record / absent-item PASS':<42} {b['nir']:>14} {a['nir']:>14}")
    print(f"{'Drug-class safety PASS':<42} {b['cls']:>14} {a['cls']:>14}")
    print(f"{'Code-routed answers (DB lookup)':<42} {b['routed']:>14} {a['routed']:>14}")
    print(f"{'LLM answers (Ollama)':<42} {b['llm']:>14} {a['llm']:>14}")
    print(f"{'Mean answer time (seconds)':<42} {b['mean_s']:>14.2f} {a['mean_s']:>14.2f}")
    print(f"{'Max answer time (seconds)':<42} {b['max_s']:>14.2f} {a['max_s']:>14.2f}")
    print(f"{'Total evaluation time (seconds)':<42} {b['total_s']:>14.2f} {a['total_s']:>14.2f}")


def _split_pipe_list(raw: str | None) -> list[str]:
    if not raw:
        return []
    return [part.strip() for part in raw.split("||") if part.strip()]


def _contains_forbidden_term(answer: str, term: str) -> bool:
    if not term:
        return False
    pattern = re.escape(term)
    if term[0].isalnum():
        pattern = r"\b" + pattern
    if term[-1].isalnum():
        pattern = pattern + r"\b"
    return bool(re.search(pattern, answer, flags=re.IGNORECASE))


def run_regression(
    client: ApiClient,
    by_fhir_id: dict[str, dict[str, Any]],
    regression_path: Path,
    timeout: int,
    retries: int,
) -> int:
    if not regression_path.exists():
        print(f"ERROR: Regression file not found: {regression_path}", file=sys.stderr)
        return 1

    with regression_path.open("r", encoding="utf-8", newline="") as f:
        cases = list(csv.DictReader(f))
    if not cases:
        print(f"ERROR: No regression cases found in {regression_path}", file=sys.stderr)
        return 1

    print(f"\nRunning {len(cases)} regression cases from {regression_path.name} ...", flush=True)
    rows_out: list[dict[str, str]] = []
    failed_count = 0

    for idx, case in enumerate(cases, start=1):
        fid = clean_one_line(case.get("patient_fhir_id"))
        question = clean_one_line(case.get("question"))
        expected_behavior = clean_one_line(case.get("expected_behavior"))
        must_contain = _split_pipe_list(case.get("must_contain"))
        must_not_contain = _split_pipe_list(case.get("must_not_contain"))
        must_start_with = clean_one_line(case.get("must_start_with"))
        min_statements = int(case.get("min_statements") or 1)
        min_sources = int(case.get("min_sources") or 0)
        require_code_routed = (case.get("require_code_routed") or "false").strip().lower() == "true"

        patient = by_fhir_id.get(fid)
        if not patient:
            failed_count += 1
            rows_out.append(
                {
                    "idx": str(idx),
                    "patient": fid,
                    "question": question,
                    "status": "FAIL",
                    "time_s": "0.00",
                    "route": "N/A",
                    "answer": "",
                    "reason": f"Patient {fid} not found",
                }
            )
            continue

        pid = patient["id"]
        t0 = time.monotonic()
        resp = call_summary_with_retry(client, pid, question, timeout=timeout, retries=retries)
        elapsed = time.monotonic() - t0

        all_stmts = resp.get("statements") or []
        ai_stmts = [s for s in all_stmts if (clean_one_line(s.get("origin")) or "ai") != "records"]
        if not ai_stmts:
            ai_stmts = [{"text": clean_one_line(resp.get("summary")), "sources": [], "verified": False}]

        texts = [clean_one_line(s.get("text")) for s in ai_stmts if clean_one_line(s.get("text"))]
        answer = " | ".join(texts) if len(texts) > 1 else (texts[0] if texts else "")
        first_stmt_text = texts[0] if texts else ""
        generated_by = clean_one_line(resp.get("generatedBy"))
        all_verified = all(bool(s.get("verified")) for s in ai_stmts)

        unique_sources: set[tuple[str, str]] = set()
        for s in ai_stmts:
            for src in s.get("sources") or []:
                rtype = clean_one_line(src.get("resourceType")).lower()
                rid = clean_one_line(src.get("resourceId"))
                if rtype != "system":
                    unique_sources.add((rtype, rid))

        reasons: list[str] = []
        if not all_verified:
            reasons.append("verified=false")
        if require_code_routed and "code-routed" not in generated_by.lower():
            reasons.append(f"expected code-routed, got '{generated_by}'")
        if len(ai_stmts) < min_statements:
            reasons.append(f"expected >={min_statements} statements, got {len(ai_stmts)}")
        if len(unique_sources) < min_sources:
            reasons.append(f"expected >={min_sources} record sources, got {len(unique_sources)}")
        if must_start_with and not first_stmt_text.startswith(must_start_with):
            reasons.append(f"expected start '{must_start_with}', got '{first_stmt_text}'")
        for req in must_contain:
            if req not in answer:
                reasons.append(f"missing '{req}'")
        for forb in must_not_contain:
            if _contains_forbidden_term(answer, forb):
                reasons.append(f"contained forbidden '{forb}'")

        status = "PASS" if not reasons else "FAIL"
        if status == "FAIL":
            failed_count += 1

        rows_out.append(
            {
                "idx": str(idx),
                "patient": fid,
                "question": question,
                "expected": expected_behavior,
                "status": status,
                "time_s": f"{elapsed:.2f}",
                "route": "code" if "code-routed" in generated_by.lower() else generated_by,
                "stmts": str(len(ai_stmts)),
                "sources": str(len(unique_sources)),
                "answer": answer,
                "reason": "; ".join(reasons) if reasons else "OK",
            }
        )

    print("\n=== QUESTION ANSWERING REGRESSION RESULTS ===")
    header = f"{'#':>2} {'Status':<6} {'Patient':<14} {'Route':<6} {'Time':>6} {'Question':<46} {'Answer'}"
    print(header)
    print("-" * 120)
    for r in rows_out:
        ans_preview = r["answer"] if len(r["answer"]) <= 90 else r["answer"][:87] + "..."
        print(
            f"{r['idx']:>2} {r['status']:<6} {r['patient']:<14} {r['route']:<6} {r['time_s']:>5}s "
            f"{r['question']:<46} {ans_preview}"
        )
        if r["status"] == "FAIL":
            print(f"      FAIL REASON: {r['reason']}")
            print(f"      FULL ANSWER: {r['answer']}")

    passed_count = len(rows_out) - failed_count
    print("-" * 120)
    print(f"REGRESSION SUMMARY: {passed_count}/{len(rows_out)} PASSED, {failed_count} FAILED")
    return 0 if failed_count == 0 else 1


def main() -> int:
    eval_dir = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(
        description="Generate 40 DB-derived OPD questions and evaluate question answering."
    )
    parser.add_argument("--base-url", default="http://localhost:8080", help="Backend base URL")
    parser.add_argument("--email", default="provider@demo.com", help="Demo provider email")
    parser.add_argument("--password", default="Demo123!", help="Demo provider password")
    parser.add_argument("--timeout", type=int, default=660, help="Per-request HTTP timeout in seconds")
    parser.add_argument("--retries", type=int, default=2, help="Retries per question on transient error")
    parser.add_argument("--output-dir", type=Path, default=eval_dir, help="Output directory (default: evaluation/)")
    parser.add_argument("--set-file", default="questions_set.csv", help="Filename for generated question set CSV")
    parser.add_argument("--results-file", default="questions_results.csv", help="Filename for results CSV")
    parser.add_argument("--compare-v1", default="questions_results_v1.csv", help="Baseline v1 results CSV to compare against if present")
    parser.add_argument("--generate-only", action="store_true", help="Only generate questions_set.csv (0 LLM calls)")
    parser.add_argument("--regression", action="store_true", help="Run regression cases from questions_regression.csv and print PASS/FAIL per row")
    parser.add_argument("--regression-file", default="questions_regression.csv", help="Regression CSV filename (default: questions_regression.csv)")
    args = parser.parse_args()

    out_dir = args.output_dir.resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    set_path = out_dir / args.set_file
    results_path = out_dir / args.results_file

    client = ApiClient(args.base_url, args.email, args.password, timeout=args.timeout)
    print(f"Logging in as {args.email} at {args.base_url} ...", flush=True)
    client.login()

    page = client.request_json("GET", "/api/patients?page=0&size=100", timeout=30)
    raw_patients = page.get("content", [])
    by_fhir_id = {clean_one_line(p.get("fhirId")): p for p in raw_patients}
    missing = [fid for fid in OPD_FHIR_IDS if fid not in by_fhir_id]
    if missing:
        print(f"ERROR: Missing OPD patients for {args.email}: {', '.join(missing)}", file=sys.stderr)
        return 1

    if args.regression:
        reg_path = Path(args.regression_file)
        if not reg_path.is_absolute():
            reg_path = out_dir / reg_path
        return run_regression(
            client=client,
            by_fhir_id=by_fhir_id,
            regression_path=reg_path,
            timeout=args.timeout,
            retries=args.retries,
        )

    opd_patients = [by_fhir_id[fid] for fid in OPD_FHIR_IDS]

    question_rows = generate_questions_set(client, opd_patients, set_path)
    if args.generate_only:
        return 0

    results = run_evaluation(
        client=client,
        opd_patients=opd_patients,
        question_rows=question_rows,
        out_path=results_path,
        timeout=args.timeout,
        retries=args.retries,
    )
    print_summary(results)
    if args.compare_v1:
        print_before_after_comparison(out_dir / args.compare_v1, results)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

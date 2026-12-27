#!/usr/bin/env python3
"""Compare baseline vs after AI summary evaluations and generate review sheets.

Reads:
  - evaluation/results_baseline.csv & evaluation/patient_summary_baseline.csv
  - evaluation/results_after.csv    & evaluation/patient_summary_after.csv

Prints a side-by-side comparison table and writes:
  - evaluation/needs_review.csv  (rows in results_after.csv with numbers absent from cited_source_records)
  - evaluation/human_review.csv  (all rows in results_after.csv for the 5 patients with the most
                                  correct=N rows in results_baseline.csv, with empty grading columns)

Uses Python 3 standard library only.
"""

from __future__ import annotations

import argparse
import csv
import datetime
import re
from collections import Counter
from pathlib import Path
from typing import Any

KEYWORDS = ["ambulance", "admitted", "elevated", "normal", "high", "low"]
OPD_VALUE_WORDS_RE = re.compile(r"\b(normal|abnormal|high|low|elevated)\b", re.I)
ALLERGY_CRITICALITY_RE = re.compile(r"\(\s*(?:high|low)\s+criticality\s*\)", re.I)
NO_KNOWN_ALLERGIES_RE = re.compile(r"\bno\s+known\s+allerg(?:y|ies)\b", re.I)
MED_DOSAGE_RE = re.compile(r"MedicationRequest/([^:]+):\s*(.*?)\s*\|\s*Dosage=([^|]+)$")
ARTIFACTS = [",,", " and.", ",."]
NOT_IN_RECORD = "not in the record"
NUM_RE = re.compile(r"\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?")


def load_csv(path: Path) -> tuple[list[str], list[dict[str, str]]]:
    with path.open("r", encoding="utf-8", newline="") as f:
        reader = csv.DictReader(f)
        return list(reader.fieldnames or []), list(reader)


def count_keyword_rows(rows: list[dict[str, str]], kw: str) -> int:
    pat = re.compile(rf"\b{re.escape(kw)}\b", re.I)
    return sum(1 for r in rows if pat.search(r.get("statement_text", "")))


def count_artifact_rows(rows: list[dict[str, str]], art: str) -> int:
    return sum(1 for r in rows if art in r.get("statement_text", ""))


def summary_metrics(
    results_rows: list[dict[str, str]],
    summary_rows: list[dict[str, str]],
) -> dict[str, Any]:
    n_patients = len(summary_rows)
    total_stmts = len(results_rows)
    mean_stmts_per_patient = (total_stmts / n_patients) if n_patients else 0.0

    unverified = sum(1 for r in results_rows if r.get("verified", "").strip().lower() != "true")
    not_in_record = sum(
        1 for r in results_rows if r.get("statement_text", "").strip().lower() == NOT_IN_RECORD
    )

    overlaps = [
        float(r["run1_run2_word_overlap"])
        for r in summary_rows
        if r.get("run1_run2_word_overlap", "").strip()
    ]
    mean_overlap = (sum(overlaps) / len(overlaps)) if overlaps else None
    min_overlap = min(overlaps) if overlaps else None

    durations: list[float] = []
    prompt_tokens: list[int] = []
    truncated_count = 0
    has_trunc_data = False

    for r in summary_rows:
        for col in ("run1_duration_seconds", "run2_duration_seconds"):
            v = r.get(col, "").strip()
            if v:
                durations.append(float(v))
        for col in ("run1_prompt_eval_count", "run2_prompt_eval_count"):
            v = r.get(col, "").strip()
            if v:
                prompt_tokens.append(int(v))
        for col in ("run1_prompt_truncated", "run2_prompt_truncated"):
            v = r.get(col, "").strip().lower()
            if v in ("true", "false"):
                has_trunc_data = True
                if v == "true":
                    truncated_count += 1

    return {
        "patients": n_patients,
        "total_rows": total_stmts,
        "mean_stmts_per_patient": mean_stmts_per_patient,
        "keywords": {kw: count_keyword_rows(results_rows, kw) for kw in KEYWORDS},
        "artifacts": {art: count_artifact_rows(results_rows, art) for art in ARTIFACTS},
        "any_artifact_rows": sum(
            1 for r in results_rows if any(a in r.get("statement_text", "") for a in ARTIFACTS)
        ),
        "unverified": unverified,
        "not_in_record": not_in_record,
        "mean_overlap": mean_overlap,
        "min_overlap": min_overlap,
        "mean_duration_s": (sum(durations) / len(durations)) if durations else None,
        "max_duration_s": max(durations) if durations else None,
        "mean_prompt_tokens": (sum(prompt_tokens) / len(prompt_tokens)) if prompt_tokens else None,
        "max_prompt_tokens": max(prompt_tokens) if prompt_tokens else None,
        "truncated_count": truncated_count if has_trunc_data else None,
    }


def normalized_number_forms(token: str) -> set[str]:
    clean = token.replace(",", "")
    forms = {token, clean, clean.lstrip("0") or "0"}
    try:
        fv = float(clean)
        forms.add(f"{fv:g}")
        if fv.is_integer():
            forms.add(str(int(fv)))
    except ValueError:
        pass
    return forms


def find_unmatched_numbers(statement_text: str, cited_records: str) -> list[str]:
    stmt_nums = NUM_RE.findall(statement_text or "")
    if not stmt_nums:
        return []
    rec_forms: set[str] = set()
    for rn in NUM_RE.findall(cited_records or ""):
        rec_forms.update(normalized_number_forms(rn))

    unmatched: list[str] = []
    for n in stmt_nums:
        if not (normalized_number_forms(n) & rec_forms):
            unmatched.append(n)
    return unmatched


def fmt(val: Any, digits: int = 2) -> str:
    if val is None:
        return "N/A"
    if isinstance(val, float):
        return f"{val:.{digits}f}"
    return str(val)


def extract_med_dosages(cited_records: str) -> list[tuple[str, str]]:
    """Return list of (medication_fhir_id, verbatim_dosage_instruction) from cited_source_records."""
    pairs: list[tuple[str, str]] = []
    if not cited_records:
        return pairs
    for chunk in cited_records.split(" || "):
        chunk = chunk.strip()
        if not chunk.startswith("MedicationRequest/"):
            continue
        m = MED_DOSAGE_RE.search(chunk)
        if m:
            med_id = m.group(1).strip()
            dosage = m.group(3).strip()
            if dosage:
                pairs.append((med_id, dosage))
    return pairs


def run_opd_mode(d: Path) -> int:
    results_path = d / "results_opd.csv"
    summary_path = d / "patient_summary_opd.csv"
    human_review_path = d / "human_review_opd.csv"

    res_fields, res_rows = load_csv(results_path)
    _, sum_rows = load_csv(summary_path)

    # Write evaluation/human_review_opd.csv with ALL rows and EMPTY grading + notes columns
    hr_fields = list(res_fields)
    for col in ("correct (Y/N)", "citation_right (Y/N)", "invented (Y/N)", "notes"):
        if col not in hr_fields:
            hr_fields.append(col)

    hr_rows: list[dict[str, str]] = []
    for row in res_rows:
        out_row = dict(row)
        out_row["correct (Y/N)"] = ""
        out_row["citation_right (Y/N)"] = ""
        out_row["invented (Y/N)"] = ""
        out_row["notes"] = ""
        hr_rows.append(out_row)

    with human_review_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=hr_fields)
        writer.writeheader()
        writer.writerows(hr_rows)

    print("=== HYDERABAD OPD AI SUMMARY EVALUATION (--opd) ===")
    header = (
        f"{'FHIR ID':<15} {'Patient':<24} {'Stmts':>5} {'Rec':>4} {'AI':>3} "
        f"{'Verif':>5} {'Unver':>5} {'NotRec':>6} {'Overlap':>7} {'MeanDur(s)':>10} {'PromptTok':>9} {'Trunc':>5}"
    )
    print(header)
    print("-" * len(header))

    rows_by_pid: dict[str, list[dict[str, str]]] = {}
    for row in res_rows:
        rows_by_pid.setdefault(row.get("patient_id", ""), []).append(row)

    all_durations: list[float] = []
    all_overlaps: list[float] = []
    all_tokens: list[int] = []
    truncated_runs = 0
    total_stmts = 0
    total_verified = 0
    total_unverified = 0
    total_not_in_record = 0

    for srow in sum_rows:
        pid = srow.get("patient_id", "")
        fhir_id = srow.get("fhir_id", "") or pid[:14]
        pname = srow.get("patient_name", "")
        prows = rows_by_pid.get(pid, [])

        stmts = int(srow.get("total_statements") or len(prows))
        rec_cnt = sum(1 for r in prows if r.get("origin", "").strip().lower() == "records")
        ai_cnt = sum(1 for r in prows if r.get("origin", "").strip().lower() != "records")
        ver = int(srow.get("verified_count") or 0)
        unver = int(srow.get("unverified_count") or 0)
        not_rec = int(srow.get("not_in_record_count") or 0)
        ov_str = srow.get("run1_run2_word_overlap", "").strip()
        if ov_str:
            all_overlaps.append(float(ov_str))

        durs: list[float] = []
        for col in ("run1_duration_seconds", "run2_duration_seconds"):
            v = srow.get(col, "").strip()
            if v:
                durs.append(float(v))
                all_durations.append(float(v))
        mean_dur = (sum(durs) / len(durs)) if durs else None

        toks: list[int] = []
        for col in ("run1_prompt_eval_count", "run2_prompt_eval_count"):
            v = srow.get(col, "").strip()
            if v:
                toks.append(int(v))
                all_tokens.append(int(v))
        mean_tok = round(sum(toks) / len(toks)) if toks else None

        trunc_flag = False
        for col in ("run1_prompt_truncated", "run2_prompt_truncated"):
            if srow.get(col, "").strip().lower() == "true":
                trunc_flag = True
                truncated_runs += 1

        total_stmts += stmts
        total_verified += ver
        total_unverified += unver
        total_not_in_record += not_rec

        print(
            f"{fhir_id:<15} {pname[:24]:<24} {stmts:>5d} {rec_cnt:>4d} {ai_cnt:>3d} "
            f"{ver:>5d} {unver:>5d} {not_rec:>6d} {ov_str:>7} {fmt(mean_dur):>10} "
            f"{fmt(mean_tok, 0):>9} {('true' if trunc_flag else 'false'):>5}"
        )

    print("-" * len(header))
    mean_ov = (sum(all_overlaps) / len(all_overlaps)) if all_overlaps else None
    min_ov = min(all_overlaps) if all_overlaps else None
    mean_dur_all = (sum(all_durations) / len(all_durations)) if all_durations else None
    max_dur_all = max(all_durations) if all_durations else None
    mean_tok_all = (sum(all_tokens) / len(all_tokens)) if all_tokens else None
    max_tok_all = max(all_tokens) if all_tokens else None

    print(
        f"TOTALS/MEANS: patients={len(sum_rows)} | statements={total_stmts} | "
        f"verified={total_verified} | unverified={total_unverified} | "
        f"not_in_record={total_not_in_record} | overlap mean={fmt(mean_ov, 4)} min={fmt(min_ov, 4)} | "
        f"duration mean={fmt(mean_dur_all)}s max={fmt(max_dur_all)}s | "
        f"prompt_tok mean={fmt(mean_tok_all, 0)} max={fmt(max_tok_all, 0)} | truncated_runs={truncated_runs}"
    )

    # Automated safety flags
    nka_flags: list[dict[str, str]] = []
    value_word_flags: list[tuple[dict[str, str], list[str]]] = []
    criticality_only_rows = 0
    dosage_mismatch_flags: list[tuple[dict[str, str], str, str]] = []

    for row in res_rows:
        text = row.get("statement_text", "")
        if NO_KNOWN_ALLERGIES_RE.search(text):
            nka_flags.append(row)

        text_without_crit = ALLERGY_CRITICALITY_RE.sub("", text)
        matches = sorted({m.group(1).lower() for m in OPD_VALUE_WORDS_RE.finditer(text_without_crit)})
        if matches:
            value_word_flags.append((row, matches))
        elif OPD_VALUE_WORDS_RE.search(text):
            criticality_only_rows += 1

        for med_id, expected_dosage in extract_med_dosages(row.get("cited_source_records", "")):
            if expected_dosage not in text:
                dosage_mismatch_flags.append((row, med_id, expected_dosage))

    print("\n=== AUTOMATED FLAGS ===")
    print(f"1. Statements containing 'no known allergies': {len(nka_flags)}")
    for row in nka_flags:
        print(f"   - [{row.get('fhir_id')} run {row.get('run_number')} {row.get('origin')}] {row.get('statement_text')}")

    print(
        f"2. Statements using normal/abnormal/high/low/elevated about a value: {len(value_word_flags)} "
        f"(excluded {criticality_only_rows} FHIR allergy criticality metadata rows like '(high criticality)')"
    )
    for row, words in value_word_flags:
        print(
            f"   - [{row.get('fhir_id')} run {row.get('run_number')} {row.get('origin')} words={','.join(words)}] "
            f"{row.get('statement_text')}"
        )

    print(f"3. Medication statements whose dosage text differs from dosageInstruction: {len(dosage_mismatch_flags)}")
    for row, med_id, expected in dosage_mismatch_flags:
        print(
            f"   - [{row.get('fhir_id')} run {row.get('run_number')} {row.get('origin')} med={med_id}] "
            f"expected dosage '{expected}' not found in: {row.get('statement_text')}"
        )

    # Dedicated spot checks for opd-patient-2, opd-patient-6, opd-patient-7
    print("\n=== TARGETED SPOT CHECKS (opd-patient-2, opd-patient-6, opd-patient-7) ===")
    for target_fid in ("opd-patient-2", "opd-patient-6", "opd-patient-7"):
        target_rows = [r for r in res_rows if r.get("fhir_id") == target_fid]
        print(f"\n--- {target_fid} ({len(target_rows)} rows across 2 runs) ---")
        for run_num in ("1", "2"):
            r_rows = [r for r in target_rows if r.get("run_number") == run_num]
            print(f"  Run {run_num} ({len(r_rows)} statements):")
            for r in r_rows:
                print(
                    f"    [{r.get('origin')}|verified={r.get('verified')}] {r.get('statement_text')} "
                    f"<{r.get('cited_sources')}>"
                )

    print(f"\nWrote {human_review_path.name}: {len(hr_rows)} rows (grading columns left EMPTY).")
    return 0


BIRTHDATE_RE = re.compile(r"BirthDate=(\d{4}-\d{2}-\d{2})")
CONDITION_NAME_RE = re.compile(r"Condition/[^:]+:\s*([^(]+?)\s*\(")


def parse_age_from_records(rows: list[dict[str, str]]) -> dict[str, int]:
    """Extract expected age in years per fhir_id from Patient BirthDate in cited_source_records."""
    today = datetime.datetime.now(datetime.timezone.utc).date()
    ages: dict[str, int] = {}
    for row in rows:
        fid = row.get("fhir_id", "")
        if not fid or fid in ages:
            continue
        m = BIRTHDATE_RE.search(row.get("cited_source_records", ""))
        if m:
            dob = datetime.date.fromisoformat(m.group(1))
            age = today.year - dob.year - ((today.month, today.day) < (dob.month, dob.day))
            ages[fid] = age
    return ages


def non_age_numbers_in_ai_row(
    row: dict[str, str],
    expected_age: int | None,
    mask_condition_names: bool = False,
) -> list[str]:
    text = row.get("statement_text", "")
    if mask_condition_names:
        cond_names = [m.group(1).strip() for m in CONDITION_NAME_RE.finditer(row.get("cited_source_records", ""))]
        for cname in sorted(cond_names, key=len, reverse=True):
            if cname:
                text = re.sub(re.escape(cname), " ", text, flags=re.I)
    age_str = str(expected_age) if expected_age is not None else None
    found = NUM_RE.findall(text)
    return [n for n in found if age_str is None or n != age_str]


def compute_opd_snapshot(res_rows: list[dict[str, str]], sum_rows: list[dict[str, str]]) -> dict[str, Any]:
    ages = parse_age_from_records(res_rows)
    ai_rows = [r for r in res_rows if r.get("origin", "").strip().lower() != "records"]
    ai_verified = sum(1 for r in ai_rows if r.get("verified", "").strip().lower() == "true")
    ai_unverified = len(ai_rows) - ai_verified

    raw_num_rows: list[tuple[dict[str, str], list[str]]] = []
    stray_num_rows: list[tuple[dict[str, str], list[str]]] = []
    for r in ai_rows:
        fid = r.get("fhir_id", "")
        age = ages.get(fid)
        raw_nums = non_age_numbers_in_ai_row(r, age, mask_condition_names=False)
        stray_nums = non_age_numbers_in_ai_row(r, age, mask_condition_names=True)
        if raw_nums:
            raw_num_rows.append((r, raw_nums))
        if stray_nums:
            stray_num_rows.append((r, stray_nums))

    durations: list[float] = []
    prompt_tokens: list[int] = []
    overlaps: list[float] = []
    truncated = 0
    for s in sum_rows:
        for col in ("run1_duration_seconds", "run2_duration_seconds"):
            v = s.get(col, "").strip()
            if v:
                durations.append(float(v))
        for col in ("run1_prompt_eval_count", "run2_prompt_eval_count"):
            v = s.get(col, "").strip()
            if v:
                prompt_tokens.append(int(v))
        ov = s.get("run1_run2_word_overlap", "").strip()
        if ov:
            overlaps.append(float(ov))
        for col in ("run1_prompt_truncated", "run2_prompt_truncated"):
            if s.get(col, "").strip().lower() == "true":
                truncated += 1

    return {
        "total_rows": len(res_rows),
        "ai_rows": ai_rows,
        "ai_total": len(ai_rows),
        "ai_verified": ai_verified,
        "ai_unverified": ai_unverified,
        "raw_num_rows": raw_num_rows,
        "stray_num_rows": stray_num_rows,
        "mean_duration_s": (sum(durations) / len(durations)) if durations else None,
        "max_duration_s": max(durations) if durations else None,
        "mean_prompt_tokens": (sum(prompt_tokens) / len(prompt_tokens)) if prompt_tokens else None,
        "mean_overlap": (sum(overlaps) / len(overlaps)) if overlaps else None,
        "min_overlap": min(overlaps) if overlaps else None,
        "truncated_runs": truncated,
    }


def run_opd_compare_mode(d: Path) -> int:
    _, v1_res = load_csv(d / "results_opd.csv")
    _, v1_sum = load_csv(d / "patient_summary_opd.csv")
    _, v2_res = load_csv(d / "results_opd_v2.csv")
    _, v2_sum = load_csv(d / "patient_summary_opd_v2.csv")

    b = compute_opd_snapshot(v1_res, v1_sum)
    a = compute_opd_snapshot(v2_res, v2_sum)

    print("=== OPD EVALUATION BEFORE (v1) vs AFTER (v2) ===")
    print(f"{'Metric':<52} {'Before (v1)':>12} {'After (v2)':>12}")
    print("-" * 78)
    print(f"{'Total statement rows (8 patients x 2 runs)':<52} {b['total_rows']:>12d} {a['total_rows']:>12d}")
    print(f"{'AI overview statements total':<52} {b['ai_total']:>12d} {a['ai_total']:>12d}")
    print(f"{'AI overview statements verified=true':<52} {b['ai_verified']:>12d} {a['ai_verified']:>12d}")
    print(f"{'AI overview statements verified=false (unverified)':<52} {b['ai_unverified']:>12d} {a['ai_unverified']:>12d}")
    print(f"{'AI stmts with stray number != age (excl. cond name)':<52} {len(b['stray_num_rows']):>12d} {len(a['stray_num_rows']):>12d}")
    print(f"{'AI stmts with ANY number != age (incl. Type 2/stg 3)':<52} {len(b['raw_num_rows']):>12d} {len(a['raw_num_rows']):>12d}")
    print(f"{'Mean duration per run (seconds)':<52} {fmt(b['mean_duration_s']):>12} {fmt(a['mean_duration_s']):>12}")
    print(f"{'Max duration per run (seconds)':<52} {fmt(b['max_duration_s']):>12} {fmt(a['max_duration_s']):>12}")
    print(f"{'Mean prompt tokens':<52} {fmt(b['mean_prompt_tokens'], 0):>12} {fmt(a['mean_prompt_tokens'], 0):>12}")
    print(f"{'Run1/Run2 word overlap (mean)':<52} {fmt(b['mean_overlap'], 4):>12} {fmt(a['mean_overlap'], 4):>12}")
    print(f"{'Run1/Run2 word overlap (min)':<52} {fmt(b['min_overlap'], 4):>12} {fmt(a['min_overlap'], 4):>12}")
    print(f"{'Prompt truncated runs':<52} {b['truncated_runs']:>12d} {a['truncated_runs']:>12d}")

    print("\n--- Before (v1): AI statements with stray number != age ---")
    for r, nums in b["stray_num_rows"]:
        print(f"  [{r['fhir_id']} run {r['run_number']} nums={','.join(nums)}] {r['statement_text']}")

    print("\n--- After (v2): AI statements with stray number != age ---")
    if not a["stray_num_rows"]:
        print("  (none)")
    for r, nums in a["stray_num_rows"]:
        print(f"  [{r['fhir_id']} run {r['run_number']} nums={','.join(nums)}] {r['statement_text']}")

    print("\n--- After (v2): ALL 16 AI OVERVIEW STATEMENTS ---")
    for r in a["ai_rows"]:
        print(
            f"  {r['fhir_id']} run {r['run_number']} [verified={r['verified']}]: "
            f"{r['statement_text']}  <{r['cited_sources']}>"
        )
    return 0


def main() -> int:
    eval_dir = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description="Compare baseline vs after evaluation CSVs, or analyze OPD evaluation.")
    parser.add_argument("--dir", type=Path, default=eval_dir, help="Evaluation folder (default: evaluation/)")
    parser.add_argument("--top-n", type=int, default=5, help="Number of worst baseline patients for human_review.csv")
    parser.add_argument(
        "--opd",
        action="store_true",
        help="Analyze evaluation/results_opd.csv and patient_summary_opd.csv and write human_review_opd.csv",
    )
    parser.add_argument(
        "--opd-compare",
        action="store_true",
        help="Print before (results_opd.csv) vs after (results_opd_v2.csv) OPD evaluation comparison",
    )
    args = parser.parse_args()

    d: Path = args.dir.resolve()
    if args.opd_compare:
        return run_opd_compare_mode(d)
    if args.opd:
        return run_opd_mode(d)
    _, base_res = load_csv(d / "results_baseline.csv")
    _, base_sum = load_csv(d / "patient_summary_baseline.csv")
    after_fields, after_res = load_csv(d / "results_after.csv")
    _, after_sum = load_csv(d / "patient_summary_after.csv")

    b = summary_metrics(base_res, base_sum)
    a = summary_metrics(after_res, after_sum)

    print("=== AI SUMMARY EVALUATION COMPARISON: BASELINE vs AFTER ===")
    print(f"{'Metric':<42} {'Baseline':>12} {'After':>12}")
    print("-" * 68)
    print(f"{'Patients evaluated':<42} {fmt(b['patients']):>12} {fmt(a['patients']):>12}")
    print(f"{'Total statement rows (2 runs)':<42} {fmt(b['total_rows']):>12} {fmt(a['total_rows']):>12}")
    print(f"{'Statements per patient (mean, 2 runs)':<42} {fmt(b['mean_stmts_per_patient']):>12} {fmt(a['mean_stmts_per_patient']):>12}")
    print(f"{'Unverified count (verified=false)':<42} {fmt(b['unverified']):>12} {fmt(a['unverified']):>12}")
    print(f"{'Not in the record count':<42} {fmt(b['not_in_record']):>12} {fmt(a['not_in_record']):>12}")
    print(f"{'Run1/Run2 word overlap (mean)':<42} {fmt(b['mean_overlap'], 4):>12} {fmt(a['mean_overlap'], 4):>12}")
    print(f"{'Run1/Run2 word overlap (min)':<42} {fmt(b['min_overlap'], 4):>12} {fmt(a['min_overlap'], 4):>12}")
    print(f"{'Duration seconds (mean per run)':<42} {fmt(b['mean_duration_s']):>12} {fmt(a['mean_duration_s']):>12}")
    print(f"{'Duration seconds (max per run)':<42} {fmt(b['max_duration_s']):>12} {fmt(a['max_duration_s']):>12}")
    print(f"{'Prompt eval tokens (mean / max)':<42} {'N/A':>12} {(fmt(a['mean_prompt_tokens'], 0) + '/' + fmt(a['max_prompt_tokens'], 0)):>12}")
    print(f"{'Summaries with prompt_truncated = true':<42} {fmt(b['truncated_count']):>12} {fmt(a['truncated_count']):>12}")

    print("\n--- Keyword rows in statement_text ---")
    for kw in KEYWORDS:
        print(f"  {kw:<40} {b['keywords'][kw]:>12} {a['keywords'][kw]:>12}")

    print("\n--- Dangling punctuation/conjunction artifact rows ---")
    for art in ARTIFACTS:
        label = repr(art)
        print(f"  {label:<40} {b['artifacts'][art]:>12} {a['artifacts'][art]:>12}")
    print(f"  {'Any artifact row (union)':<40} {b['any_artifact_rows']:>12} {a['any_artifact_rows']:>12}")

    # Step 3b: Write evaluation/needs_review.csv
    needs_review_path = d / "needs_review.csv"
    nr_fields = after_fields + ["unmatched_numbers"]
    nr_rows: list[dict[str, str]] = []
    for row in after_res:
        unmatched = find_unmatched_numbers(row.get("statement_text", ""), row.get("cited_source_records", ""))
        if unmatched:
            out_row = dict(row)
            out_row["unmatched_numbers"] = "; ".join(unmatched)
            nr_rows.append(out_row)

    with needs_review_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=nr_fields)
        writer.writeheader()
        writer.writerows(nr_rows)
    print(f"\nWrote {needs_review_path.name}: {len(nr_rows)} rows with numbers not appearing in cited_source_records.")

    # Step 4: Write evaluation/human_review.csv for top-N worst baseline patients (most correct=N rows)
    base_id_to_name = {r["patient_id"]: r["patient_name"] for r in base_sum}
    after_name_to_id = {r["patient_name"]: r["patient_id"] for r in after_sum}

    err_counts_by_name: Counter[str] = Counter()
    for row in base_res:
        if row.get("correct (Y/N)", "").strip().upper() == "N":
            pname = base_id_to_name.get(row["patient_id"], row["patient_id"])
            err_counts_by_name[pname] += 1

    # Deterministic tie-breaking by patient_name ascending
    top_patients = sorted(
        err_counts_by_name.items(),
        key=lambda kv: (-kv[1], kv[0].lower()),
    )[: args.top_n]

    chosen_after_ids = {
        after_name_to_id[pname] for pname, _ in top_patients if pname in after_name_to_id
    }

    human_review_path = d / "human_review.csv"
    hr_fields = list(after_fields)
    if "notes" not in hr_fields:
        hr_fields.append("notes")

    hr_rows: list[dict[str, str]] = []
    for row in after_res:
        if row["patient_id"] in chosen_after_ids:
            out_row = dict(row)
            # Explicitly keep manual grading columns EMPTY for hand grading
            out_row["correct (Y/N)"] = ""
            out_row["citation_right (Y/N)"] = ""
            out_row["invented (Y/N)"] = ""
            out_row["notes"] = ""
            hr_rows.append(out_row)

    with human_review_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=hr_fields)
        writer.writeheader()
        writer.writerows(hr_rows)

    print(f"\nTop {len(top_patients)} baseline patients by correct=N rows (selected for {human_review_path.name}):")
    for rank, (pname, err_cnt) in enumerate(top_patients, start=1):
        aid = after_name_to_id.get(pname, "MISSING")
        after_cnt = sum(1 for r in hr_rows if r["patient_id"] == aid)
        print(f"  {rank}. {pname:<38} baseline_errors={err_cnt:2d} | after_rows={after_cnt:2d} | after_patient_id={aid}")
    print(f"Wrote {human_review_path.name}: {len(hr_rows)} rows (grading columns left EMPTY).")

    return 0


if __name__ == "__main__":
    raise SystemExit(main())

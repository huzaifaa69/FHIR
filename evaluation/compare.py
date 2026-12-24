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
import re
from collections import Counter
from pathlib import Path
from typing import Any

KEYWORDS = ["ambulance", "admitted", "elevated", "normal", "high", "low"]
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


def main() -> int:
    eval_dir = Path(__file__).resolve().parent
    parser = argparse.ArgumentParser(description="Compare baseline vs after evaluation CSVs.")
    parser.add_argument("--dir", type=Path, default=eval_dir, help="Evaluation folder (default: evaluation/)")
    parser.add_argument("--top-n", type=int, default=5, help="Number of worst baseline patients for human_review.csv")
    args = parser.parse_args()

    d: Path = args.dir.resolve()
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

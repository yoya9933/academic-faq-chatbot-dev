#!/usr/bin/env python3
"""Summarize manually reviewed FAQ answers; never infer accuracy from HTTP success."""
import argparse
import csv
import json
from pathlib import Path

YES = {"yes", "y", "1", "正確", "有"}
NO = {"no", "n", "0", "錯誤", "無"}


def parse_rating(value: str) -> bool | None:
    value = (value or "").strip().lower()
    if not value:
        return None
    if value in YES:
        return True
    if value in NO:
        return False
    raise ValueError(f"invalid rating {value!r}; use yes/no or leave blank")


def summarize(rows: list[dict]) -> dict:
    correct, grounded = [], []
    ungraded, errors = 0, 0
    for row in rows:
        if row.get("error"):
            errors += 1
            continue
        quality = parse_rating(row.get("human_correct", ""))
        evidence = parse_rating(row.get("human_grounded", ""))
        if quality is None or evidence is None:
            ungraded += 1
            continue
        correct.append(quality)
        grounded.append(evidence)

    return {
        "total_questions": len(rows),
        "transport_errors": errors,
        "fully_graded": len(correct),
        "ungraded": ungraded,
        "correct_answers": sum(correct),
        "grounded_answers": sum(grounded),
        "accuracy_among_graded": round(sum(correct) / len(correct), 4) if correct else None,
        "grounded_rate_among_graded": round(sum(grounded) / len(grounded), 4) if grounded else None,
        "note": "Only human ratings are scored; review coverage must be checked separately.",
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Summarize manually graded FAQ CSV results")
    parser.add_argument("review_csv", type=Path, help="CSV exported from make100.py")
    parser.add_argument("--require-complete", action="store_true",
                        help="exit nonzero if any question is ungraded or errored")
    args = parser.parse_args()
    with args.review_csv.open(encoding="utf-8-sig", newline="") as handle:
        rows = list(csv.DictReader(handle))
    summary = summarize(rows)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    if args.require_complete and (summary["ungraded"] or summary["transport_errors"]):
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env python3
"""Evaluate a running FAQ chatbot and export Markdown, CSV and JSON reviews.

No third-party Python package is required. Response coverage is NOT accuracy.
"""
import argparse
import csv
import json
import math
import sys
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
from pathlib import Path
from urllib.request import Request, urlopen

ABSTAIN_METHODS = {"UnknownSource", "NoEvidence", "NoMatch", "ManualReview", "LLMRefusal"}
REVIEW_COLUMNS = [
    "index", "source", "question", "reply", "retrieval_method",
    "reference_ids", "reference_count", "elapsed_ms", "error",
    "human_correct", "human_grounded", "human_notes",
]


def load_questions(path: str) -> list[str]:
    lines = Path(path).read_text(encoding="utf-8").splitlines()
    return [line.strip() for line in lines if line.strip() and not line.lstrip().startswith("#")]


def ask(base_url: str, source: str, idx: int, question: str) -> dict:
    row = {
        "index": idx + 1, "source": source, "question": question, "reply": "",
        "retrieval_method": "", "reference_ids": "", "reference_count": 0,
        "elapsed_ms": 0, "error": "", "human_correct": "",
        "human_grounded": "", "human_notes": "",
    }
    body = json.dumps({"message": question, "source": source}, ensure_ascii=False).encode("utf-8")
    request = Request(
        base_url.rstrip("/") + "/chat", data=body,
        headers={"Content-Type": "application/json; charset=utf-8"}, method="POST",
    )
    started = time.perf_counter()
    try:
        with urlopen(request, timeout=120) as response:
            payload = json.loads(response.read().decode("utf-8"))
        if not isinstance(payload, dict) or not isinstance(payload.get("reply"), str):
            raise ValueError("unexpected chat response JSON")
        sources = payload.get("sources") or []
        if not isinstance(sources, list):
            raise ValueError("unexpected sources field")
        ids = [source["id"] for source in sources if isinstance(source, dict)
               and isinstance(source.get("id"), str)]
        row.update(
            reply=payload["reply"],
            retrieval_method=str(payload.get("retrievalMethod") or ""),
            reference_ids=";".join(ids),
            reference_count=len(ids),
        )
    except Exception as exc:
        row["error"] = str(exc)
    finally:
        row["elapsed_ms"] = round((time.perf_counter() - started) * 1000)
    return row


def percentile(values: list[int], fraction: float) -> int | None:
    if not values:
        return None
    ordered = sorted(values)
    return ordered[max(0, math.ceil(fraction * len(ordered)) - 1)]


def summarize(rows: list[dict]) -> dict:
    successful = [row for row in rows if not row["error"]]
    elapsed = [row["elapsed_ms"] for row in successful]
    refusals = [
        row for row in successful
        if row["retrieval_method"] in ABSTAIN_METHODS
        or row["reply"].strip() == "不確定，請聯絡系辦"
    ]
    return {
        "requests": len(rows),
        "successful_http_responses": len(successful),
        "transport_or_response_errors": len(rows) - len(successful),
        "refusals_including_manual_review": len(refusals),
        "policy_review_required": sum(
            row["retrieval_method"] == "ManualReview" for row in successful
        ),
        "responses_with_faq_references": sum(row["reference_count"] > 0 for row in successful),
        "response_latency_ms": {
            "p50": percentile(elapsed, 0.50),
            "p95": percentile(elapsed, 0.95),
            "max": max(elapsed) if elapsed else None,
        },
        "reviewed_correctness_count": 0,
        "note": "Transport/retrieval metrics only. Grade CSV manually for accuracy.",
    }


def spreadsheet_safe(value):
    value = str(value)
    if value.lstrip().startswith(("=", "+", "-", "@")):
        return "'" + value
    return value


def write_reports(rows: list[dict], output: Path, base_url: str, source: str) -> dict:
    output.parent.mkdir(parents=True, exist_ok=True)
    summary = summarize(rows)
    created = datetime.now().astimezone().isoformat(timespec="seconds")

    lines = [
        f"# FAQ Chatbot — {len(rows)} 題問答紀錄",
        "", f"- 產生時間：{created}", f"- 測試端點：{base_url}",
        f"- 資料來源：{source}", "- 注意：此報告尚未人工評分，不能稱為準確率。",
        "", "## 執行統計", "", "~~~json",
        json.dumps(summary, ensure_ascii=False, indent=2), "~~~", "",
    ]
    for row in rows:
        lines.extend([f"## Q{row['index']}. {row['question']}", ""])
        if row["error"]:
            lines.append(f"**執行錯誤**：{row['error']}")
        else:
            lines.append(f"**回答**：{row['reply']}")
            lines.append(f"**檢索模式**：{row['retrieval_method']}")
            lines.append(f"**FAQ IDs**：{row['reference_ids'] or '無'}")
        lines.extend([f"**回應耗時**：{row['elapsed_ms']} ms", "",
                      "**人工正確性／有據性**：待評分", "", "---", ""])
    output.write_text("\n".join(lines), encoding="utf-8")

    with output.with_suffix(".csv").open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=REVIEW_COLUMNS)
        writer.writeheader()
        writer.writerows(
            {key: spreadsheet_safe(row.get(key, "")) for key in REVIEW_COLUMNS}
            for row in rows
        )

    output.with_suffix(".json").write_text(json.dumps({
        "generated_at": created, "base_url": base_url, "source": source, "summary": summary
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description="Run FAQ Q&A and export a human review sheet")
    parser.add_argument("--url", default="http://localhost:28081", help="chatbot base URL")
    parser.add_argument("--out", default="review_100.md", help="Markdown output (CSV/JSON share stem)")
    parser.add_argument("--source", default="彈性學制辦公室")
    parser.add_argument("--questions", default="scripts/questions/flexible.txt")
    parser.add_argument("--workers", type=int, default=1, help="concurrent requests (default: 1)")
    args = parser.parse_args()
    if args.workers < 1:
        parser.error("--workers must be at least 1")
    questions = load_questions(args.questions)
    if not questions:
        parser.error("questions file has no usable questions")

    print(f"Endpoint: {args.url}/chat | Source: {args.source} | Questions: {len(questions)}")
    print(f"Concurrent requests: {args.workers}")
    results = [None] * len(questions)
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = {pool.submit(ask, args.url, args.source, i, question): i
                   for i, question in enumerate(questions)}
        for count, future in enumerate(as_completed(futures), start=1):
            row = future.result()
            results[row["index"] - 1] = row
            status = "ERROR" if row["error"] else "OK"
            print(f"[{count}/{len(questions)}] {status} Q{row['index']}: {row['elapsed_ms']}ms")

    summary = write_reports(results, Path(args.out), args.url, args.source)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    output = Path(args.out)
    print(f"Review files: {output} / {output.with_suffix('.csv')} / {output.with_suffix('.json')}")
    return 1 if summary["transport_or_response_errors"] else 0


if __name__ == "__main__":
    sys.exit(main())

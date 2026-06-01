#!/usr/bin/env python3
"""Clean crawled pages into retrieval-friendly documents using Ollama."""

from __future__ import annotations

import argparse
import json
import os
import re
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any


DEFAULT_MODEL = os.getenv("OLLAMA_CLEAN_MODEL", os.getenv("OLLAMA_MODEL", "llama3.2"))
DEFAULT_OLLAMA_URL = os.getenv("OLLAMA_BASE_URL", "http://localhost:11434").rstrip("/")


def clean_prompt(page: dict[str, Any], source_name: str) -> str:
    text = page.get("text", "")
    return f"""
你是大學教務網站資料清洗器。請只根據輸入頁面內容，整理成可供 FAQ/RAG 檢索的繁體中文 JSON。

規則：
1. 不要新增頁面沒有的政策、期限、文件、費用或承辦單位。
2. 移除選單、頁尾、登入提示、圖片瀏覽器文字、重複導覽文字。
3. 保留學生可能會問到的事實、流程、限制、聯絡資訊、日期。
4. 若頁面主要是導覽或內容不足，summary 可以簡短，facts 可為空陣列。
5. 輸出必須是嚴格 JSON，不要 markdown。

輸出格式：
{{
  "title": "頁面標題",
  "summary": "一段 80 到 200 字摘要",
  "facts": ["可直接引用的重點"],
  "suggested_questions": ["學生可能會問的問題"],
  "contacts": ["電話、信箱或辦公資訊，沒有則空陣列"]
}}

來源單位：{source_name}
URL：{page.get("url", "")}
原標題：{page.get("title", "")}
頁面文字：
{text[:9000]}
""".strip()


def call_ollama(prompt: str, model: str, ollama_url: str, timeout: int) -> dict[str, Any]:
    payload = {
        "model": model,
        "prompt": prompt,
        "stream": False,
        "format": "json",
        "options": {
            "temperature": 0,
            "num_predict": 900,
        },
    }
    data = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        f"{ollama_url}/api/generate",
        data=data,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=timeout) as response:
        generated = json.loads(response.read().decode("utf-8")).get("response", "")
    return parse_json_object(generated)


def parse_json_object(text: str) -> dict[str, Any]:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*", "", cleaned)
        cleaned = re.sub(r"\s*```$", "", cleaned)
    try:
        return json.loads(cleaned)
    except json.JSONDecodeError:
        match = re.search(r"\{.*\}", cleaned, re.DOTALL)
        if not match:
            raise
        return json.loads(match.group(0))


def fallback_clean(page: dict[str, Any]) -> dict[str, Any]:
    lines = [
        line.strip()
        for line in page.get("text", "").splitlines()
        if line.strip() and len(line.strip()) > 3
    ]
    title = page.get("title") or (lines[0] if lines else page.get("url", ""))
    body = " ".join(lines[:12])
    return {
        "title": title,
        "summary": body[:350],
        "facts": lines[:10],
        "suggested_questions": [],
        "contacts": [
            line
            for line in lines
            if "@" in line or "TEL" in line.upper() or "電話" in line or "分機" in line
        ][:5],
    }


def normalize_cleaned(cleaned: dict[str, Any], page: dict[str, Any], source: dict[str, Any]) -> dict[str, Any]:
    return {
        "id": page.get("id"),
        "source": source.get("name"),
        "source_id": source.get("id"),
        "url": page.get("url"),
        "title": str(page.get("title") or cleaned.get("title") or "").strip(),
        "summary": str(cleaned.get("summary") or "").strip(),
        "facts": list_or_empty(cleaned.get("facts")),
        "suggested_questions": list_or_empty(cleaned.get("suggested_questions")),
        "contacts": list_or_empty(cleaned.get("contacts")),
        "crawled_at": page.get("crawled_at"),
    }


def list_or_empty(value: Any) -> list[str]:
    if not isinstance(value, list):
        return []
    return [str(item).strip() for item in value if str(item).strip()]


def is_low_quality_cleaned(cleaned: dict[str, Any], page: dict[str, Any]) -> bool:
    summary = str(cleaned.get("summary") or "").strip()
    facts = list_or_empty(cleaned.get("facts"))
    questions = list_or_empty(cleaned.get("suggested_questions"))
    title = str(cleaned.get("title") or "").strip()
    page_title = str(page.get("title") or "").strip()

    if len(summary) < 20:
        return True
    if not facts and questions and len(set(questions)) <= 1:
        return True
    if page_title and title and character_overlap(title, page_title) < 0.15:
        return True
    return False


def character_overlap(left: str, right: str) -> float:
    left_chars = {char for char in left if not char.isspace()}
    right_chars = {char for char in right if not char.isspace()}
    if not left_chars or not right_chars:
        return 0.0
    return len(left_chars & right_chars) / max(len(left_chars), 1)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Clean crawler output through Ollama.")
    parser.add_argument("--in", dest="input", default="data/crawled/cid-acad.raw.json")
    parser.add_argument("--out", default="data/crawled/cid-acad.clean.json")
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--ollama-url", default=DEFAULT_OLLAMA_URL)
    parser.add_argument("--timeout", type=int, default=90)
    parser.add_argument("--fallback-on-error", action="store_true")
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    raw = json.loads(Path(args.input).read_text(encoding="utf-8"))
    source = raw.get("source", {})
    documents = []
    errors = []

    for page in raw.get("pages", []):
        try:
            cleaned = call_ollama(
                clean_prompt(page, source.get("name", "")),
                args.model,
                args.ollama_url,
                args.timeout,
            )
            if is_low_quality_cleaned(cleaned, page):
                raise ValueError("LLM cleaning output failed quality checks")
        except (urllib.error.URLError, TimeoutError, json.JSONDecodeError, OSError, ValueError) as exception:
            if not args.fallback_on_error:
                raise
            errors.append({"url": page.get("url"), "error": str(exception)})
            cleaned = fallback_clean(page)
        documents.append(normalize_cleaned(cleaned, page, source))

    output = {
        "source": source,
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "model": args.model,
        "documents": documents,
        "errors": errors,
    }
    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(output, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {len(documents)} cleaned documents to {out_path}")


if __name__ == "__main__":
    main()

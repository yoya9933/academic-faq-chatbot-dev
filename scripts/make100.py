#!/usr/bin/env python3
"""
送出問題給 FAQ chatbot，輸出 Q&A markdown 供同事 review。
用法：python3 scripts/make100.py [--url http://localhost:8081] [--out review_100.md]
          [--source 彈性學制辦公室] [--questions scripts/questions/flexible.txt]
          [--workers 4]
"""

import argparse
import sys
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime
from pathlib import Path

try:
    import requests
except ImportError:
    print("缺少 requests，請先執行：pip install requests", file=sys.stderr)
    sys.exit(1)


def load_questions(path: str) -> list[str]:
    lines = Path(path).read_text(encoding="utf-8").splitlines()
    return [l.strip() for l in lines if l.strip() and not l.startswith("#")]


def ask(session: requests.Session, base_url: str, source: str, idx: int, question: str):
    url = f"{base_url}/chat"
    try:
        resp = session.post(url, json={"message": question, "source": source}, timeout=120)
        resp.raise_for_status()
        data = resp.json()
        return idx, question, data.get("reply", ""), data.get("retrievalMethod", ""), None
    except Exception as e:
        return idx, question, "", "", str(e)


def render_markdown(results: list, base_url: str, source: str) -> str:
    lines = [
        f"# FAQ Chatbot — {len(results)} 題評測報告",
        f"",
        f"- **產生時間**：{datetime.now().strftime('%Y-%m-%d %H:%M:%S')}",
        f"- **系統位址**：{base_url}",
        f"- **資料來源**：{source}",
        f"- **題目數量**：{len(results)}",
        f"",
        "---",
        "",
    ]
    for idx, question, reply, method, error in results:
        lines.append(f"## Q{idx + 1}. {question}")
        lines.append("")
        if error:
            lines.append(f"> ⚠️ **錯誤**：{error}")
        else:
            lines.append(f"**A**：{reply}")
            if method:
                lines.append(f"")
                lines.append(f"*檢索方式：{method}*")
        lines.append("")
        lines.append("---")
        lines.append("")
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description="送出問題給 FAQ chatbot 並輸出 markdown")
    parser.add_argument("--url", default="http://localhost:8081", help="chatbot base URL")
    parser.add_argument("--out", default="review_100.md", help="輸出檔案名稱")
    parser.add_argument("--source", default="彈性學制辦公室", help="FAQ 資料來源")
    parser.add_argument("--questions", default="scripts/questions/flexible.txt", help="題目檔案路徑")
    parser.add_argument("--workers", type=int, default=3, help="並行 worker 數（預設 3）")
    args = parser.parse_args()

    questions = load_questions(args.questions)
    total = len(questions)

    print(f"目標：{args.url}/chat")
    print(f"來源：{args.source}")
    print(f"題數：{total}")
    print(f"並行：{args.workers} workers")
    print()

    results = [None] * total
    done = 0

    with requests.Session() as session, ThreadPoolExecutor(max_workers=args.workers) as pool:
        futures = {
            pool.submit(ask, session, args.url, args.source, i, q): i
            for i, q in enumerate(questions)
        }
        for future in as_completed(futures):
            idx, question, reply, method, error = future.result()
            results[idx] = (idx, question, reply, method, error)
            done += 1
            status = "✗" if error else "✓"
            print(f"[{done:3d}/{total}] {status} Q{idx + 1:3d}. {question[:40]}{'...' if len(question) > 40 else ''}")

    md = render_markdown(results, args.url, args.source)
    with open(args.out, "w", encoding="utf-8") as f:
        f.write(md)

    errors = sum(1 for r in results if r[4])
    print()
    print(f"完成！成功 {total - errors} 題，失敗 {errors} 題")
    print(f"輸出：{args.out}")


if __name__ == "__main__":
    main()

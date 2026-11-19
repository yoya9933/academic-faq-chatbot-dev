#!/usr/bin/env python3
"""Validate FAQ data shape, not policy truth, with the Python standard library."""
import json
from collections import Counter
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources"
SOURCES = {
    "faqs.json": {"彈性學制辦公室", "註冊組"},
    "cid-acad-faqs.json": {"課務組"},
    "pe-acad-faqs.json": {"體育室"},
    "adms-acad-faqs.json": {"綜合業務組"},
}


def main():
    errors, warnings, ids = [], [], set()
    counts = Counter()
    for filename, allowed_sources in SOURCES.items():
        try:
            entries = json.loads((ROOT / filename).read_text(encoding="utf-8"))
        except (OSError, ValueError) as exc:
            errors.append(f"{filename}: cannot read JSON: {exc}")
            continue
        if not isinstance(entries, list):
            errors.append(f"{filename}: expected a JSON array")
            continue

        for pos, faq in enumerate(entries, start=1):
            where = f"{filename} #{pos}"
            if not isinstance(faq, dict):
                errors.append(f"{where}: entry must be an object")
                continue
            for field in ("id", "source", "question", "answer"):
                if not isinstance(faq.get(field), str) or not faq[field].strip():
                    errors.append(f"{where}: missing {field}")
            faq_id = faq.get("id")
            if not isinstance(faq_id, str) or not faq_id:
                continue
            if faq_id in ids:
                errors.append(f"{where}: duplicate ID {faq_id}")
            ids.add(faq_id)

            source = faq.get("source")
            if source not in allowed_sources:
                errors.append(f"{where}: unexpected source {source!r}")
            else:
                counts[source] += 1

            keywords = faq.get("keywords")
            if not isinstance(keywords, list) or not all(
                isinstance(x, str) and x.strip() for x in keywords
            ):
                errors.append(f"{where}: keywords must contain strings")

            links = faq.get("links", [])
            if not isinstance(links, list):
                errors.append(f"{where}: links must be a list")
                continue
            if not links:
                warnings.append(f"{faq_id}: no source link")
            for link in links:
                if not isinstance(link, dict) or not all(
                    isinstance(link.get(k), str) and link[k].strip()
                    for k in ("label", "url")
                ):
                    errors.append(f"{faq_id}: malformed link")
                    continue
                parsed = urlparse(link["url"])
                if parsed.scheme not in ("https", "http") or not parsed.netloc:
                    errors.append(f"{faq_id}: invalid link URL")
                elif parsed.scheme != "https":
                    warnings.append(f"{faq_id}: HTTP link needs review")

    for source, count in sorted(counts.items()):
        print(f"{source}: {count} FAQs")
    print(f"Total: {sum(counts.values())} FAQs")
    print(f"Warnings: {len(warnings)}")
    for item in warnings:
        print(f"WARN: {item}")
    for item in errors:
        print(f"ERROR: {item}")
    return 1 if errors else 0


if __name__ == "__main__":
    raise SystemExit(main())

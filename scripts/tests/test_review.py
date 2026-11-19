"""Standard-library unit tests for FAQ evaluation and human grading tools."""
import csv
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import make100  # noqa: E402
import score_review  # noqa: E402


def row(index, **overrides):
    result = {
        "index": index, "source": "彈性學制辦公室", "question": "校學士是什麼？",
        "reply": "請參考官方規定", "retrieval_method": "BM25",
        "reference_ids": "Q0", "reference_count": 1, "elapsed_ms": 100,
        "error": "", "human_correct": "", "human_grounded": "", "human_notes": "",
    }
    result.update(overrides)
    return result


class FakeResponse:
    def __init__(self, data):
        self.data = json.dumps(data, ensure_ascii=False).encode("utf-8")

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        return False

    def read(self):
        return self.data


class ReportTests(unittest.TestCase):
    def test_percentiles_include_tail_and_empty(self):
        self.assertIsNone(make100.percentile([], 0.95))
        self.assertEqual(make100.percentile([10, 20, 30, 40], 0.50), 20)
        self.assertEqual(make100.percentile([10, 20, 30, 40], 0.95), 40)

    def test_summary_distinguishes_transport_success_from_accuracy(self):
        summary = make100.summarize([
            row(1),
            row(2, reply="不確定，請聯絡系辦",
                retrieval_method="NoEvidence", reference_ids="", reference_count=0),
            row(3, error="timeout"),
        ])
        self.assertEqual(summary["successful_http_responses"], 2)
        self.assertEqual(summary["transport_or_response_errors"], 1)
        self.assertEqual(summary["refusals_including_manual_review"], 1)
        self.assertEqual(summary["responses_with_faq_references"], 1)
        self.assertEqual(summary["reviewed_correctness_count"], 0)

    def test_http_client_captures_references(self):
        with patch.object(make100, "urlopen", return_value=FakeResponse({
            "reply": "可以", "retrievalMethod": "Hybrid",
            "sources": [{"id": "Q0"}, {"id": "Q1"}],
        })):
            result = make100.ask("http://localhost:28081", "彈性學制辦公室", 0, "校學士")
        self.assertEqual(result["reference_ids"], "Q0;Q1")
        self.assertEqual(result["reference_count"], 2)
        self.assertEqual(result["error"], "")

    def test_writes_csv_and_summary_without_fabricating_accuracy(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "review_100.md"
            make100.write_reports([row(1)], path, "http://localhost:28081", "彈性學制辦公室")
            with path.with_suffix(".csv").open(encoding="utf-8-sig", newline="") as handle:
                rows = list(csv.DictReader(handle))
            summary = json.loads(path.with_suffix(".json").read_text(encoding="utf-8"))
            self.assertEqual(rows[0]["human_correct"], "")
            self.assertEqual(rows[0]["reference_ids"], "Q0")
            self.assertNotIn("accuracy", summary["summary"])
            self.assertIn("待評分", path.read_text(encoding="utf-8"))

    def test_csv_formula_is_escaped(self):
        self.assertEqual(make100.spreadsheet_safe("=SUM(1,1)"), "'=SUM(1,1)")
        self.assertEqual(make100.spreadsheet_safe("普通文字"), "普通文字")


class HumanGradingTests(unittest.TestCase):
    def test_only_explicit_human_ratings_are_scored(self):
        scored = score_review.summarize([
            row(1, human_correct="yes", human_grounded="yes"),
            row(2, human_correct="no", human_grounded="yes"),
            row(3),
            row(4, error="timeout"),
        ])
        self.assertEqual(scored["fully_graded"], 2)
        self.assertEqual(scored["ungraded"], 1)
        self.assertEqual(scored["transport_errors"], 1)
        self.assertEqual(scored["accuracy_among_graded"], 0.5)

    def test_rejects_invalid_human_ratings(self):
        with self.assertRaises(ValueError):
            score_review.parse_rating("looks good")


if __name__ == "__main__":
    unittest.main()

"""Regression checks require only the standard library and bundled reports."""
import json
from pathlib import Path
import tempfile
import unittest

from report import ROOT, flags, restore, stat, summarize

SOURCE = ROOT / "docs/learning/15-results.json"
DASHBOARD = ROOT / "web/src/evaluation16.json"


class ReportTests(unittest.TestCase):
    def setUp(self):
        self.report = json.loads(DASHBOARD.read_text(encoding="utf8"))
        self.rows = self.report["details"]

    def test_report_aggregates(self):
        self.assertEqual(summarize(self.rows), self.report["summary"])
        self.assertEqual(self.report["summary"]["questions"], 16)
        self.assertEqual(self.report["summary"]["retrieved"], 10)
        self.assertEqual(stat([None, 0, 1]), {"value": 0.5, "n": 2})
        self.assertIsNone(stat([])["value"])

    def test_only_known_public_documents(self):
        data = json.loads(SOURCE.read_text(encoding="utf8"))
        data["details"][0]["documents"] = ["unknown.txt"]
        with tempfile.TemporaryDirectory() as d:
            path = Path(d)/"report.json"
            path.write_text(json.dumps(data), encoding="utf8")
            with self.assertRaises((KeyError, ValueError)):
                restore(path)

    def test_missing_retrieval_and_refusal(self):
        for row in self.rows:
            if not row["expected"]:
                self.assertIsNone(row["precision"])
                self.assertIsNone(row["recall"])
            if not row["contexts"]:
                self.assertEqual(row["predictions"], [])
                if row["expected"]:
                    self.assertEqual((row["precision"], row["recall"]), (0, 0))
            for p in row["predictions"]:
                if p["status"] == "refused":
                    self.assertIsNone(p["faith"])
                    self.assertIsNone(p["relevance"])
                    self.assertEqual(p["flags"], [])

    def test_original_cases_and_trace(self):
        for orig, row in zip(restore(SOURCE), self.rows, strict=True):
            self.assertEqual(orig["contexts"], row["contexts"])
            self.assertEqual(orig["text"], row["text"])
            for p in row["predictions"]:
                if p["faith"] is None:
                    continue
                statements, judgements = p["faithTrace"]
                self.assertEqual(len(statements["statements"]), len(judgements["statements"]))
                votes = [s["verdict"] for s in judgements["statements"]]
                self.assertTrue(set(votes) <= {0, 1})
                self.assertAlmostEqual(p["faith"], sum(votes)/len(votes), places=4)
                self.assertEqual(p["flags"], flags(p["output"], row["contexts"], row["expected"], p["faith"]))

    def test_unsupported_number_despite_high_faithfulness(self):
        issues = flags("30天", ["到期前三天可申请。"], None, 1)
        self.assertIn("原文未见数字 30天", issues)
        self.assertIn("无答案题仍作答", issues)
        self.assertTrue(flags("30元", ["30天"], "30天", 1))
        self.assertFalse(flags("30天", ["30天"], "30天", 1))

    def test_verbatim_can_still_be_irrelevant(self):
        text = "尾款支付时间以订单页提示为准。"
        self.assertEqual(flags(text, [text], None, 1), ["无答案题仍作答"])
        self.assertTrue(flags("不可以", ["需要读者证。"], "请带证", 0))


if __name__ == "__main__":
    unittest.main()

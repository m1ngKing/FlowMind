import unittest
from unittest.mock import patch
from pydantic import ValidationError
from benchmark_retrieval import metrics
from retrieval import Candidates, bm25, compare, fuse, rank, terms


class RetrievalTests(unittest.TestCase):
    def test_normalize_and_bigram(self):
        self.assertEqual(list(terms("退货运费 ＡＢ１２！")), ["退货","货运","运费","ab12"])

    def test_rare_terms_length_and_empty(self):
        scores = bm25("运费 到付", ["运费", "运费 到付", "运费 邮件 邮件", ""])
        self.assertGreater(scores[1], scores[0])
        self.assertGreater(scores[0], scores[2])
        self.assertEqual(bm25("??", [""]), [0])

    def test_reciprocal_ranks_are_one_based(self):
        self.assertAlmostEqual(fuse([2,1], [1,2])[2], 1/61 + 1/62)

    def test_preserve_baseline_or_recover(self):
        for cosine, expected in [(0.60,[0]), (0.59,[1])]:
            result = rank("运费", ["其他","运费"], [cosine,.4],
                          lambda q,docs: [2 if d=="运费" else -1 for d in docs])
            self.assertEqual(result["rankings"]["cascade"], expected)
            self.assertEqual(result["rankings"]["filtered"], [1])
        none = rank("空", ["运费"], [.2], lambda *_: [-2])
        self.assertEqual(none["rankings"]["cascade"], [])

    @patch("retrieval.model_dir")
    def test_no_ranker_is_explicit(self, directory):
        directory.return_value.__truediv__.return_value.is_file.return_value = False
        result = compare(Candidates(text="运费",documents=["运费"],cosine=[.3]))
        self.assertNotIn("filtered",result["rankings"])
        with self.assertRaises(ValidationError):
            Candidates(text="x",documents=["a","b"],cosine=[.1])

    def test_macro_metric_inputs(self):
        r = metrics([1,2], [3,1,4])
        self.assertEqual(r["recall"],.5)
        self.assertEqual(r["mrr"],.5)
        self.assertAlmostEqual(r["ndcg"],.3868528072)
        self.assertEqual(metrics([2],[])["mrr"],0)

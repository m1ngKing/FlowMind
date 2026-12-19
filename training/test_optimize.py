import unittest

import torch

from optimize import calibrate, data, evaluate
from train import candidates


class OptimizationTests(unittest.TestCase):
    def test_calibration_budget_and_tie(self):
        rows = [("a", [1]), ("b", [1]), ("x", []), ("y", []), ("z", [])]
        scores = torch.tensor([[0.8], [0.7], [0.75], [0.68], [0.50]])
        cutoff = calibrate(scores, rows)
        self.assertEqual(cutoff, 0.7)
        result = evaluate(scores, rows, cutoff)["calibrated"]
        self.assertEqual(result["rejected"], 2)
        self.assertEqual(result["recall3"], 1)

    def test_cannot_use_low_ranked_gold(self):
        rows = [("a", [4]), ("b", [1]), ("x", []), ("y", [])]
        scores = torch.tensor([[0.8, 0.7, 0.6, 0.5], [0.88, 0, 0, 0],
                               [0.3, 0, 0, 0], [0.4, 0, 0, 0]])
        self.assertEqual(calibrate(scores, rows), 0.88)

    def test_reject_all_is_possible(self):
        rows = [("a", [1]), ("x", []), ("y", [])]
        scores = torch.ones(3, 1)
        cutoff = calibrate(scores, rows)
        self.assertGreater(cutoff, 1)
        self.assertEqual(evaluate(scores, rows, cutoff)["calibrated"]["rejected"], 2)

    def test_reject_bad_calibration_data(self):
        for scores in (torch.tensor([[0.3]]), torch.tensor([[float("nan")]])):
            with self.assertRaises(ValueError):
                calibrate(scores, [("one", [1])])

    def test_mining_refreshes_without_using_positive(self):
        label = torch.tensor([0])
        before = candidates(torch.tensor([[1., .9, .8, .7, .6]]), label)
        after = candidates(torch.tensor([[1., .2, .8, .7, .6]]), label)
        self.assertEqual(before.tolist(), [[0, 1, 2, 3]])
        self.assertEqual(after.tolist(), [[0, 2, 3, 4]])

    def test_new_splits(self):
        _, splits = data()
        self.assertEqual(len(splits["train"] + splits["extra"]), 80)
        for group in ("calibration", "holdout"):
            self.assertEqual(sum(not gold for _, gold in splits[group]), 16)
            self.assertEqual(len(splits[group]), 32)


if __name__ == "__main__":
    unittest.main()

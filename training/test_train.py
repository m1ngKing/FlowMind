import unittest

import torch

from train import candidates, contrast, dataset, metrics


class FineTuneTests(unittest.TestCase):
    def test_hardest_other_passages(self):
        scores = torch.tensor([[0.1, 0.9, 0.8, 0.7, 0.6], [0.3, 0.5, 0.1, 0.7, 0.6]])
        self.assertEqual(candidates(scores, torch.tensor([1, 2])).tolist(),
                         [[1, 2, 3, 4], [2, 3, 4, 1]])

    def test_gradient_rewards_positive_and_ignores_unused(self):
        scores = torch.zeros((1, 5), requires_grad=True)
        contrast(scores, torch.tensor([[1, 0, 2, 4]])).backward()
        self.assertLess(scores.grad[0, 1], 0)
        self.assertTrue((scores.grad[0, [0, 2, 4]] > 0).all())
        self.assertEqual(scores.grad[0, 3], 0)

    def test_multiple_labels_and_rejection(self):
        rows = [("two", [1, 3]), ("none", [])]
        scores = torch.tensor([[0.6, 0.8, 0.3], [0.2, 0.1, 0.4]])
        result, top = metrics(scores, rows, 0.60)
        self.assertEqual(top, [[2, 1], []])
        self.assertEqual(result["recall3"], 0.5)
        self.assertEqual(result["mrr3"], 0.5)
        self.assertEqual(result["rejected"], 1)

    def test_split_and_labels(self):
        _, splits = dataset()
        self.assertEqual({k: len(v) for k, v in splits.items()},
                         dict(train=48, dev=16, test=36, transfer=16))
        for k in ("train", "dev", "transfer"):
            self.assertEqual({tuple(gold) for _, gold in splits[k]}, {(i,) for i in range(1, 9)})


if __name__ == "__main__":
    unittest.main()

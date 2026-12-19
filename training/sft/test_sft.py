import unittest

from examples import ABSTAIN, cases, grade, tokens
from check_reports import refusal_counts


class FakeTokenizer:
    eos_token_id = 9

    def apply_chat_template(self, messages, tokenize, add_generation_prompt):
        self.messages = messages
        return [1, 2, 3]

    def encode(self, text, add_special_tokens):
        return [4, 5]


class SftTests(unittest.TestCase):
    def test_groups_and_balance(self):
        splits = cases()
        self.assertEqual({k: len(v) for k, v in splits.items()}, dict(train=32, dev=8, test=16))
        seen = set()
        for rows in splits.values():
            for a, b in zip(rows[::2], rows[1::2], strict=True):
                self.assertEqual(a["evidence"], b["evidence"])
                self.assertNotIn(a["evidence"], seen)
                seen.add(a["evidence"])
                self.assertIn(a["expected"], a["evidence"])
                self.assertEqual(b["expected"], ABSTAIN)

    def test_only_supervise_answer_and_end(self):
        tok = FakeTokenizer()
        ids, labels = tokens(tok, cases()["train"][0])
        self.assertEqual(ids, [1, 2, 3, 4, 5, 9])
        self.assertEqual(labels, [-100, -100, -100, 4, 5, 9])
        self.assertEqual([m["role"] for m in tok.messages], ["system", "user"])

    def test_refusing_everything(self):
        rows = [dict(r, output=ABSTAIN) for r in cases()["test"]]
        self.assertEqual(grade(rows), dict(answerable=8, exact=0, over_refusal=8, missing=8, refusal=8))

    def test_exact_and_extraneous_text(self):
        rows = [dict(r, output=r["expected"]) for r in cases()["test"]]
        self.assertEqual(grade(rows)["exact"], 8)
        rows[1]["output"] += "，也许可以。"
        self.assertEqual(grade(rows)["refusal"], 7)

    def test_terminal_punctuation_only(self):
        rows = [dict(r, output=r["expected"]) for r in cases()["test"]]
        rows[0]["output"] = "依据不足。"
        rows[1]["output"] = "依据不足！"
        rows[3]["output"] = "依据不足，但可以代领。"
        self.assertEqual(refusal_counts(rows), dict(refusal=7, over_refusal=1))


if __name__ == "__main__":
    unittest.main()

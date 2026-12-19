import unittest
from fastapi import HTTPException
from pydantic import ValidationError
from serve import Query, app, infer, lock, ready


class ServiceTests(unittest.TestCase):
    def setUp(self):
        app.state.secret = "test"
        self.calls = []
        app.state.infer = lambda mode, row: self.calls.append((mode, row)) or "依据不足"
        self.query = Query(question="申请材料？", passages=["第一条。", "第二条。"], mode="compare")

    def test_key_is_required(self):
        for call in [lambda: ready(""), lambda: infer(self.query, "wrong")]:
            with self.assertRaises(HTTPException) as caught:
                call()
            self.assertEqual(caught.exception.status_code, 401)
        self.assertFalse(self.calls)

    def test_same_context(self):
        outputs = infer(self.query, "test")
        self.assertEqual([p["mode"] for p in outputs], ["base","lora","nf4","qlora"])
        self.assertEqual({row["evidence"] for _,row in self.calls}, {"第一条。\n第二条。"})

    def test_guard_and_recovery(self):
        with lock, self.assertRaises(HTTPException) as caught:
            infer(self.query, "test")
        self.assertEqual(caught.exception.status_code, 429)
        app.state.infer = lambda *_: 1/0
        with self.assertRaises(ZeroDivisionError):
            infer(self.query, "test")
        self.assertFalse(lock.locked())

    def test_input_limits(self):
        with self.assertRaises(ValidationError):
            Query(question="q", passages=["p"], mode="arbitrary")
        for passage in (" ", "a"*361):
            with self.assertRaises(HTTPException):
                infer(Query(question="q", passages=[passage], mode="lora"), "test")


if __name__ == "__main__":
    unittest.main()

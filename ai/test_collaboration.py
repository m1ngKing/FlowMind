import unittest
from unittest.mock import patch
from fastapi import HTTPException

from collaboration import Analysis, Draft, Review, Task, collaborate
from weekly import Totals


class CollaborationTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.task = Task(focus="auto", stats=Totals(waiting=3, active=2, resolved=5,
            campaigns=1, completed=1, reached=50, clicks=10))

    async def test_first_pass_and_no_model(self):
        result = await collaborate(self.task, None)
        self.assertTrue(result["approved"])
        self.assertEqual([s["role"] for s in result["steps"]], ["analyst", "writer", "reviewer"])
        self.assertEqual({s["mode"] for s in result["steps"]}, {"rules"})

    async def test_revision_receives_original_and_feedback(self):
        with patch("collaboration.invoke", side_effect=[
            Analysis(priority="support"), Draft(action="核对未结工单", check="检查结果"),
            Review(decision="revise", feedback="列出负责人"),
            Draft(action="核对未结工单", check="逐单核对负责人"), Review(decision="approve", feedback="可以核对")
        ]) as call:
            result = await collaborate(self.task, lambda _: object())
            self.assertTrue(result["approved"])
            self.assertEqual(len(result["steps"]), 5)
            self.assertIn("列出负责人", call.call_args_list[3].args[-1])
            self.assertIn("检查结果", call.call_args_list[3].args[-1])

    async def test_wrong_target_is_returned_before_model_review(self):
        with patch("collaboration.invoke", side_effect=[
            Analysis(priority="support"), Draft(action="核对已办结工单", check="检查记录"),
            Draft(action="分配未结工单", check="核对负责人"), Review(decision="approve", feedback="符合要求")
        ]):
            result = await collaborate(self.task, lambda _: object())
            self.assertTrue(result["approved"])
            self.assertEqual(result["steps"][2]["decision"], "revise")
            self.assertEqual(result["steps"][2]["mode"], "rules")

    async def test_hard_stop_and_rule_veto(self):
        drafts = [Draft(action="保证提升 50%", check="检查结果") for _ in range(3)]
        with patch("collaboration.invoke", side_effect=[Analysis(priority="marketing"), *drafts]):
            result = await collaborate(self.task, lambda _: object())
            self.assertFalse(result["approved"])
            self.assertEqual([s["round"] for s in result["steps"]], [0,1,1,2,2,3,3])
            self.assertEqual(result["steps"][-1]["mode"], "rules")

    async def test_simulation_only_and_no_data(self):
        empty = Totals(waiting=0, active=0, resolved=0, campaigns=0, completed=0, reached=0, clicks=0)
        with self.assertRaises(HTTPException):
            await collaborate(Task(stats=empty, focus="auto"), None)
        marketing = empty.model_copy(update={"campaigns": 1})
        output = await collaborate(Task(stats=marketing, focus="auto"), None)
        self.assertTrue(output["approved"])
        self.assertIn("模拟营销", output["steps"][1]["output"])

    async def test_invalid_response_cannot_pass(self):
        with patch("collaboration.invoke", side_effect=ValueError("bad output")):
            with self.assertRaises(HTTPException) as error:
                await collaborate(self.task, lambda _: object())
            self.assertEqual(error.exception.status_code, 502)

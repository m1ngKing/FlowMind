import unittest

from langchain_core.messages import AIMessage
from langchain_core.runnables import RunnableLambda
from pydantic import ValidationError

from weekly import Totals, summarize


class WeeklyTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.stats = Totals(waiting=0, active=2, resolved=13, campaigns=1, completed=1, reached=54, clicks=10)

    async def test_model_receives_status_only(self):
        def invoke(prompt, **kwargs):
            self.assertIn("有工单正在处理", prompt.to_string())
            self.assertNotIn("54", prompt.to_string())
            return AIMessage(content='{"summary":"有工单已办结。","action":"跟进处理中工单。"}')
        note = await summarize(self.stats, lambda _: RunnableLambda(invoke))
        self.assertEqual(note.action, "跟进处理中工单。")

    async def test_bad_response_and_disabled_model(self):
        self.assertIsNone(await summarize(self.stats, None))
        for answer in ["invalid", '{"summary":"共 90 单","action":"查看工单"}']:
            def invoke(prompt, **kwargs):
                return AIMessage(content=answer)
            self.assertIsNone(await summarize(self.stats, lambda _: RunnableLambda(invoke)))

    def test_no_customer_fields(self):
        with self.assertRaises(ValidationError):
            Totals.model_validate(self.stats.model_dump() | {"customer": "test"})

import unittest

from langchain_core.messages import AIMessage
from langchain_core.runnables import RunnableLambda

from analytics_plan import classify, scope


class AnalyticsTests(unittest.IsolatedAsyncioTestCase):
    def test_scopes(self):
        for question, report, days in [
            ("近 7 天工单状态分布", "tickets", 7), ("营销活动审核状态", "campaigns", 0),
            ("哪个渠道点击率高", "channels", 0), ("过去三十天客群效果", "segments", 30),
        ]:
            self.assertEqual(scope(question), (report, days))

    async def test_unsupported_periods_and_metrics(self):
        for question in ["今天的工单", "近14天工单", "近7天和近30天工单", "销售收入", "工单明细"]:
            self.assertEqual((await classify(question, None))["report"], "unsupported")

    async def test_model_output_is_constrained(self):
        for answer, mode in [('{"report":"tickets"}', "model"), ('{"report":"unknown"}', "rules"),
                             ('{"report":"tickets","query":"extra"}', "rules"), ("invalid", "rules")]:
            def invoke(prompt, **kwargs):
                return AIMessage(content=answer)
            result = await classify("近七天工单", lambda _: RunnableLambda(invoke))
            self.assertEqual(result, dict(report="tickets", days=7, mode=mode))

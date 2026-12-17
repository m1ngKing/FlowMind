import unittest
from unittest.mock import AsyncMock, MagicMock, patch
from uuid import uuid4

from langchain_core.messages import AIMessage
from agent import Inquiry, plan


class AgentTests(unittest.IsolatedAsyncioTestCase):
    async def ask(self, message, factory=None, **context):
        return await plan(Inquiry(run_id=uuid4(), message=message, **context), factory)

    async def test_policy_and_order_are_separate(self):
        for message, tool in [
            ("收到商品后多久可以退货？", "knowledge"),
            ("什么时候发货？", "knowledge"),
            ("我要查订单", "get_order"),
            ("我的快递到哪了？", "track_shipment"),
            ("耳机一直没收到", "track_shipment"),
            ("我要申请售后", "prepare_ticket"),
            ("不要创建工单", "dismiss"),
            ("请转人工", "handoff"),
            ("帮我找人工客服", "handoff"),
            ("资料没收到，请转人工", "handoff"),
            ("不需要转人工", "dismiss"),
            ("那我的订单能退吗？", "review_order"),
        ]:
            with self.subTest(message=message):
                self.assertEqual((await self.ask(message))["tool"], tool)

    async def test_pending_intent_survives_number_only(self):
        for tool in ("track_shipment", "prepare_ticket", "get_order"):
            result = await self.ask("FM012345AB", previous=tool)
            self.assertEqual(result["tool"], tool)
        self.assertEqual((await self.ask("算了", previous="prepare_ticket"))["tool"], "dismiss")
        self.assertEqual((await self.ask("取消", previous="handoff"))["tool"], "dismiss")
        self.assertEqual((await self.ask("FM012345AB", previous="review_order"))["tool"], "review_order")

    async def test_indirect_query_accepts_model_tool_but_never_model_order_number(self):
        model = MagicMock()
        message = AIMessage(content="", tool_calls=[{"id":"1", "name":"track_shipment",
                                                       "args":{"order_number":"invented"}}])
        model.bind_tools.return_value.ainvoke = AsyncMock(return_value=message)
        result = await self.ask("帮我看看我订的东西", lambda _: model)
        self.assertEqual(result["tool"], "track_shipment")
        self.assertNotIn("invented", str(result))
        self.assertIn("Function Calling", result["method"])

    async def test_unknown_or_unavailable_tool_never_commits(self):
        model = MagicMock()
        model.bind_tools.return_value.ainvoke = AsyncMock(return_value=AIMessage(content="",
            tool_calls=[{"id":"1","name":"create_ticket","args":{}}]))
        result = await self.ask("查物流", lambda _: model)
        self.assertEqual(result["tool"], "track_shipment")
        self.assertIn("校验回退", result["method"])
        model.bind_tools.side_effect = RuntimeError("model error")
        result = await self.ask("查物流", lambda _: model)
        self.assertIn("本地规则", result["method"])

    async def test_mcp_unavailable_has_no_fabricated_result(self):
        with patch("agent.fetch_guide", side_effect=TimeoutError("unavailable")):
            result = await self.ask("申请售后需要哪些材料？")
            self.assertEqual(result["tool"], "service_guide")
            self.assertEqual(result["guide"], "")

    async def test_real_mcp_stdio(self):
        result = await self.ask("售后需要准备什么？")
        self.assertIn("材料清单", result["guide"])
        self.assertGreater(result["guide_ms"], 0)

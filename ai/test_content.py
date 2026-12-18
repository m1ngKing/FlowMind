import unittest

from fastapi import HTTPException
from langchain_core.messages import AIMessage
from langchain_core.runnables import RunnableLambda
from pydantic import ValidationError

from content import Brief, Copy, assemble, compose


class ContentTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.brief = Brief(product="山岚随行杯", facts="容量 350 毫升，配提带", audience="通勤族",
                           tone="自然亲切", channels=["小红书", "朋友圈", "商品详情页"])

    async def test_local_variations(self):
        result = await compose(self.brief, None)
        self.assertEqual((result["mode"], result["tokens"]), ("local", 0))
        self.assertEqual(len({x["body"] for x in result["items"]}), 3)
        for item in result["items"]:
            self.assertIn(self.brief.facts, item["body"])

    async def test_model_keeps_channel_order_and_exact_facts(self):
        prompts = []

        def invoke(prompt, **options):
            prompts.append(prompt.to_string())
            self.assertEqual(options["response_format"]["type"], "json_schema")
            return AIMessage(content='{"title":"通勤好物","body":"通勤路上，你喜欢怎样的杯子？"}',
                             usage_metadata={"input_tokens": 6, "output_tokens": 4, "total_tokens": 10})

        result = await compose(self.brief, lambda _: RunnableLambda(invoke))
        self.assertEqual(result["tokens"], 30)
        self.assertEqual(result["mode"], "model")
        self.assertEqual([item["channel"] for item in result["items"]], self.brief.channels)
        for channel, prompt, item in zip(self.brief.channels, prompts, result["items"]):
            self.assertIn(channel, prompt)
            self.assertNotIn("350", prompt)
            self.assertIn(self.brief.facts, item["body"])

    async def test_invalid_model_output_fails_entire_generation(self):
        def invoke(prompt, **kwargs):
            return AIMessage(content='{"title":"有标题但缺少正文"}')
        with self.assertRaises(HTTPException) as e:
            await compose(self.brief, lambda _: RunnableLambda(invoke))
        self.assertEqual(e.exception.status_code, 502)

    def test_unsupported_claims_use_template(self):
        for value in ["保证全天保温", "满足一天的饮水需求", "售价 89 元", "我是上班族，亲测好用"]:
            copy, replaced = assemble(self.brief, "朋友圈", Copy(title="随行杯", body=value))
            self.assertTrue(replaced)
            self.assertNotIn(value, copy.body)
            self.assertIn("350 毫升", copy.body)

    def test_rejects_invalid_inputs(self):
        for override in (dict(product="  "), dict(channels=[]), dict(channels=["小红书"]*2),
                         dict(channels=["未知"]), dict(facts="a"*501), dict(tone="未知")):
            with self.assertRaises(ValidationError):
                Brief.model_validate(self.brief.model_dump() | override)

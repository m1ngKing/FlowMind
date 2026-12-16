import unittest
from unittest.mock import patch
from fastapi.testclient import TestClient
from langchain_core.language_models.fake_chat_models import FakeListChatModel
from main import app

client = TestClient(app)


@patch.dict("os.environ", {"FLOWMIND_MODE": "demo"})
class Tests(unittest.TestCase):
    def test_empty(self):
        self.assertEqual(client.post("/support", json={"message": "  "}).status_code, 422)

    def test_unknown(self):
        data = client.post("/support", json={"message": "有优惠券吗"}).json()
        self.assertEqual(data["source"], "")
        self.assertIn("人工", data["reply"])

    def test_lookup(self):
        data = client.post("/support", json={"message": "退货和发票"}).json()
        self.assertIn("7 天", data["reply"])
        self.assertIn("开票", data["reply"])
        self.assertEqual(data["mode"], "demo")

    def test_workspace_replaces_defaults_even_when_empty(self):
        no_docs = client.post("/support", json={"message": "退货", "docs": []}).json()
        self.assertEqual(no_docs["source"], "")
        doc = dict(title="会员退货", keywords="换货，退货", body="在 30 天内提交申请")
        data = client.post("/support", json={"message": "退货", "docs": [doc]}).json()
        self.assertEqual(data["source"], doc["title"])
        self.assertEqual(data["reply"], doc["body"])
        self.assertEqual(data["tokens"], 0)

    def test_follow_up_is_scoped_to_previous_question(self):
        prior = {"previous": "怎么退货？"}
        context = client.post("/support", json={"message": "那需要什么条件？", **prior}).json()
        self.assertIn("7 天", context["reply"])
        for question in ["优惠券还有吗？", "怎么申请优惠券？"]:
            data = client.post("/support", json={"message": question, **prior}).json()
            self.assertEqual(data["source"], "")

    def test_generation_requires_opt_in(self):
        response = client.post("/support", json={"message":"你好", "instruction":"翻译"})
        self.assertEqual(response.status_code, 409)

    def test_model_chain(self):
        env = dict(FLOWMIND_MODE="model", FLOWMIND_MODEL="test", FLOWMIND_KEY="fake",
                   FLOWMIND_URL="http://127.0.0.1")
        with patch.dict("os.environ", env), patch("langchain_openai.ChatOpenAI",
                                                  return_value=FakeListChatModel(responses=["模拟回答"])):
            data = client.post("/support", json={"message": "怎么退货"}).json()
            self.assertEqual(data["reply"], "模拟回答")
            self.assertEqual(data["mode"], "model")

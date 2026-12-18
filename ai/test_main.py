import json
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

    def test_stream_local_and_fallback_do_not_fabricate_deltas(self):
        for question in ["怎么退货", "优惠券吗"]:
            data = client.post("/support/stream", json={"message": question})
            event = json.loads(data.text)
            self.assertEqual(event["type"], "done")
            self.assertEqual(event["answer"]["tokens"], 0)

    def test_model_info_does_not_expose_secrets(self):
        self.assertEqual(client.get("/model").json()["location"], "rules")
        with patch.dict("os.environ", FLOWMIND_MODE="model", FLOWMIND_URL="http://127.0.0.1:18182/v1",
                        FLOWMIND_MODEL="local-chat", FLOWMIND_KEY="private"):
            self.assertEqual(client.get("/model").json(), {"location":"loopback","name":"local-chat"})
            with patch.dict("os.environ", FLOWMIND_URL="https://example.invalid/v1"):
                self.assertEqual(client.get("/model").json()["location"], "remote")

    def test_model_info_for_local_compose(self):
        url = "http://copy-model:8080/v1"
        with patch.dict("os.environ", FLOWMIND_MODE="model", FLOWMIND_URL=url,
                        FLOWMIND_CONTENT_URL=url, FLOWMIND_LOCAL_NAME="local-gguf"):
            self.assertEqual(client.get("/model").json(), {"location":"loopback","name":"local-gguf"})
            with patch.dict("os.environ", FLOWMIND_URL="http://copy-model.example.invalid:8080/v1"):
                self.assertEqual(client.get("/model").json()["location"], "remote")

    def test_stream_reassembles_multiline_output(self):
        model = FakeListChatModel(responses=["你好\n世界"])
        env = dict(FLOWMIND_MODE="model", FLOWMIND_MODEL="test")
        with patch.dict("os.environ", env), patch("main.make_model", return_value=model):
            response = client.post("/support/stream", json={"message":"你好", "instruction":"回复"})
            events = [json.loads(s) for s in response.text.splitlines()]
            self.assertGreater(len(events),2)
            self.assertEqual(events[-1]["type"], "done")
            self.assertEqual("".join(e["text"] for e in events[:-1]), "你好\n世界")
            self.assertIsNone(events[-1]["answer"]["tokens"])

    def test_timeout_is_safe_and_terminal(self):
        with patch.dict("os.environ", FLOWMIND_MODE="model"), patch("main.generate", side_effect=TimeoutError("secret")):
            response = client.post("/support/stream", json={"message":"退货"})
            self.assertEqual(json.loads(response.text), {"type":"failed","reason":"timeout"})

    def test_model_chain(self):
        env = dict(FLOWMIND_MODE="model", FLOWMIND_MODEL="test", FLOWMIND_KEY="fake",
                   FLOWMIND_URL="http://127.0.0.1")
        with patch.dict("os.environ", env), patch("langchain_openai.ChatOpenAI",
                                                  return_value=FakeListChatModel(responses=["模拟回答"])):
            data = client.post("/support", json={"message": "怎么退货"}).json()
            self.assertEqual(data["reply"], "模拟回答")
            self.assertEqual(data["mode"], "model")

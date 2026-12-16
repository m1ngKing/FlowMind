import base64
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
from main import app
from knowledge import parse


class KnowledgeTests(unittest.TestCase):
    def test_offsets_on_repeated_chinese_and_unicode(self):
        text = ("第 1 条 🐋 会员积分。\n" * 80) + "最后一句"
        parts = parse("md", ("\ufeff" + text.replace("\n", "\r\n")).encode())
        self.assertGreater(len(parts), 1)
        self.assertTrue(parts[-1]["body"].endswith("最后一句"))
        self.assertEqual(sorted({p["start"] for p in parts}), [p["start"] for p in parts])
        for p in parts:
            self.assertEqual(text[p["start"]-1:p["end"]], p["body"])

    def test_reject_binary_empty_invalid_pdf_and_oversize(self):
        for kind, data in (("txt", b" \n"), ("md", b"\x00x"), ("pdf", b"bad"),
                           ("txt", b"x"*60001), ("txt", b"\xff"), ("exe", b"test")):
            with self.assertRaises(ValueError):
                parse(kind, data)

    @patch("knowledge.embed", return_value=[[1.0]+[0.0]*511])
    def test_parse_api(self, _):
        with TestClient(app) as client:
            response = client.post("/knowledge/parse", json={"kind":"txt", "data":base64.b64encode(b"abc").decode()})
            self.assertEqual(response.json()[0]["body"], "abc")
            self.assertEqual(len(response.json()[0]["vector"]), 512)

    @patch.dict("os.environ", FLOWMIND_MODE="demo")
    def test_retrieved_passages_ground_answer(self):
        with TestClient(app) as client:
            data = client.post("/support", json={"message":"会员积分什么时候过期？", "docs":[],
                               "passages":[{"label":"说明 · 第 1 页", "body":"有效期 18 个月"}]}).json()
            self.assertIn("有效期 18 个月", data["reply"])
            self.assertIn("第 1 页", data["source"])

import sys
import types
import unittest
from datetime import date

# Provide minimal boto3/botocore stubs when running unit tests locally without boto3 installed.
if "boto3" not in sys.modules:
    boto3_stub = types.ModuleType("boto3")
    boto3_stub.resource = lambda *args, **kwargs: None
    boto3_stub.client = lambda *args, **kwargs: None
    cond_mod = types.ModuleType("boto3.dynamodb.conditions")

    class _Key:
        def __init__(self, name):
            self.name = name

        def eq(self, val):
            return self

        def begins_with(self, val):
            return self

        def __and__(self, other):
            return self

    cond_mod.Key = _Key
    dyn_mod = types.ModuleType("boto3.dynamodb")
    sys.modules["boto3"] = boto3_stub
    sys.modules["boto3.dynamodb"] = dyn_mod
    sys.modules["boto3.dynamodb.conditions"] = cond_mod

if "botocore.exceptions" not in sys.modules:
    bc_mod = types.ModuleType("botocore")
    bc_exc = types.ModuleType("botocore.exceptions")

    class _ClientError(Exception):
        pass

    bc_exc.ClientError = _ClientError
    sys.modules["botocore"] = bc_mod
    sys.modules["botocore.exceptions"] = bc_exc

import backend.handler as handler


class BackendHelpersTest(unittest.TestCase):
    def test_aggregate_flashcard_sessions_ranks_missed_and_slowest(self):
        sessions = [
            {
                "items": [
                    {"word": "Resilience", "meaning": "Sự kiên cường", "isCorrect": False, "responseTimeMs": 4200},
                    {"word": "Ponder", "meaning": "Suy ngẫm", "isCorrect": True, "responseTimeMs": 6500},
                    {"word": "Diligent", "meaning": "Chăm chỉ", "isCorrect": True, "responseTimeMs": 1200},
                ]
            },
            {
                "items": [
                    {"word": "resilience", "meaning": "Sự kiên cường", "isCorrect": False, "responseTimeMs": 3800},
                    {"word": "Ponder", "meaning": "Suy ngẫm", "isCorrect": False, "responseTimeMs": 5500},
                ]
            },
        ]
        summary = handler.aggregate_flashcard_sessions(sessions)
        self.assertEqual(summary["totalSessions"], 2)
        self.assertEqual(summary["totalReviews"], 5)
        self.assertEqual(summary["overallAccuracy"], 40.0)
        self.assertEqual(summary["mostMissedWords"][0]["word"], "Resilience")
        self.assertEqual(summary["mostMissedWords"][0]["wrongCount"], 2)
        self.assertEqual(summary["slowestWords"][0]["word"], "Ponder")
        self.assertEqual(summary["slowestWords"][0]["avgResponseMs"], 6000)

    def test_compute_streak_summary_handles_current_and_longest(self):
        items = [
            {"SK": "DAY#2026-12-10", "activitiesCount": 1},
            {"SK": "DAY#2026-12-11", "activitiesCount": 2},
            {"SK": "DAY#2026-12-12", "activitiesCount": 1},
            {"SK": "DAY#2026-12-13", "activitiesCount": 1},
            {"SK": "DAY#2026-12-24", "activitiesCount": 1},
            {"SK": "DAY#2026-12-25", "activitiesCount": 3},
        ]
        summary = handler.compute_streak_summary(items, today=date(2026, 12, 26))
        self.assertFalse(summary["learnedToday"])
        self.assertEqual(summary["currentStreak"], 2)
        self.assertEqual(summary["longestStreak"], 4)
        self.assertEqual(len(summary["last7Days"]), 7)
        self.assertEqual(summary["last7Days"][-1]["date"], "2026-12-26")
        self.assertFalse(summary["last7Days"][-1]["active"])
        self.assertTrue(summary["last7Days"][-2]["active"])

    def test_parse_llm_evaluation_json_handles_markdown_fences_and_clamps_score(self):
        raw = """```json
        {
          "score": 120,
          "correctedText": "He went to school yesterday.",
          "grammarErrors": [{"original": "go", "correction": "went", "explanationVi": "Dùng thì quá khứ đơn với yesterday."}],
          "spellingErrors": [{"original": "yestrday", "correction": "yesterday", "explanationVi": "Thiếu chữ e trong từ."}],
          "overallFeedbackVi": "Cần chú ý thì quá khứ đơn."
        }
        ```"""
        parsed = handler.parse_llm_evaluation_json(raw)
        self.assertEqual(parsed["score"], 100)
        self.assertEqual(parsed["correctedText"], "He went to school yesterday.")
        self.assertEqual(len(parsed["grammarDetails"]), 1)
        self.assertEqual(parsed["grammarDetails"][0]["original"], "go")
        self.assertEqual(parsed["grammarDetails"][0]["correction"], "went")
        self.assertEqual(parsed["grammarDetails"][0]["explanationVi"], "Dùng thì quá khứ đơn với yesterday.")
        self.assertEqual(len(parsed["spellingDetails"]), 1)
        self.assertEqual(parsed["spellingDetails"][0]["original"], "yestrday")
        self.assertEqual(parsed["spellingDetails"][0]["correction"], "yesterday")
        self.assertIn("yestrday", parsed["spellingErrors"][0])
        self.assertIn("yesterday", parsed["spellingErrors"][0])

    def test_parse_flashcard_enrich_json(self):
        raw = '```json\n{"type": "Noun", "meaning": "Sự kiên trì", "example": "Perseverance leads to success."}\n```'
        res = handler.parse_flashcard_enrich_json(raw, "Perseverance")
        self.assertEqual(res["word"], "Perseverance")
        self.assertEqual(res["type"], "Noun")
        self.assertEqual(res["meaning"], "Sự kiên trì")
        self.assertEqual(res["example"], "Perseverance leads to success.")

    def test_candidate_llm_models_deduplicates_primary_and_fallbacks(self):
        orig_model = handler.LLM_MODEL
        orig_env = handler.LLM_FALLBACK_MODELS_ENV
        try:
            handler.LLM_MODEL = "cx/gpt-6-luna"
            handler.LLM_FALLBACK_MODELS_ENV = "cx/gpt-6-luna, cx/gpt-6-sol, custom-m"
            models = handler._candidate_llm_models()
            self.assertEqual(models[0], "cx/gpt-6-luna")
            self.assertEqual(models[1], "cx/gpt-6-sol")
            self.assertIn("custom-m", models)
            self.assertEqual(len(models), len(set(models)))
        finally:
            handler.LLM_MODEL = orig_model
            handler.LLM_FALLBACK_MODELS_ENV = orig_env

    def test_invoke_9router_text_falls_back_on_503(self):
        import io
        import json
        import urllib.error
        from unittest.mock import patch

        calls = []

        class _FakeResp:
            def __init__(self, body):
                self._buf = io.BytesIO(json.dumps(body).encode("utf-8"))

            def read(self):
                return self._buf.read()

            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

        def fake_urlopen(req, timeout=20):
            payload = json.loads(req.data.decode("utf-8"))
            calls.append(payload["model"])
            if len(calls) == 1:
                raise urllib.error.HTTPError(req.full_url, 503, "Service Unavailable", {}, None)
            return _FakeResp({"output_text": '{"ok": true}'})

        with patch.object(handler, "_get_llm_api_key", return_value="dummy-test-key"), \
             patch.object(handler, "_candidate_llm_models", return_value=["bad-model", "good-model"]), \
             patch("urllib.request.urlopen", side_effect=fake_urlopen):
            text, used_model = handler._invoke_9router_text("sys", "hi", 100, timeout=10)

        self.assertEqual(calls, ["bad-model", "good-model"])
        self.assertEqual(used_model, "good-model")
        self.assertEqual(text, '{"ok": true}')

    def test_parse_llm_evaluation_json_aligns_score_with_ielts_rubric_and_prepends_header(self):
        raw = """{
          "score": 95,
          "estimatedBand": "6.0",
          "rubric": {
            "taskResponse": 14,
            "coherence": 15,
            "lexicalResource": 16,
            "grammarAccuracy": 17
          },
          "correctedText": "I enjoy reading every morning.",
          "grammarErrors": [],
          "spellingErrors": [],
          "overallFeedbackVi": "Cần phát triển thêm lý do để bám sát đề hơn."
        }"""
        parsed = handler.parse_llm_evaluation_json(
            raw,
            fallback_text="I enjoy reading every morning because it helps me stay focused throughout the day."
        )
        self.assertEqual(parsed["score"], 62)
        self.assertNotIn("IELTS", parsed["overallFeedbackVi"])
        self.assertIn("Đúng đề: 14/25", parsed["overallFeedbackVi"])
        self.assertIn("Ngữ pháp: 17/25", parsed["overallFeedbackVi"])

    def test_parse_llm_evaluation_json_caps_very_short_sentence(self):
        raw = """{
          "score": 90,
          "estimatedBand": "8.0",
          "correctedText": "I read books every day.",
          "grammarErrors": [],
          "spellingErrors": [],
          "overallFeedbackVi": "Câu đúng ngữ pháp nhưng quá ngắn."
        }"""
        parsed = handler.parse_llm_evaluation_json(raw, fallback_text="I read books every day.")
        self.assertLessEqual(parsed["score"], 55)

    def test_parse_vision_scan_json_object_and_fences(self):
        raw = """```json
        {
          "items": [
            {"term": "1. Laptop", "definition": "máy tính xách tay", "phonetic": "/ˈlæptɒp/", "wordType": "noun"},
            {"term": "laptop", "definition": "trùng lặp", "phonetic": "", "wordType": "noun"},
            {"term": "Resilient", "definition": "kiên cường", "phonetic": "/rɪˈzɪliənt/", "wordType": "adj"}
          ]
        }
        ```"""
        items = handler.parse_vision_scan_json(raw)
        self.assertEqual(len(items), 2)
        self.assertEqual(items[0]["term"], "Laptop")
        self.assertEqual(items[0]["definition"], "máy tính xách tay")
        self.assertEqual(items[0]["phonetic"], "/ˈlæptɒp/")
        self.assertEqual(items[1]["term"], "Resilient")

    def test_parse_vision_scan_json_bare_array(self):
        raw = '[{"word": "Notebook", "meaning": "sổ tay", "ipa": "/ˈnəʊtbʊk/", "type": "noun"}]'
        items = handler.parse_vision_scan_json(raw)
        self.assertEqual(len(items), 1)
        self.assertEqual(items[0]["term"], "Notebook")
        self.assertEqual(items[0]["definition"], "sổ tay")
        self.assertEqual(items[0]["wordType"], "noun")

    def test_parse_vision_scan_json_malformed_raises(self):
        with self.assertRaises(ValueError):
            handler.parse_vision_scan_json("not valid json at all")

    def test_handle_vision_scan_validation(self):
        res_empty = handler._handle_vision_scan({})
        self.assertEqual(res_empty["statusCode"], 400)

        res_big = handler._handle_vision_scan({"imageBase64": "a" * (handler.MAX_VISION_BASE64_LEN + 1)})
        self.assertEqual(res_big["statusCode"], 400)

        res_mime = handler._handle_vision_scan({"imageBase64": "AAAA", "mimeType": "image/gif"})
        self.assertEqual(res_mime["statusCode"], 400)

    def test_handle_vision_scan_mocked_success(self):
        from unittest.mock import patch
        import json as _json

        mocked_reply = (
            '{"items":[{"term":"Coffee mug","definition":"cốc cà phê","phonetic":"/ˈkɒfi mʌɡ/","wordType":"noun"}]}',
            "cx/gpt-6-luna",
        )
        with patch.object(handler, "_invoke_9router_vision", return_value=mocked_reply) as mock_call:
            res = handler._handle_vision_scan({
                "imageBase64": "data:image/jpeg;base64,/9j/4AAQ",
                "mode": "object",
            })
        self.assertEqual(res["statusCode"], 200)
        body = _json.loads(res["body"])
        self.assertEqual(body["modelId"], "cx/gpt-6-luna")
        self.assertEqual(body["mode"], "OBJECT")
        self.assertEqual(len(body["items"]), 1)
        self.assertEqual(body["items"][0]["term"], "Coffee mug")
        mock_call.assert_called_once()


if __name__ == "__main__":
    unittest.main()

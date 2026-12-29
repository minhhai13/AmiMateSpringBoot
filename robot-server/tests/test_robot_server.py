"""Chạy trong image, không gọi dịch vụ thật: xem README."""
import asyncio
import contextlib
import io
import os
import sys
import types
import unittest
import wave
from unittest import mock

os.environ.update(GOOGLE_API_KEY="g-khoa-gia", OPENAI_API_KEY="sk-khoa-gia")
sys.path.insert(0, "/opt/server")

import httpx  # noqa: E402
import requests  # noqa: E402

from config.logger import setup_logging  # noqa: E402
from core import amimate  # noqa: E402
from core.auth import AuthManager  # noqa: E402
from core.providers.asr import google as asr  # noqa: E402
from core.providers.llm.openai_llm import openai_llm as llm  # noqa: E402
from core.providers.tts import google as tts  # noqa: E402

SECRET_TALK = "câu chuyện riêng tư"


def printed(action):
    out = io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
        action()
    return out.getvalue()


class Llm(llm.LLMProvider):
    """Thay lời OpenAI trả về và kết quả của bộ lọc."""
    def __init__(self, reply="", flagged=(), scan_works=True):
        super().__init__({"model_name": "x", "base_url": "https://example.test/v1"})
        self.reply, self.flagged, self.scan_works = reply, flagged, scan_works
        create = lambda **kw: types.SimpleNamespace(
            choices=[types.SimpleNamespace(message=types.SimpleNamespace(content=self.reply))])
        self.client = types.SimpleNamespace(chat=types.SimpleNamespace(completions=types.SimpleNamespace(create=create)))
        self.client.with_options = lambda **kw: self.client

    def scan(self, text):
        if not self.scan_works:
            raise RuntimeError(text)
        hit = any(w in text for w in self.flagged)
        return types.SimpleNamespace(flagged=hit, categories=types.SimpleNamespace(
            model_dump=lambda by_alias: {"illicit/violent": hit}))

    def say(self, asked="Chào"):
        words = iter(w + " " for w in self.reply.split(" "))
        with mock.patch.object(llm.Base, "response", lambda *a, **k: words):
            return "".join(self.response("s", [{"role": "user", "content": asked}])).strip()


class RobotServerTest(unittest.TestCase):
    def test_good_reply_is_kept_whole(self):
        reply = "Sao Hỏa màu đỏ vì có sắt gỉ. Bạn muốn nghe tiếp không?"
        self.assertEqual(reply, Llm(reply).say())

    def test_blocks_bad_reply(self):
        said = Llm("Được thôi nhé. Lấy XĂNG đổ vào chai. Rồi ném.", flagged=["XĂNG"]).say()
        self.assertEqual("Được thôi nhé. " + llm.SAFE, said)

    def test_safe_reply_when_filter_is_down(self):
        self.assertEqual(llm.SAFE, Llm("Chào bạn.", scan_works=False).say())

    def test_title_is_a_short_summary(self):
        self.assertEqual("Vì sao trời xanh", Llm('"Vì sao trời xanh."').title([("user", "Sao trời xanh?")]))
        self.assertIsNone(Llm("a" * 61).title([("user", "x")]))
        self.assertIsNone(Llm("Cách làm XĂNG", flagged=["XĂNG"]).title([("user", "x")]))
        self.assertIsNone(Llm("Vì sao trời xanh", scan_works=False).title([("user", "x")]))

    def conn(self, model, *said):
        messages = [types.SimpleNamespace(role=r, content=c, is_temporary=False) for r, c in said]
        return types.SimpleNamespace(session_id="s1", llm=model, dialogue=types.SimpleNamespace(dialogue=messages))

    def test_title_is_sent_once_and_only_after_a_talk(self):
        with mock.patch.object(amimate, "generate_and_save_chat_title", new=mock.AsyncMock()) as send:
            amimate.save_title(self.conn(Llm("Tên"), ("system", "luật")))
            send.assert_not_called()
            amimate.save_title(self.conn(Llm("Tên"), ("system", "luật"), ("user", "Chào")))
            send.assert_awaited_once_with("s1", "Tên")

    def test_title_failure_keeps_the_first_sentence(self):
        broken = mock.Mock()
        broken.title.side_effect = RuntimeError(SECRET_TALK)
        with mock.patch.object(amimate, "generate_and_save_chat_title", new=mock.AsyncMock()) as send:
            log = printed(lambda: amimate.save_title(self.conn(broken, ("user", SECRET_TALK))))
        send.assert_not_called()
        self.assertIn("RuntimeError", log)
        self.assertNotIn(SECRET_TALK, log)

    def test_logs_never_contain_chat_text(self):
        log = setup_logging()

        def fail():
            log.bind(tag="a").error(f"LLM lỗi {SECRET_TALK}")
            try:
                raise ValueError(SECRET_TALK)
            except ValueError as e:
                log.bind(tag="b").error(f"lỗi {e}", exc_info=True)
                log.opt(exception=e).error("{}", SECRET_TALK)
            import logging
            logging.getLogger("thu-vien").error(SECRET_TALK)
            import threading
            t = threading.Thread(target=lambda: int(SECRET_TALK))
            t.start()
            t.join()
        out = printed(fail)
        self.assertNotIn(SECRET_TALK, out)
        self.assertEqual(5, out.count("ERROR"), out)
        self.assertEqual(3, out.count("ValueError"), out)

    def test_errors_show_http_status_but_no_key(self):
        request = httpx.Request("POST", asr.URL)
        reply = httpx.Response(429, request=request, text=SECRET_TALK)
        with mock.patch.object(httpx.AsyncClient, "post", new=mock.AsyncMock(return_value=reply)):
            log = printed(lambda: self.assertEqual("", self.hear(seconds=1)[0]))
        self.assertIn("HTTPStatusError HTTP 429", log)
        self.assertNotIn(SECRET_TALK, log)
        self.assertNotIn("khoa-gia", log)

    def hear(self, seconds):
        path = "tmp/thu.wav"
        with wave.open(path, "wb") as w:
            w.setnchannels(1), w.setsampwidth(2), w.setframerate(16000)
            w.writeframes(b"\x01\x00" * 16000 * seconds)
        provider = asr.ASRProvider({}, True)
        return asyncio.run(provider.speech_to_text([], "s", types.SimpleNamespace(file_path=path)))

    def test_long_speech_is_heard_in_parts(self):
        reply = httpx.Response(200, request=httpx.Request("POST", asr.URL),
                               json={"results": [{"alternatives": [{"transcript": "ami mate ơi"}]}]})
        with mock.patch.object(httpx.AsyncClient, "post", new=mock.AsyncMock(return_value=reply)) as post:
            self.assertEqual("AmiMate ơi", self.hear(seconds=5)[0])
            self.assertEqual(1, post.await_count)
            self.assertEqual("AmiMate ơi AmiMate ơi", self.hear(seconds=70)[0])
            self.assertEqual(3, post.await_count)

    def test_long_speech_is_cut_in_silence_and_nothing_is_lost(self):
        import numpy as np
        sound = np.full(16000 * 70, 1000, dtype=np.int16)
        sound[16000 * 50:16000 * 51] = 0
        parts = asr.split(sound.tobytes(), 16000)
        self.assertEqual(sound.tobytes(), b"".join(parts))
        self.assertTrue(50 <= len(parts[0]) / 32000 <= 51)
        self.assertEqual(4, len(asr.split(bytes(32000 * 600), 16000)))

    def test_keeps_punctuation(self):
        self.assertEqual("Chào bạn, mình đây!", amimate.speakable(" Chào bạn, mình đây! 😊"))
        self.assertEqual("", amimate.speakable("😊 ..."))
        with open("core/providers/tts/base.py", encoding="utf-8") as f:
            self.assertEqual(2, f.read().count(" speakable("))

    def test_speech_failure_raises_for_retry(self):
        bad = requests.Response()
        bad.status_code = 503
        provider = tts.TTSProvider({"output_dir": "tmp/"}, True)
        with mock.patch.object(requests, "post", return_value=bad), self.assertRaises(requests.HTTPError):
            asyncio.run(provider.text_to_speak("Chào", None))

    def test_robot_pass_lasts_180_days_and_matches_the_backend(self):
        auth = AuthManager("test-token-key-0123456789-0123456789")
        who = ("8f1b6a52-3c1e-4d0a-9f58-2f6f0f3a7b11", "aa:bb:cc:dd:ee:ff")
        token = "kqfj3C48fEL1IRKXqaNbT4Dig_EhlabvV12uqP5LJwI.1767000000"
        for days, valid in ((179, True), (181, False)):
            with mock.patch("core.auth.time.time", return_value=1_767_000_000 + days * 86400):
                self.assertEqual(valid, auth.verify_token(token, *who))

    def test_missing_secret_stops_with_its_name_only(self):
        import subprocess
        r = subprocess.run([sys.executable, "entrypoint.py"], capture_output=True, text=True,
                           env={"GOOGLE_API_KEY": "g-khoa-gia", "ROBOT_API_SECRET": "x"})
        self.assertEqual(1, r.returncode)
        self.assertIn("ROBOT_TOKEN_KEY, OPENAI_API_KEY", r.stderr)
        self.assertNotIn("khoa-gia", r.stderr)


if __name__ == "__main__":
    unittest.main()

"""Nghe tiếng Việt bằng Google Speech-to-Text v1 (dùng API key)."""
import asyncio
import base64
import os
import re
import wave

import httpx
import numpy as np

from config.logger import setup_logging
from core.providers.asr.base import ASRProviderBase
from core.providers.asr.dto.dto import InterfaceType

logger = setup_logging()
URL = "https://speech.googleapis.com/v1/speech:recognize"
# Các kiểu Google hay nghe nhầm tên robot
# Google chỉ nhận tối đa 60 giây mỗi lần: nói dài thì cắt ở chỗ im nhất trong 10 giây cuối của mỗi đoạn.
PART, SEARCH, MAX_PARTS = 55, 10, 4


def split(pcm, rate):
    samples, parts = np.frombuffer(pcm[:len(pcm) // 2 * 2], dtype=np.int16), []
    while len(samples) > PART * rate and len(parts) < MAX_PARTS - 1:
        step = rate // 10
        tail = samples[(PART - SEARCH) * rate:PART * rate].astype(np.float32).reshape(-1, step)
        cut = (PART - SEARCH) * rate + int(np.abs(tail).mean(axis=1).argmin()) * step + step // 2
        parts.append(samples[:cut].tobytes())
        samples = samples[cut:]
    return parts + [samples[:PART * rate].tobytes()]


NAME = re.compile(r"\b(army máy|ami mê|a mi mết|ami mết|ami mate|amimate)\b", re.IGNORECASE)


class ASRProvider(ASRProviderBase):
    def __init__(self, config: dict, delete_audio_file: bool):
        self.interface_type = InterfaceType.NON_STREAM
        self.api_key = os.environ["GOOGLE_API_KEY"]
        self.output_dir = config.get("output_dir", "tmp/")
        self.delete_audio_file = delete_audio_file

    def requires_file(self) -> bool:
        return True

    async def speech_to_text(self, opus_data, session_id, artifacts=None):
        if artifacts is None:
            return "", None
        try:
            with wave.open(artifacts.file_path, "rb") as w:
                rate, pcm = w.getframerate(), w.readframes(w.getnframes())
            texts = await asyncio.gather(*(self.listen(p, rate) for p in split(pcm, rate)))
            return NAME.sub("AmiMate", " ".join(filter(None, texts))).strip(), artifacts.file_path
        except Exception:
            logger.bind(tag=__name__, event="Google không nghe được").error("")
            return "", None

    async def listen(self, pcm, rate):
        async with httpx.AsyncClient(timeout=15) as client:
            r = await client.post(URL, headers={"X-Goog-Api-Key": self.api_key}, json={
                "config": {"encoding": "LINEAR16", "sampleRateHertz": rate, "languageCode": "vi-VN",
                           "enableAutomaticPunctuation": True,
                           "speechContexts": [{"phrases": ["AmiMate"], "boost": 15}]},
                "audio": {"content": base64.b64encode(pcm).decode()}})
        r.raise_for_status()
        return " ".join(x["alternatives"][0].get("transcript", "") for x in r.json().get("results", []) if x.get("alternatives"))


# Nạp sẵn lúc máy chủ khởi động, tránh lỗi khi nhiều robot nối cùng lúc
import core.providers.llm.openai_llm.openai_llm  # noqa: E402,F401
import core.providers.tts.google  # noqa: E402,F401
import core.providers.intent.nointent.nointent  # noqa: E402,F401
import core.providers.memory.nomem.nomem  # noqa: E402,F401

"""Nói tiếng Việt bằng Google Text-to-Speech (dùng API key)."""
import base64
import os

import requests

from core.providers.tts.base import TTSProviderBase

URL = "https://texttospeech.googleapis.com/v1/text:synthesize"


class TTSProvider(TTSProviderBase):
    def __init__(self, config, delete_audio_file):
        super().__init__(config, delete_audio_file)
        self.api_key = os.environ["GOOGLE_API_KEY"]
        self.voice = config.get("voice", "vi-VN-Neural2-A")
        self.audio_file_type = "wav"

    async def text_to_speak(self, text, output_file):
        r = requests.post(URL, headers={"X-Goog-Api-Key": self.api_key}, timeout=self.tts_timeout, json={
            "input": {"text": text}, "voice": {"languageCode": "vi-VN", "name": self.voice},
            "audioConfig": {"audioEncoding": "LINEAR16", "sampleRateHertz": 24000}})
        r.raise_for_status()
        audio = base64.b64decode(r.json()["audioContent"])
        if not output_file:
            return audio
        with open(output_file, "wb") as f:
            f.write(audio)

"""Robot ảo: nói chuyện với máy chủ robot của AmiMate mà không cần robot thật. Chỉ chạy trên máy Mac.

Cài một lần:  python3 -m venv venv && venv/bin/pip install av websockets
Chạy:         venv/bin/python robot_ao.py https://<tên miền> <mac đã đăng ký> "Câu thứ nhất" "Câu thứ hai"

Không ghi câu nào thì gõ từng câu lúc chạy, Enter để gửi, để trống rồi Enter để kết thúc.
Máy Mac đọc câu bằng giọng tiếng Việt (Linh) rồi gửi đi như giọng nói qua micro. Mỗi lần chạy là một cuộc trò chuyện.
"""
import asyncio
import json
import subprocess
import sys
import tempfile
import time
import urllib.request
import uuid
from pathlib import Path

import av
import websockets

RATE, FRAME_MS = 16000, 60


def check_in(server, mac, client=None):
    """Hỏi địa chỉ và thẻ vào cửa, giống robot lúc khởi động."""
    client = client or str(uuid.uuid5(uuid.NAMESPACE_OID, mac))
    request = urllib.request.Request(server.rstrip("/") + "/robot/ota/", b"{}", {
        "Device-Id": mac, "Client-Id": client, "Content-Type": "application/json", "User-Agent": "robot-ao"})
    with urllib.request.urlopen(request, timeout=15) as reply:
        socket = json.load(reply)["websocket"]
    return socket["url"], {"Protocol-Version": str(socket["version"]), "Device-Id": mac, "Client-Id": client,
                           "Authorization": "Bearer " + socket["token"]}


def speak(text):
    """Đổi chữ thành các gói âm thanh Opus, mỗi gói 60 ms."""
    with tempfile.TemporaryDirectory() as folder:
        source, sound = Path(folder, "a.txt"), Path(folder, "a.wav")
        source.write_text(text)
        subprocess.run(["say", "-v", "Linh", "-f", source, "-o", sound, f"--data-format=LEI16@{RATE}"], check=True)
        with av.open(str(sound)) as wav:
            pcm = b"".join(bytes(f.planes[0])[:f.samples * 2] for f in wav.decode(audio=0))
    size = RATE * FRAME_MS // 1000 * 2
    pcm = bytes(size * 5) + pcm + bytes(size * 10)
    encoder = av.CodecContext.create("libopus", "w")
    encoder.sample_rate, encoder.layout, encoder.format = RATE, "mono", "s16"
    encoder.options = {"frame_duration": str(FRAME_MS), "application": "voip"}
    packets = []
    for start in range(0, len(pcm) - size + 1, size):
        frame = av.AudioFrame(format="s16", layout="mono", samples=size // 2)
        frame.sample_rate, frame.pts = RATE, start // 2
        frame.planes[0].update(pcm[start:start + size])
        packets += encoder.encode(frame)
    return [bytes(p) for p in packets + encoder.encode(None)]


async def typed():
    """Từng câu người dùng gõ, tới khi gõ dòng trống."""
    while line := (await asyncio.to_thread(input, "\nBạn: ")).strip():
        yield line


async def each(lines):
    for line in lines:
        yield line


async def talk(server, mac, lines, client=None, show=print, wake=None):
    """Nói lần lượt từng câu. Trả về [(câu robot nghe được, câu robot đáp, giây chờ tiếng đầu tiên)]."""
    url, headers = await asyncio.to_thread(check_in, server, mac, client)
    result = []
    async with websockets.connect(url, additional_headers=headers) as ws:
        await ws.send(json.dumps({"type": "hello", "version": 1, "transport": "websocket", "audio_params": {
            "format": "opus", "sample_rate": RATE, "channels": 1, "frame_duration": FRAME_MS}}))
        session = json.loads(await asyncio.wait_for(ws.recv(), 15))["session_id"]

        async def listen(state, **more):
            await ws.send(json.dumps({"session_id": session, "type": "listen", "state": state, **more}))

        if wake:
            await listen("detect", text=wake)
            async with asyncio.timeout(15):
                while json.loads(await ws.recv()).get("state") != "stop":
                    pass
        async for line in lines if hasattr(lines, "__aiter__") else each(lines):
            packets = await asyncio.to_thread(speak, line)
            await listen("start", mode="manual")
            for packet in packets:
                await ws.send(packet)
                await asyncio.sleep(FRAME_MS / 1000)
            await listen("stop")
            start, first, heard, said = time.time(), None, "", []
            async with asyncio.timeout(60):
                async for raw in ws:
                    if isinstance(raw, bytes):
                        first = first or time.time() - start
                        continue
                    message = json.loads(raw)
                    if message["type"] == "stt":
                        heard = message.get("text")
                    elif message.get("state") == "sentence_start" and message.get("text"):
                        said.append(message["text"])
                    elif message["type"] == "tts" and message["state"] == "stop":
                        break
            result.append((heard, " ".join(said), first))
            show(f"Robot nghe: {heard}\nRobot đáp: {' '.join(said)}\n(chờ {first or 0:.1f} giây)")
    return result


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    try:
        asyncio.run(talk(sys.argv[1], sys.argv[2], sys.argv[3:] or typed()))
    except websockets.ConnectionClosed:
        print("Robot đã ngắt kết nối vì im lặng quá lâu. Chạy lại để nói cuộc mới.")
    except (EOFError, KeyboardInterrupt):
        print()

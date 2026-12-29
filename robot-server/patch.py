"""Sửa mã nguồn gốc lúc build. Chỗ nào không khớp đúng số lần thì dừng build."""
EDITS = [
    # Robot chỉ xin thẻ mới lúc khởi động, 30 ngày là quá ngắn cho robot cắm điện liên tục.
    ("core/auth.py", "60 * 60 * 24 * 30", "60 * 60 * 24 * 180", 2),

    # Giữ dấu câu trong chữ gửi về Backend và khi đọc thành tiếng.
    ("core/providers/tts/base.py", "textUtils.get_string_no_punctuation_or_emoji(", "speakable(", 2),
    ("core/providers/tts/base.py", "from core.utils import textUtils\n",
     "from core.utils import textUtils\nfrom core.amimate import speakable\n", 1),

    # Robot chỉ gửi "detect" khi nghe từ đánh thức: im lặng nghe tiếp, không coi là lời người nói.
    ("core/handle/textHandler/listenMessageHandler.py",
     'is_wakeup_words = filtered_text in conn.config.get("wakeup_words")', "is_wakeup_words = True", 1),

    # Chưa có cấu hình thì chờ tới 10 giây. Vẫn chưa có thì ngắt để robot nối lại, thay vì nói tiếng Trung.
    ("core/connection.py", "asyncio.wait_for(self.bind_completed_event.wait(), timeout=1)",
     "asyncio.wait_for(self.bind_completed_event.wait(), timeout=10)", 1),
    ("core/handle/receiveAudioHandle.py", 'async def check_bind_device(conn: "ConnectionHandler"):\n',
     'async def check_bind_device(conn: "ConnectionHandler"):\n'
     '    conn.logger.bind(tag=TAG, event="robot chưa đăng ký hoặc Backend không trả lời").warning("")\n'
     '    await conn.close()\n    return\n', 1),
    ("core/connection.py", 'ASR_UNAVAILABLE_NOTICE = "语音识别暂不可用，请查看服务端日志"',
     'ASR_UNAVAILABLE_NOTICE = "Mình đang hơi bận, bạn thử lại sau nhé."', 1),
    ("core/connection.py", 'self.logger.bind(tag=TAG).info("TTS上报线程已启动")',
     'self.logger.bind(tag=TAG, event="robot đã kết nối").warning("")', 1),

    # Ngắt kết nối thì gửi nốt các câu còn chờ, rồi mới đặt tên cuộc trò chuyện.
    ("core/connection.py", 'while not self.stop_event.is_set():\n            try:\n                # 从队列获取数据',
     'while not (self.stop_event.is_set() and self.report_queue.empty()):\n            try:\n                # 从队列获取数据', 1),
    ("core/connection.py", "if not self.stop_event.is_set():\n                        self._process_report(*item)",
     "self._process_report(*item)", 1),
    ("core/connection.py", "self.clear_queues(include_reports=True)", "self.clear_queues()", 1),
    ("core/connection.py", 'self.logger.bind(tag=TAG).info("聊天记录上报线程已退出")', "save_title(self)", 1),
    ("core/connection.py", "if self.session_id and self.chat_history_conf != 0:\n                def generate_title_task",
     "if False:  # đã chuyển sang save_title\n                def generate_title_task", 1),
    ("core/connection.py", "from core.utils import textUtils\n",
     "from core.utils import textUtils\nfrom core.amimate import save_title\n", 1),
    ("config/manage_api_client.py", "async def generate_and_save_chat_title(instance, session_id: str)",
     "async def generate_and_save_chat_title(instance, session_id: str, title: str = None)", 1),
    ("config/manage_api_client.py", 'f"/agent/chat-title/{session_id}/generate",\n',
     'f"/agent/chat-title/{session_id}/generate",\n        json={"title": title},\n', 1),

    # Không cần bàn phím, và âm thanh WAV không cần ffmpeg.
    ("app.py", "await ainput()  # 异步等待输入，消费回车", "await asyncio.sleep(3600)", 1),
    ("app.py", "    check_ffmpeg_installed()\n", "", 1),
]

for path, old, new, times in EDITS:
    with open(path, encoding="utf-8") as f:
        text = f.read()
    if text.count(old) != times:
        raise SystemExit(f"{path}: cần {times} chỗ, thấy {text.count(old)}: {old[:60]!r}")
    with open(path, "w", encoding="utf-8") as f:
        f.write(text.replace(old, new))
print(f"Đã sửa {len(EDITS)} chỗ")

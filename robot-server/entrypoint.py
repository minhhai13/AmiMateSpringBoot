"""Đọc bí mật từ biến môi trường, viết cấu hình vào RAM (tmpfs) rồi chạy máy chủ."""
import json
import os
import sys

NEEDED = ("ROBOT_API_SECRET", "ROBOT_TOKEN_KEY", "GOOGLE_API_KEY", "OPENAI_API_KEY")

missing = [name for name in NEEDED if not os.environ.get(name, "").strip()]
if missing:
    sys.exit("Thiếu biến môi trường: " + ", ".join(missing))

config = {
    "server": {
        "ip": "0.0.0.0", "port": 8000, "http_port": 8003,
        "vision_explain": "http://localhost:8003/mcp/vision/explain",
        "auth_key": os.environ["ROBOT_TOKEN_KEY"],
    },
    "manager-api": {
        "url": os.environ.get("BACKEND_URL", "http://backend:8080/internal/robot"),
        "secret": os.environ["ROBOT_API_SECRET"],
        "timeout": 10,
    },
    "prompt_template": "prompt.txt",
}
with open(os.open("data/.config.yaml", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
    json.dump(config, f)  # JSON cũng là YAML hợp lệ

os.execv(sys.executable, [sys.executable, "app.py"])

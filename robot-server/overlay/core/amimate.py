"""Phần nhỏ của AmiMate mà mã nguồn gốc gọi vào (xem patch.py)."""
import asyncio

from config.logger import setup_logging
from config.manage_api_client import generate_and_save_chat_title
from core.utils.textUtils import is_emoji

logger = setup_logging()


def speakable(text):
    """Bỏ emoji, giữ dấu câu. Không còn chữ hay số nào thì trả về rỗng."""
    text = "".join(c for c in text if not is_emoji(c)).strip()
    return text if any(c.isalnum() for c in text) else ""


def save_title(conn):
    """Nhờ AI đặt tên khi nói xong. Lỗi thì Backend giữ tên tạm là câu đầu tiên."""
    try:
        said = [(m.role, m.content) for m in conn.dialogue.dialogue
                if m.role in ("user", "assistant") and m.content and not m.is_temporary]
        if any(role == "user" for role, _ in said) and (title := conn.llm.title(said)):
            asyncio.run(generate_and_save_chat_title(conn.session_id, title))
    except Exception:
        logger.bind(tag=__name__, event="không đặt được tên cuộc trò chuyện").warning("")

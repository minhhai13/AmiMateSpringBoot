"""Nhật ký không có nội dung trò chuyện.

Mã nguồn gốc ghi cả câu người nói và câu robot đáp vào thông báo. Bản này chỉ in giờ, mức, vị trí,
loại lỗi và mã HTTP. Muốn in chữ thì phải ghi rõ: logger.bind(event="...").
"""
import logging
import sys
import threading

from loguru import logger

SERVER_VERSION = "amimate"


def _reason(error):
    if error is None:
        return ""
    status = getattr(error, "status_code", None) or getattr(getattr(error, "response", None), "status_code", None)
    return f" {type(error).__name__}" + (f" HTTP {status}" if status else "")


def _write(message):
    r = message.record
    error = r["exception"].value if r["exception"] else sys.exc_info()[1]
    event = r["extra"].get("event")
    sys.stdout.write(f"{r['time']:YYYY-MM-DD HH:mm:ss} {r['level'].name} {r['extra'].get('tag') or r['name']}:{r['line']}"
                     f"{' ' + event if event else ''}{_reason(error)}\n")


class _Bridge(logging.Handler):
    def emit(self, record):
        error = record.exc_info[1] if record.exc_info else None
        logger.bind(tag=record.name).opt(exception=error).log(
            "ERROR" if record.levelno >= logging.ERROR else "WARNING", "")


def _thread_failed(args):
    logger.bind(tag="thread").opt(exception=args.exc_value).error("")


logger.remove()
logger.add(_write, level="WARNING", format="{message}", backtrace=False, diagnose=False)
logging.basicConfig(handlers=[_Bridge()], level=logging.WARNING, force=True)
threading.excepthook = _thread_failed


def setup_logging(config=None):
    return logger


def create_connection_logger(selected_module_str):
    return logger


def build_module_string(selected_module):
    return ""

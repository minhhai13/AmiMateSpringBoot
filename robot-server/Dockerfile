FROM python:3.10-slim-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends libopus0 && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/server
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
# Git tự kiểm tra nội dung theo mã commit, nên luôn tải về đúng một bản.
ADD https://github.com/xinnan-tech/xiaozhi-esp32-server.git#d5099bff97f99ff80b07412e91b73c912b553294:main/xiaozhi-server .
COPY overlay/ .
COPY patch.py entrypoint.py prompt.txt NOTICE LICENSE.xiaozhi-esp32-server ./
RUN python patch.py && rm -rf patch.py music test performance_tester* plugins_func/functions/get_news_from_*.py \
    && python -m compileall -q app.py config core \
    && useradd --uid 10001 --no-create-home robot \
    && install -d -o robot -m 700 data tmp config/assets/wakeup_words
USER robot
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 MALLOC_ARENA_MAX=2
EXPOSE 8000
CMD ["python", "entrypoint.py"]

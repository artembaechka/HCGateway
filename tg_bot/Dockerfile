FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt /app/requirements.txt
RUN pip install --no-cache-dir -r requirements.txt
COPY __init__.py main.py api.py /app/tg_bot/
ENV PYTHONUNBUFFERED=1 STATE_PATH=/data/bot.sqlite3
CMD ["python", "-m", "tg_bot.main"]

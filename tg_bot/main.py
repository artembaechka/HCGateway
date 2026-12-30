import logging
import os
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
import sqlite3
import time
from zoneinfo import ZoneInfo

from dotenv import load_dotenv

from tg_bot.api import GatewayClient, TelegramClient


LOGGER = logging.getLogger(__name__)


@dataclass(frozen=True)
class Sleep:
    start: datetime
    end: datetime


def parse_time(value):
    parsed = datetime.fromisoformat(value.replace('Z', '+00:00'))
    if parsed.tzinfo is None:
        raise ValueError('Timestamp must include a timezone')
    return parsed.astimezone(timezone.utc)


def parse_sleep(record, source=''):
    if source and record.get('app') != source:
        return None
    try:
        sleep = Sleep(parse_time(record['start']), parse_time(record['end']))
        return sleep if sleep.end > sleep.start else None
    except (KeyError, ValueError, TypeError, AttributeError):
        return None


def merge_sleeps(sleeps, gap):
    merged = []
    for sleep in sorted(sleeps, key=lambda item: item.start):
        if merged and sleep.start <= merged[-1].end + gap:
            merged[-1] = Sleep(merged[-1].start, max(merged[-1].end, sleep.end))
        else:
            merged.append(sleep)
    return merged


def format_message(sleep, zone):
    start = sleep.start.astimezone(zone)
    end = sleep.end.astimezone(zone)
    minutes = int((sleep.end - sleep.start).total_seconds() // 60)
    hours, minutes = divmod(minutes, 60)
    return (
        f'Сон с {start:%H:%M} до {end:%H:%M}. Длительность {hours}:{minutes:02d} мин'
    )


class State:
    def __init__(self, path):
        Path(path).parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(path)
        self.db.execute('CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT)')
        self.db.execute(
            'CREATE TABLE IF NOT EXISTS seen (start REAL, end REAL, PRIMARY KEY (start, end))'
        )
        self.db.execute(
            'CREATE TABLE IF NOT EXISTS observed '
            '(start REAL PRIMARY KEY, end REAL, changed_at REAL, last_seen REAL)'
        )
        self.db.execute(
            'CREATE TABLE IF NOT EXISTS posts '
            '(start REAL PRIMARY KEY, end REAL, message_id INTEGER NOT NULL)'
        )

    def bind(self, identity):
        row = self.db.execute("SELECT value FROM meta WHERE key = 'identity'").fetchone()
        if row and row[0] != identity:
            raise ValueError('Для другого аккаунта или чата укажите отдельный STATE_PATH')
        with self.db:
            self.db.execute("INSERT OR IGNORE INTO meta VALUES ('identity', ?)", (identity,))

    @property
    def initialized(self):
        return self.db.execute("SELECT 1 FROM meta WHERE key = 'initialized'").fetchone() is not None

    def remember(self, sleep):
        with self.db:
            self.db.execute(
                'INSERT OR IGNORE INTO seen VALUES (?, ?)',
                (sleep.start.timestamp(), sleep.end.timestamp())
            )

    def seen(self, sleep, gap=timedelta()):
        # Overlaps also cover replacement IDs and duplicate records from other apps.
        return self.db.execute(
            'SELECT 1 FROM seen WHERE start <= ? AND end >= ? LIMIT 1',
            ((sleep.end + gap).timestamp(), (sleep.start - gap).timestamp())
        ).fetchone() is not None

    def observe(self, sleep, now, max_gap):
        start, end = sleep.start.timestamp(), sleep.end.timestamp()
        observed_at = now.timestamp()
        row = self.db.execute(
            'SELECT end, changed_at, last_seen FROM observed WHERE start = ?', (start,)
        ).fetchone()
        changed_at = observed_at
        if row and row[0] == end and 0 <= observed_at - row[2] <= max_gap.total_seconds():
            changed_at = row[1]
        with self.db:
            self.db.execute(
                'INSERT OR REPLACE INTO observed VALUES (?, ?, ?, ?)',
                (start, end, changed_at, observed_at)
            )
        return timedelta(seconds=observed_at - changed_at)

    def find_post(self, sleep, gap):
        return self.db.execute(
            'SELECT start, end, message_id FROM posts WHERE start <= ? AND end >= ? '
            'ORDER BY start LIMIT 1',
            ((sleep.end + gap).timestamp(), (sleep.start - gap).timestamp())
        ).fetchone()

    def save_post(self, sleep, message_id, previous_start=None):
        with self.db:
            if previous_start is not None:
                self.db.execute('DELETE FROM posts WHERE start = ?', (previous_start,))
            self.db.execute(
                'INSERT OR REPLACE INTO posts VALUES (?, ?, ?)',
                (sleep.start.timestamp(), sleep.end.timestamp(), message_id)
            )
            self.db.execute(
                'INSERT OR IGNORE INTO seen VALUES (?, ?)',
                (sleep.start.timestamp(), sleep.end.timestamp())
            )

    def initialize(self, sleeps):
        with self.db:
            self.db.executemany(
                'INSERT OR IGNORE INTO seen VALUES (?, ?)',
                [(sleep.start.timestamp(), sleep.end.timestamp()) for sleep in sleeps]
            )
            self.db.execute("INSERT INTO meta VALUES ('initialized', '1')")


class SleepNotifier:
    def __init__(self, gateway, telegram, state, zone, source='', settle_minutes=15,
                 max_age_hours=24, stable_minutes=30, merge_gap_minutes=15, poll_seconds=900):
        self.gateway = gateway
        self.telegram = telegram
        self.state = state
        self.zone = zone
        self.source = source
        self.settle = timedelta(minutes=settle_minutes)
        self.max_age = timedelta(hours=max_age_hours)
        self.stable = timedelta(minutes=stable_minutes)
        self.merge_gap = timedelta(minutes=merge_gap_minutes)
        self.poll_interval = timedelta(seconds=poll_seconds)
        self.observation_gap = timedelta(seconds=max(poll_seconds * 2, 300))

    def poll(self, now=None):
        now = now or datetime.now(timezone.utc)
        sleeps = []
        for record in self.gateway.fetch_sleep():
            if isinstance(record, dict):
                sleep = parse_sleep(record, self.source)
                if sleep:
                    sleeps.append(sleep)
        sleeps = merge_sleeps(sleeps, self.merge_gap)
        if not self.state.initialized:
            self.state.initialize([sleep for sleep in sleeps if sleep.end <= now])
            LOGGER.info('Первый запуск: история сна запомнена без публикации')
            return
        for sleep in sleeps:
            age = now - sleep.end
            if age > self.max_age:
                continue
            post = self.state.find_post(sleep, self.merge_gap)
            if post and post[:2] == (sleep.start.timestamp(), sleep.end.timestamp()):
                continue
            if not post and self.state.seen(sleep, self.merge_gap):
                # Legacy history has no Telegram IDs, so it cannot be edited safely.
                self.state.remember(sleep)
                continue
            stable_for = self.state.observe(sleep, now, self.observation_gap)
            # Count the wake-up delay from the sleep end, without adding it again after sync.
            confirmation_window = min(self.stable, self.poll_interval)
            if age < max(self.settle, self.stable) or stable_for < confirmation_window:
                continue
            if post:
                self.telegram.edit(post[2], format_message(sleep, self.zone))
                self.state.save_post(sleep, post[2], post[0])
                LOGGER.info('Обновлена публикация после изменения сессии сна')
            else:
                message_id = self.telegram.send(format_message(sleep, self.zone))
                self.state.save_post(sleep, message_id)
                LOGGER.info('Опубликован сон после подтверждения стабильности записи')


def positive_number(name, default):
    value = int(os.environ.get(name, default))
    if value <= 0:
        raise ValueError(f'{name} должен быть больше нуля')
    return value


def main():
    load_dotenv(Path(__file__).with_name('.env'))
    logging.basicConfig(level=logging.INFO, format='%(asctime)s %(levelname)s %(message)s')
    required = ('HCGATEWAY_URL', 'HCGATEWAY_USERNAME', 'HCGATEWAY_PASSWORD',
                'TELEGRAM_BOT_TOKEN', 'TELEGRAM_CHAT_ID')
    missing = [name for name in required if not os.environ.get(name)]
    if missing:
        raise SystemExit('Заполните переменные: ' + ', '.join(missing))
    try:
        poll_seconds = positive_number('POLL_SECONDS', 900)
        settle_minutes = positive_number('SETTLE_MINUTES', 15)
        max_age_hours = positive_number('MAX_AGE_HOURS', 24)
        stable_minutes = positive_number('STABLE_MINUTES', 30)
        merge_gap_minutes = positive_number('MERGE_GAP_MINUTES', 15)
        if settle_minutes >= max_age_hours * 60:
            raise ValueError('SETTLE_MINUTES должен быть меньше MAX_AGE_HOURS × 60')
        if max(stable_minutes, merge_gap_minutes) >= max_age_hours * 60:
            raise ValueError('STABLE_MINUTES и MERGE_GAP_MINUTES должны быть меньше MAX_AGE_HOURS × 60')
        state = State(os.environ.get('STATE_PATH', str(Path(__file__).with_name('state') / 'bot.sqlite3')))
        source = os.environ.get('SLEEP_SOURCE_APP', '')
        state.bind('\n'.join((os.environ['HCGATEWAY_URL'].rstrip('/'),
                              os.environ['HCGATEWAY_USERNAME'], os.environ['TELEGRAM_CHAT_ID'], source)))
        notifier = SleepNotifier(
            GatewayClient(os.environ['HCGATEWAY_URL'], os.environ['HCGATEWAY_USERNAME'],
                          os.environ['HCGATEWAY_PASSWORD']),
            TelegramClient(os.environ['TELEGRAM_BOT_TOKEN'], os.environ['TELEGRAM_CHAT_ID'],
                           os.environ.get('TELEGRAM_PROXY_URL', '')),
            state, ZoneInfo(os.environ.get('TIMEZONE', 'Asia/Chita')),
            source, settle_minutes, max_age_hours, stable_minutes, merge_gap_minutes, poll_seconds
        )
    except (ValueError, KeyError) as error:
        raise SystemExit(str(error)) from None
    LOGGER.info('Бот запущен; проверка: %s с, ожидание от конца сна: %s мин, объединение пауз: %s мин',
                poll_seconds, stable_minutes, merge_gap_minutes)
    try:
        while True:
            try:
                notifier.poll()
            except Exception as error:
                # Request exception messages may contain the bot token in their URL.
                LOGGER.error('Проверка не удалась (%s); повтор через %s с',
                             type(error).__name__, poll_seconds)
            time.sleep(poll_seconds)
    except KeyboardInterrupt:
        LOGGER.info('Бот остановлен')
    finally:
        state.db.close()


if __name__ == '__main__':
    main()

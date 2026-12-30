from datetime import datetime, timedelta, timezone
from pathlib import Path
import os
import tempfile
import unittest
from unittest.mock import Mock, patch
from zoneinfo import ZoneInfo

from tg_bot.api import ApiError, GatewayClient, TelegramClient
from tg_bot.main import SleepNotifier, State, format_message, merge_sleeps, parse_sleep


def record(start='2026-10-15T22:00:00Z', end='2026-10-16T06:30:00Z', **extra):
    return {'start': start, 'end': end, 'app': 'tracker', **extra}


class NotifierTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = str(Path(self.directory.name) / 'state.sqlite3')
        self.state = State(self.path)
        self.gateway = Mock()
        self.gateway.fetch_sleep.return_value = []
        self.telegram = Mock()
        self.telegram.send.return_value = 42
        self.now = datetime(2026, 10, 16, 7, tzinfo=timezone.utc)
        self.notifier = SleepNotifier(self.gateway, self.telegram, self.state, ZoneInfo('Asia/Chita'))
        self.notifier.stable = timedelta()

    def tearDown(self):
        self.state.db.close()
        self.directory.cleanup()

    def initialize(self):
        self.notifier.poll(self.now)

    def test_first_run_does_not_publish_history(self):
        self.gateway.fetch_sleep.return_value = [record()]
        self.initialize()
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()

    def test_new_sleep_published_once_in_local_time(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record()]
        self.notifier.poll(self.now)
        self.notifier.poll(self.now)
        self.telegram.send.assert_called_once()
        text = self.telegram.send.call_args.args[0]
        self.assertEqual(text, 'Сон с 07:00 до 15:30. Длительность 8:30 мин')

    def test_restart_and_replacement_id_do_not_repost(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record(id='first')]
        self.notifier.poll(self.now)
        self.state.db.close()
        self.state = State(self.path)
        self.notifier.state = self.state
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T06:40:00Z', id='replacement')]
        self.notifier.poll(self.now)
        self.telegram.send.assert_called_once()
        self.telegram.edit.assert_called_once()

    def test_failed_send_retries_next_poll(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record()]
        self.telegram.send.side_effect = [ApiError('offline'), 42]
        with self.assertRaises(ApiError):
            self.notifier.poll(self.now)
        self.notifier.poll(self.now)
        self.notifier.poll(self.now)
        self.assertEqual(self.telegram.send.call_count, 2)

    def test_initial_fetch_failure_does_not_initialize(self):
        self.gateway.fetch_sleep.side_effect = ApiError('offline')
        with self.assertRaises(ApiError):
            self.initialize()
        self.assertFalse(self.state.initialized)

    def test_recent_end_waits_for_settle_delay(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T06:55:00Z')]
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()
        self.notifier.poll(self.now + timedelta(minutes=15))
        self.telegram.send.assert_called_once()

    def test_old_future_and_invalid_sessions_are_ignored(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [
            record(start='2026-10-13T22:00:00Z', end='2026-10-14T06:30:00Z'),
            record(end='2026-10-17T06:30:00Z'), record(end=None), record(start='bad'),
            record(start='2026-10-16T22:00:00Z'), record(end='2026-10-16T06:30:00'),
            None
        ]
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()

    def test_source_filter_and_overlapping_sources(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record(), record(app='other')]
        self.notifier.poll(self.now)
        self.telegram.send.assert_called_once()
        self.assertIsNone(parse_sleep(record(app='other'), 'tracker'))

    def test_state_is_bound_to_account_and_chat(self):
        self.state.bind('account/chat')
        self.state.bind('account/chat')
        with self.assertRaises(ValueError):
            self.state.bind('another/chat')

    def test_offset_and_overnight_duration(self):
        sleep = parse_sleep(record(start='2026-10-15T23:30:00+09:00', end='2026-10-16T07:05:00+09:00'))
        self.assertIn('7:35 мин', format_message(sleep, ZoneInfo('Asia/Chita')))

    def test_late_sync_only_adds_one_confirmation_poll(self):
        self.initialize()
        self.notifier.stable = timedelta(minutes=30)
        self.gateway.fetch_sleep.return_value = [record()]
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()
        self.notifier.poll(self.now + timedelta(minutes=15))
        self.telegram.send.assert_called_once()

    def test_extension_restarts_confirmation_and_publishes_full_night(self):
        self.initialize()
        self.notifier.stable = timedelta(hours=1)
        self.gateway.fetch_sleep.return_value = [record(
            start='2026-10-16T04:29:00+09:00', end='2026-10-16T08:38:01+09:00')]
        first = datetime(2026, 10, 15, 23, 45, tzinfo=timezone.utc)
        self.notifier.poll(first)
        self.gateway.fetch_sleep.return_value = [record(
            start='2026-10-16T04:29:00+09:00', end='2026-10-16T08:55:01+09:00')]
        self.notifier.poll(first + timedelta(minutes=15))
        self.telegram.send.assert_not_called()
        self.gateway.fetch_sleep.return_value = [record(
            start='2026-10-16T04:29:00+09:00', end='2026-10-16T12:53:01+09:00')]
        final = datetime(2026, 10, 16, 4, tzinfo=timezone.utc)
        for minutes in (0, 15, 30, 45):
            self.notifier.poll(final + timedelta(minutes=minutes))
            self.telegram.send.assert_not_called()
        self.notifier.poll(final + timedelta(hours=1))
        self.telegram.send.assert_called_once_with('Сон с 04:29 до 12:53. Длительность 8:24 мин')

    def test_two_minute_awake_gap_is_one_sleep(self):
        sleeps = [parse_sleep(record(start='2026-10-16T04:29:00+09:00', end='2026-10-16T08:38:01+09:00')),
                  parse_sleep(record(start='2026-10-16T08:40:00+09:00', end='2026-10-16T12:53:01+09:00'))]
        merged = merge_sleeps(sleeps, timedelta(minutes=15))
        self.assertEqual(len(merged), 1)
        self.assertEqual(format_message(merged[0], ZoneInfo('Asia/Chita')),
                         'Сон с 04:29 до 12:53. Длительность 8:24 мин')
        self.assertEqual(len(merge_sleeps(sleeps, timedelta(minutes=1))), 2)

    def test_end_change_resets_confirmation_and_end_based_delay(self):
        self.initialize()
        self.notifier.stable = timedelta(minutes=30)
        self.gateway.fetch_sleep.return_value = [record()]
        for minutes in (0, 10):
            self.notifier.poll(self.now + timedelta(minutes=minutes))
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T07:10:00Z')]
        for minutes in (15, 30):
            self.notifier.poll(self.now + timedelta(minutes=minutes))
            self.telegram.send.assert_not_called()
        self.notifier.poll(self.now + timedelta(minutes=45))
        self.telegram.send.assert_called_once()

    def test_continuation_updates_same_post_after_confirmation(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record()]
        self.notifier.poll(self.now)
        self.notifier.stable = timedelta(hours=1)
        self.gateway.fetch_sleep.return_value = [record(), record(
            start='2026-10-16T06:32:00Z', end='2026-10-16T08:00:00Z')]
        first = self.now + timedelta(hours=2)
        self.notifier.poll(first)
        self.telegram.edit.assert_not_called()
        self.notifier.poll(first + timedelta(minutes=15))
        self.telegram.edit.assert_called_once_with(42, 'Сон с 07:00 до 17:00. Длительность 10:00 мин')
        self.telegram.send.assert_called_once()

    def test_long_gap_produces_separate_sleep_post(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record(), record(
            start='2026-10-16T07:30:00Z', end='2026-10-16T08:00:00Z')]
        self.notifier.poll(self.now + timedelta(hours=2))
        self.assertEqual(self.telegram.send.call_count, 2)
        self.telegram.edit.assert_not_called()

    def test_actual_morning_posts_at_0833_instead_of_0848(self):
        self.initialize()
        self.notifier.stable = timedelta(minutes=30)
        self.gateway.fetch_sleep.return_value = [record(
            start='2026-10-19T01:46:00+09:00', end='2026-10-19T07:50:01+09:00')]
        first = datetime(2026, 10, 18, 23, 18, 36, tzinfo=timezone.utc)
        self.notifier.poll(first)
        self.telegram.send.assert_not_called()
        self.notifier.poll(first + timedelta(minutes=15))
        self.telegram.send.assert_called_once()

    def test_timely_sync_waits_until_30_minutes_after_end(self):
        self.initialize()
        self.notifier.stable = timedelta(minutes=30)
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T07:00:00Z')]
        self.notifier.poll(self.now)
        self.notifier.poll(self.now + timedelta(minutes=15))
        self.telegram.send.assert_not_called()
        self.notifier.poll(self.now + timedelta(minutes=30))
        self.telegram.send.assert_called_once()

    def test_future_continuation_blocks_early_post(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record(), record(
            start='2026-10-16T06:32:00Z', end='2026-10-16T07:10:00Z')]
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()

    def test_confirmation_survives_restart_but_not_long_offline_gap(self):
        self.initialize()
        self.notifier.stable = timedelta(hours=1)
        self.gateway.fetch_sleep.return_value = [record()]
        self.notifier.poll(self.now)
        self.notifier.poll(self.now + timedelta(minutes=15))
        self.state.db.close()
        self.state = State(self.path)
        self.notifier.state = self.state
        for minutes in (30, 45, 60):
            self.notifier.poll(self.now + timedelta(minutes=minutes))
        self.telegram.send.assert_called_once()
        self.telegram.reset_mock()
        self.gateway.fetch_sleep.return_value = [record(
            start='2026-10-16T08:30:00Z', end='2026-10-16T09:00:00Z')]
        self.notifier.poll(self.now + timedelta(hours=3))
        self.notifier.poll(self.now + timedelta(hours=5))
        self.telegram.send.assert_not_called()

    def test_failed_edit_retries_without_new_post(self):
        self.initialize()
        self.gateway.fetch_sleep.return_value = [record()]
        self.notifier.poll(self.now)
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T06:40:00Z')]
        self.telegram.edit.side_effect = [ApiError('offline'), None]
        with self.assertRaises(ApiError):
            self.notifier.poll(self.now)
        self.notifier.poll(self.now)
        self.notifier.poll(self.now)
        self.telegram.send.assert_called_once()
        self.assertEqual(self.telegram.edit.call_count, 2)

    def test_legacy_seen_history_does_not_create_duplicate_post(self):
        self.state.initialize([parse_sleep(record())])
        self.gateway.fetch_sleep.return_value = [record(end='2026-10-16T06:40:00Z')]
        self.notifier.poll(self.now)
        self.telegram.send.assert_not_called()
        self.telegram.edit.assert_not_called()


class ClientsTest(unittest.TestCase):
    def test_telegram_proxy_routing_ignores_environment_overrides(self):
        environment = {'HTTPS_PROXY': 'http://wrong-proxy:8080', 'NO_PROXY': '*'}
        for proxy in ('http://user:password@proxy:8080', 'https://proxy:8443',
                      'socks5://proxy:1080', 'socks5h://user:password@proxy:1080'):
            with self.subTest(proxy=proxy), patch.dict(os.environ, environment):
                telegram = TelegramClient('secret', '@channel', proxy)
                with patch.object(telegram.session, 'send', return_value=self.response(200, {'ok': True, 'result': {'message_id': 42}})) as send:
                    telegram.send('test')
                self.assertEqual(send.call_args.kwargs['proxies']['https'], proxy)
                self.assertTrue(send.call_args.kwargs['verify'])
                self.assertEqual(send.call_args.kwargs['timeout'], 30)

    def test_gateway_and_unconfigured_telegram_stay_direct(self):
        environment = {'HTTP_PROXY': 'http://wrong:8080', 'HTTPS_PROXY': 'http://wrong:8080',
                       'ALL_PROXY': 'socks5h://wrong:1080'}
        with patch.dict(os.environ, environment):
            telegram = TelegramClient('secret', '@channel')
            with patch.object(telegram.session, 'send', return_value=self.response(200, {'ok': True, 'result': {'message_id': 42}})) as send:
                telegram.send('test')
            self.assertEqual(dict(send.call_args.kwargs['proxies']), {})
            gateway = GatewayClient('http://api:6644', 'user', 'password')
            gateway.token = 'access'
            with patch.object(gateway.session, 'send', return_value=self.response(200, [])) as send:
                gateway.fetch_sleep()
            self.assertEqual(dict(send.call_args.kwargs['proxies']), {})

    def test_invalid_proxy_fails_without_exposing_credentials(self):
        for proxy in ('ftp://user:secret@proxy:21', 'http://', 'http://user:secret@proxy:bad',
                      'http://proxy:99999', 'http://proxy:0', 'http://proxy/path'):
            with self.subTest(proxy=proxy), self.assertRaises(ValueError) as raised:
                TelegramClient('token', '@channel', proxy)
            self.assertNotIn('secret', str(raised.exception))
            self.assertIn('TELEGRAM_PROXY_URL', str(raised.exception))

    @staticmethod
    def response(status, data):
        response = Mock(status_code=status, ok=200 <= status < 300)
        response.json.return_value = data
        return response

    def test_expired_access_token_refreshes_and_repeats_fetch(self):
        gateway = GatewayClient('http://api:6644/', 'user', 'password')
        gateway.token = 'expired'
        gateway.refresh_token = 'refresh'
        gateway.session = Mock()
        gateway.session.post.side_effect = [
            self.response(403, {}),
            self.response(200, {'token': 'renewed', 'refresh': 'refresh'}),
            self.response(200, [record()])
        ]
        self.assertEqual(gateway.fetch_sleep(), [record()])
        self.assertEqual(gateway.session.post.call_args.kwargs['headers'], {'Authorization': 'Bearer renewed'})

    def test_rejected_refresh_falls_back_to_login(self):
        gateway = GatewayClient('http://api:6644', 'user', 'password')
        gateway.refresh_token = 'expired'
        gateway.session = Mock()
        gateway.session.post.side_effect = [
            self.response(403, {}),
            self.response(201, {'token': 'new', 'refresh': 'new-refresh'})
        ]
        gateway.authenticate()
        self.assertEqual(gateway.token, 'new')

    def test_telegram_failure_is_not_success(self):
        telegram = TelegramClient('secret', '@channel')
        telegram.session = Mock()
        telegram.session.post.return_value = self.response(200, {'ok': False})
        with self.assertRaises(ApiError):
            telegram.send('hello')

    def test_telegram_edit_preserves_message_id_and_proxy(self):
        telegram = TelegramClient('secret', '@channel', 'socks5h://proxy:1080')
        with patch.object(telegram.session, 'send', return_value=self.response(200, {'ok': True})) as send:
            telegram.edit(42, 'updated')
        request = send.call_args.args[0]
        self.assertTrue(request.url.endswith('/editMessageText'))
        self.assertIn(b'"message_id": 42', request.body)
        self.assertEqual(send.call_args.kwargs['proxies']['https'], 'socks5h://proxy:1080')

    def test_telegram_already_updated_is_success(self):
        telegram = TelegramClient('secret', '@channel')
        telegram.session = Mock()
        telegram.session.post.return_value = self.response(
            400, {'ok': False, 'description': 'Bad Request: message is not modified'})
        telegram.edit(42, 'same text')


if __name__ == '__main__':
    unittest.main()

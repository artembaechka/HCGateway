from urllib.parse import urlsplit

import requests


class ApiError(Exception):
    pass


class GatewayClient:
    def __init__(self, url, username, password):
        self.url = url.rstrip('/')
        self.username = username
        self.password = password
        self.token = None
        self.refresh_token = None
        self.session = requests.Session()
        self.session.trust_env = False

    def authenticate(self):
        if self.refresh_token:
            response = self.session.post(
                f'{self.url}/api/v2/refresh',
                json={'refresh': self.refresh_token}, timeout=30
            )
            if response.status_code == 200:
                self._save_tokens(response)
                return
        response = self.session.post(
            f'{self.url}/api/v2/login',
            json={'username': self.username, 'password': self.password}, timeout=30
        )
        self._save_tokens(response)

    def _save_tokens(self, response):
        if not response.ok:
            raise ApiError(f'HCGateway: HTTP {response.status_code}')
        payload = response.json()
        self.token = payload['token']
        self.refresh_token = payload['refresh']

    def fetch_sleep(self):
        if not self.token:
            self.authenticate()
        for attempt in range(2):
            response = self.session.post(
                f'{self.url}/api/v2/fetch/sleepSession',
                headers={'Authorization': f'Bearer {self.token}'},
                json={'queries': {}, 'limit': 0}, timeout=30
            )
            if response.status_code in (401, 403) and attempt == 0:
                self.authenticate()
                continue
            if not response.ok:
                raise ApiError(f'HCGateway: HTTP {response.status_code}')
            payload = response.json()
            if not isinstance(payload, list):
                raise ApiError('HCGateway: ожидался список записей сна')
            return payload


class TelegramClient:
    def __init__(self, token, chat_id, proxy_url=''):
        self.url = f'https://api.telegram.org/bot{token}/sendMessage'
        self.chat_id = chat_id
        self.session = requests.Session()
        self.session.trust_env = False
        proxy_url = proxy_url.strip()
        if proxy_url:
            try:
                proxy = urlsplit(proxy_url)
                if (proxy.scheme not in {'http', 'https', 'socks5', 'socks5h'}
                        or not proxy.hostname or proxy.port == 0
                        or proxy.path not in ('', '/') or proxy.query or proxy.fragment):
                    raise ValueError
            except ValueError:
                raise ValueError(
                    'TELEGRAM_PROXY_URL: укажите URL HTTP(S) или SOCKS5-прокси с хостом и корректным портом'
                ) from None
            self.session.proxies.update({'http': proxy_url, 'https': proxy_url})

    def send(self, text):
        response = self.session.post(
            self.url, json={'chat_id': self.chat_id, 'text': text}, timeout=30
        )
        if not response.ok:
            raise ApiError(f'Telegram: HTTP {response.status_code}')
        payload = response.json()
        if payload.get('ok') is not True:
            raise ApiError('Telegram: сообщение не принято')
        return payload['result']['message_id']

    def edit(self, message_id, text):
        response = self.session.post(
            self.url.rsplit('/', 1)[0] + '/editMessageText',
            json={'chat_id': self.chat_id, 'message_id': message_id, 'text': text}, timeout=30
        )
        payload = response.json()
        if (response.status_code == 400
                and 'message is not modified' in payload.get('description', '').lower()):
            return
        if not response.ok or payload.get('ok') is not True:
            raise ApiError(f'Telegram: не удалось обновить сообщение, HTTP {response.status_code}')

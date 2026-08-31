import datetime
import json
import os
import unittest

from argon2.exceptions import VerifyMismatchError
from cryptography.fernet import Fernet
from flask import Flask

os.environ.setdefault('MONGO_URI', 'mongodb://localhost:27017')

from apiVersions.v2 import routes


class FakeCursor(list):
    def sort(self, key, direction):
        super().sort(key=lambda document: document.get(key) or '', reverse=direction < 0)
        return self

    def limit(self, amount):
        return FakeCursor(self[:amount])


class FakeCollection:
    def __init__(self, documents=None):
        self.documents = documents or []

    @staticmethod
    def matches(document, query):
        for key, expected in query.items():
            if isinstance(expected, dict) and '$exists' in expected:
                if (key in document) != expected['$exists']:
                    return False
            elif document.get(key) != expected:
                return False
        return True

    def find_one(self, query):
        return next((document for document in self.documents if self.matches(document, query)), None)

    def update_one(self, query, update):
        document = self.find_one(query)
        if not document:
            return
        document.update(update.get('$set', {}))
        for key in update.get('$unset', {}):
            document.pop(key, None)

    def find(self, query):
        return FakeCursor([
            document.copy()
            for document in self.documents
            if self.matches(document, query)
        ])


class FakeDatabase:
    def __init__(self, collections):
        self.collections = collections

    def __getitem__(self, name):
        return self.collections[name]


class FakeMongo:
    def __init__(self, databases):
        self.databases = databases

    def __getitem__(self, name):
        return self.databases[name]


class PasswordChangeTest(unittest.TestCase):
    def setUp(self):
        self.user_id = 'user-1'
        self.old_token = 'old-access-token'
        self.old_password_hash = routes.ph.hash('old-password')
        self.legacy_key = routes.legacy_data_key(self.old_password_hash)
        encrypted_data = Fernet(self.legacy_key.encode()).encrypt(
            json.dumps({'title': 'Сон до смены пароля'}).encode()
        ).decode()

        self.user = {
            '_id': self.user_id,
            'username': 'tester',
            'password': self.old_password_hash,
            'token': self.old_token,
            'refresh': 'old-refresh-token',
            'expiry': datetime.datetime.now() + datetime.timedelta(hours=1)
        }
        self.users = FakeCollection([self.user])
        self.sleep_sessions = FakeCollection([{
            '_id': 'sleep-1',
            'id': 'sleep-1',
            'data': encrypted_data,
            'app': 'test',
            'start': '2026-08-30T22:00:00Z',
            'end': '2026-08-31T06:00:00Z'
        }])

        self.original_mongo = routes.mongo
        routes.mongo = FakeMongo({
            'hcgateway': FakeDatabase({'users': self.users}),
            f'hcgateway_{self.user_id}': FakeDatabase({'sleepSession': self.sleep_sessions})
        })

        app = Flask(__name__)
        app.register_blueprint(routes.v2)
        self.client = app.test_client()

    def tearDown(self):
        routes.mongo = self.original_mongo

    def test_password_change_preserves_legacy_encrypted_data_and_rotates_tokens(self):
        response = self.client.put(
            '/api/v2/password',
            headers={'Authorization': f'Bearer {self.old_token}'},
            json={
                'currentPassword': 'old-password',
                'newPassword': 'new-password'
            }
        )

        self.assertEqual(response.status_code, 200)
        payload = response.get_json()
        self.assertNotEqual(payload['token'], self.old_token)
        self.assertEqual(self.user['data_key'], self.legacy_key)
        self.assertTrue(routes.ph.verify(self.user['password'], 'new-password'))
        with self.assertRaises(VerifyMismatchError):
            routes.ph.verify(self.user['password'], 'old-password')

        old_session_response = self.client.post(
            '/api/v2/fetch/sleepSession',
            headers={'Authorization': f'Bearer {self.old_token}'},
            json={'queries': {}}
        )
        self.assertEqual(old_session_response.status_code, 403)

        fetch_response = self.client.post(
            '/api/v2/fetch/sleepSession',
            headers={'Authorization': f"Bearer {payload['token']}"},
            json={'queries': {}}
        )
        self.assertEqual(fetch_response.status_code, 200)
        self.assertEqual(fetch_response.get_json()[0]['data']['title'], 'Сон до смены пароля')

    def test_wrong_current_password_does_not_change_user(self):
        response = self.client.put(
            '/api/v2/password',
            headers={'Authorization': f'Bearer {self.old_token}'},
            json={
                'currentPassword': 'wrong-password',
                'newPassword': 'new-password'
            }
        )

        self.assertEqual(response.status_code, 422)
        self.assertEqual(response.get_json()['error'], 'invalid current password')
        self.assertEqual(self.user['password'], self.old_password_hash)
        self.assertNotIn('data_key', self.user)


if __name__ == '__main__':
    unittest.main()

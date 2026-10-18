import datetime
import os
import unittest
from unittest.mock import MagicMock, patch

from flask import Flask

os.environ.setdefault('MONGO_URI', 'mongodb://localhost:27017')

from apiVersions.v2 import routes


class RegistrationToggleTest(unittest.TestCase):
    def setUp(self):
        self.users = MagicMock()
        self.database = {'users': self.users}
        self.mongo = {'hcgateway': self.database}
        self.mongo_patch = patch.object(routes, 'mongo', self.mongo)
        self.mongo_patch.start()

        app = Flask(__name__)
        app.register_blueprint(routes.v2)
        self.client = app.test_client()

    def tearDown(self):
        self.mongo_patch.stop()

    def test_disabled_registration_rejects_new_user_without_creating_account(self):
        self.users.find_one.return_value = None

        with patch.dict(os.environ, {'REGISTRATION_ENABLED': 'false'}):
            response = self.client.post('/api/v2/login', json={
                'username': 'new-user', 'password': 'password'
            })

        self.assertEqual(response.status_code, 403)
        self.assertEqual(response.get_json(), {'error': 'registration is disabled'})
        self.users.insert_one.assert_not_called()

    def test_disabled_registration_allows_existing_user_to_log_in(self):
        self.users.find_one.return_value = {
            '_id': 'existing-user',
            'username': 'existing-user',
            'password': routes.ph.hash('password'),
            'token': 'existing-token',
            'refresh': 'existing-refresh',
            'expiry': datetime.datetime.now() + datetime.timedelta(hours=1),
            'data_key': 'existing-key'
        }

        with patch.dict(os.environ, {'REGISTRATION_ENABLED': 'false'}):
            response = self.client.post('/api/v2/login', json={
                'username': 'existing-user', 'password': 'password'
            })

        self.assertEqual(response.status_code, 201)
        self.assertEqual(response.get_json()['token'], 'existing-token')
        self.users.insert_one.assert_not_called()

    def test_registration_is_enabled_by_default(self):
        self.users.find_one.return_value = None

        with patch.dict(os.environ):
            os.environ.pop('REGISTRATION_ENABLED', None)
            response = self.client.post('/api/v2/login', json={
                'username': 'new-user', 'password': 'password'
            })

        self.assertEqual(response.status_code, 201)
        self.users.insert_one.assert_called_once()


if __name__ == '__main__':
    unittest.main()

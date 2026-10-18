from flask import Blueprint, request, jsonify, g
import os, json
from dotenv import load_dotenv
load_dotenv()

import pymongo
from bson.objectid import ObjectId
from bson.errors import *
mongo = pymongo.MongoClient(os.environ['MONGO_URI'])

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError
ph = PasswordHasher()

from cryptography.fernet import Fernet
import base64, secrets, datetime

v2 = Blueprint('v2', __name__, url_prefix='/api/v2/')


def legacy_data_key(password_hash):
    return base64.urlsafe_b64encode(password_hash.encode("utf-8").ljust(32)[:32]).decode()


def get_data_fernet(user):
    data_key = user.get('data_key') or legacy_data_key(user['password'])
    return Fernet(data_key.encode())


def get_or_create_data_key(user_store, user):
    if user.get('data_key'):
        return user['data_key']

    data_key = legacy_data_key(user['password'])
    user_store.update_one(
        {'_id': user['_id'], 'data_key': {'$exists': False}},
        {"$set": {'data_key': data_key}}
    )
    return data_key

def cleanup_superseded_sleep_session(collection, itemid, app, starttime, endtime):
    if not starttime or not endtime:
        return

    collection.delete_many({
        "_id": {"$ne": itemid},
        "app": app,
        "start": starttime,
        "end": {"$lt": endtime}
    })

@v2.before_request
def before_request():
    if request.endpoint == 'v2.login' or request.endpoint == 'v2.refresh':
        return
    
    if not request.headers.get('Authorization'):
        return jsonify({'error': 'no token provided'}), 400

    token = request.headers.get('Authorization').split(' ')[1]
    db = mongo['hcgateway']
    usrStore = db['users']

    user = usrStore.find_one({'token': token})

    if not user:
        return jsonify({'error': 'invalid token'}), 403
    
    if datetime.datetime.now() > user['expiry']:
        return jsonify({'error': 'token expired. Use /api/v2/login to reauthenticate.'}), 403
    
    g.user = user['_id']

    return

@v2.route("/login", methods=['POST'])
def login(): 
    if not request.json or not 'username' in request.json or not 'password' in request.json:
        return jsonify({'error': 'invalid request'}), 400
    username = request.json['username']
    password = request.json['password']

    db = mongo['hcgateway']
    usrStore = db['users']

    user = usrStore.find_one({'username': username})

    if not user:
        if os.environ.get('REGISTRATION_ENABLED', 'true').strip().lower() not in {'1', 'true', 'yes', 'on'}:
            return jsonify({'error': 'registration is disabled'}), 403

        user = str(ObjectId())
        password_hash = ph.hash(password)
        usrStore.insert_one({
            '_id': user,
            'username': username,
            'password': password_hash,
            'data_key': Fernet.generate_key().decode()
        })

        token = secrets.token_urlsafe(32)
        refresh = secrets.token_urlsafe(32)
        expiryDate = datetime.datetime.now() + datetime.timedelta(hours=12)
        usrStore.update_one({'_id': str(user)}, {"$set": {'token': token, 'refresh': refresh, 'expiry': expiryDate}})

        return jsonify({
            "token": token,
            "refresh": refresh,
            "expiry": expiryDate.isoformat()
        }), 201
    
    try:
        ph.verify(user['password'], password)
    except (InvalidHashError, VerificationError):
        return jsonify({'error': 'invalid password'}), 403

    get_or_create_data_key(usrStore, user)
        
    sessid = user['_id']

    if not "expiry" in user or datetime.datetime.now() > user['expiry']:
        token = secrets.token_urlsafe(32)
        refresh = secrets.token_urlsafe(32)
        expiryDate = datetime.datetime.now() + datetime.timedelta(hours=12)
        usrStore.update_one({'_id': sessid}, {"$set": {'token': token, 'refresh': refresh, 'expiry': expiryDate}})

    else:
        token = user['token']
        refresh = user['refresh']
        expiryDate = user['expiry']

    return jsonify({
            "token": token,
            "refresh": refresh,
            "expiry": expiryDate.isoformat()
    }), 201


@v2.route("/password", methods=['PUT'])
def change_password():
    if not request.json or 'currentPassword' not in request.json or 'newPassword' not in request.json:
        return jsonify({'error': 'invalid request'}), 400

    current_password = request.json['currentPassword']
    new_password = request.json['newPassword']

    if not isinstance(current_password, str) or not isinstance(new_password, str):
        return jsonify({'error': 'passwords must be strings'}), 400
    if not current_password or not new_password:
        return jsonify({'error': 'passwords must not be empty'}), 400
    if len(current_password) > 256 or len(new_password) > 256:
        return jsonify({'error': 'password is too long'}), 400
    if len(new_password) < 8:
        return jsonify({'error': 'new password must be at least 8 characters'}), 400
    if current_password == new_password:
        return jsonify({'error': 'new password must be different'}), 400

    db = mongo['hcgateway']
    usrStore = db['users']
    user = usrStore.find_one({'_id': g.user})

    if not user:
        return jsonify({'error': 'invalid user'}), 403

    try:
        ph.verify(user['password'], current_password)
    except (InvalidHashError, VerificationError):
        return jsonify({'error': 'invalid current password'}), 422

    data_key = user.get('data_key') or legacy_data_key(user['password'])
    token = secrets.token_urlsafe(32)
    refresh = secrets.token_urlsafe(32)
    expiryDate = datetime.datetime.now() + datetime.timedelta(hours=12)

    usrStore.update_one(
        {'_id': user['_id']},
        {"$set": {
            'password': ph.hash(new_password),
            'data_key': data_key,
            'token': token,
            'refresh': refresh,
            'expiry': expiryDate
        }}
    )

    return jsonify({
        'success': True,
        'token': token,
        'refresh': refresh,
        'expiry': expiryDate.isoformat()
    }), 200


@v2.route("/refresh", methods=['POST'])
def refresh():
    if not request.json or not 'refresh' in request.json:
        return jsonify({'error': 'invalid request'}), 400

    refresh = request.json['refresh']

    db = mongo['hcgateway']
    usrStore = db['users']

    user = usrStore.find_one({'refresh': refresh})

    if not user:
        return jsonify({'error': 'invalid refresh token'}), 403
    
    token = secrets.token_urlsafe(32)
    # refresh = secrets.token_urlsafe(32) # disable refresh token rotation- design flaw, see #35
    expiryDate = datetime.datetime.now() + datetime.timedelta(hours=12)
    usrStore.update_one({'_id': user['_id']}, {"$set": {'token': token, 'refresh': refresh, 'expiry': expiryDate}})

    return jsonify({
            "token": token,
            "refresh": refresh,
            "expiry": expiryDate.isoformat()
    }), 200

@v2.route("/revoke", methods=['DELETE'])
def revoke():
    token = request.headers.get('Authorization').split(' ')[1]

    db = mongo['hcgateway']
    usrStore = db['users']

    user = usrStore.find_one({'token': token})

    if not user:
        return jsonify({'error': 'invalid refresh token'}), 403
    
    usrStore.update_one({'_id': user['_id']}, {"$unset": {'token': 1, 'refresh': 1, 'expiry': 1}})

    return jsonify({
            "success": True
    }), 200

@v2.post("/sync/<method>")
def sync(method):
    print(request.json)
    method = method[0].lower() + method[1:]
    if not method:
        return jsonify({'error': 'no method provided'}), 400
    if not "data" in request.json:
        return jsonify({'error': 'no data provided'}), 400
    
    userid = g.user
    print(userid)

    db = mongo['hcgateway']
    usrStore = db['users']

    try: user = usrStore.find_one({'_id': userid})
    except InvalidId: return jsonify({'error': 'invalid user id'}), 400

    print(user)
    fernet = get_data_fernet(user)

    data = request.json['data']
    if type(data) != list:
        data = [data]
    print(method, len(data))

    db = mongo['hcgateway_'+userid]
    collection = db[method]
    
    for item in data:
        # print(item)
        itemid = item['metadata']['id']
        dataObj = {}
        for k, v in item.items():
            if k != "metadata" and k != "time" and k != "startTime" and k != "endTime":
                dataObj[k] = v

        if "time" in item:
            starttime = item['time']
            endtime = None
        else:
            starttime = item['startTime']
            endtime = item['endTime']

        toencrypt = json.dumps(dataObj).encode()
        encrypted = fernet.encrypt(toencrypt).decode()

        # fernet.decrypt(encrypted.encode()).decode()

        # print(starttime, endtime)
        app = item['metadata']['dataOrigin']
        if method == "sleepSession":
            cleanup_superseded_sleep_session(collection, itemid, app, starttime, endtime)

        try:
            print("creating")
            collection.insert_one({"_id": itemid, "id": itemid, 'data': encrypted, "app": app, "start": starttime, "end": endtime})
        except:
            print("updating")
            collection.update_one({"_id": itemid}, {"$set": 
                                                 {'data': encrypted, "app": app, "start": starttime, "end": endtime}
                                                })

    return jsonify({'success': True}), 200

@v2.route("/fetch/<method>", methods=['POST'])
def fetch(method):
    if not method:
        return jsonify({'error': 'no method provided'}), 400

    userid = g.user
    db = mongo['hcgateway']
    usrStore = db['users']

    try: user = usrStore.find_one({'_id': userid})
    except InvalidId: return jsonify({'error': 'invalid user id'}), 400

    fernet = get_data_fernet(user)

    queries = request.json.get('queries', {})
    fetch_limit = request.json.get('limit', 0)
    
    db = mongo['hcgateway_'+userid]
    collection = db[method]
    
    docs =[]

    cursor = collection.find(queries).sort("end", -1) 
    
    if fetch_limit > 0:
        cursor = cursor.limit(fetch_limit)

    for doc in cursor:
        doc['data'] = json.loads(fernet.decrypt(doc['data'].encode()).decode())
        docs.append(doc)

    return jsonify(docs), 200

@v2.route("/push/<method>", methods=['PUT'])
def pushData(method):
    if not method:
        return jsonify({'error': 'no method provided'}), 400
    if not "data" in request.json:
        return jsonify({'error': 'no data provided'}), 400

    userid = g.user
    data = request.json['data']
    if type(data) != list:
        data = [data]

    fixedMethodName = method[0].upper() + method[1:]
    for r in data:
        r['recordType'] = fixedMethodName
        if "time" not in r and ("startTime" not in r or "endTime" not in r):
            return jsonify({'error': 'no start time or end time provided. If only one time is to be used, then use the "time" attribute instead.'}), 400
        if ("startTime" in r and "endTime" not in r) or ("startTime" not in r and "endTime" in r):
            return jsonify({'error': 'start time and end time must be provided together.'}), 400

    db = mongo['hcgateway']
    usrStore = db['users']

    try: user = usrStore.find_one({'_id': userid})
    except InvalidId: return jsonify({'error': 'invalid user id'}), 400

    return jsonify({'success': True, "message": "request has been sent to device."}), 200

@v2.route("/delete/<method>", methods=['DELETE'])
def delData(method):
    if not method:
        return jsonify({'error': 'no method provided'}), 400
    if not "uuid" in request.json:
        return jsonify({'error': 'no uuid provided'}), 400

    userid = g.user
    uuids = request.json['uuid']
    if type(uuids) != list:
        uuids = [uuids]

    fixedMethodName = method[0].upper() + method[1:]

    db = mongo['hcgateway']
    usrStore = db['users']

    try: user = usrStore.find_one({'_id': userid})
    except InvalidId: return jsonify({'error': 'invalid user id'}), 400

    return jsonify({'success': True, "message": "request has been sent to device."}), 200

@v2.delete("/sync/<method>")
def delFromDb(method):
    method = method[0].lower() + method[1:]
    if not method:
        return jsonify({'error': 'no method provided'}), 400
    if not "uuid" in request.json:
        return jsonify({'error': 'no uuid provided'}), 400

    userid = g.user
    uuids = request.json['uuid']

    if type(uuids) != list:
        uuids = [uuids]

    db = mongo['hcgateway_'+userid]
    collection = db[method]
    print(collection)
    for uuid in uuids:
        print(uuid)
        try: collection.delete_one({"_id": uuid})
        except Exception as e: print(e)

    return jsonify({'success': True}), 200

"""Mailbox for end-to-end encrypted chat between DroidCore accounts.

Phones encrypt with the Matrix protocol's Olm and Megolm. This server hands out
public keys and holds encrypted events until the receiving phone confirms them.
It can see who writes to whom and when, never what. It must not try to parse,
log or keep event contents.
"""
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import time
import uuid
from pathlib import Path

from flask import jsonify, request, send_file

from privacy import clean_label, record

ACCOUNT = re.compile(r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
DEVICE = re.compile(r'^[A-Z0-9]{10}$')
TOKEN = re.compile(r'^dc_chat_[A-Za-z0-9_-]{43}$')
KEY_ID = re.compile(r'^signed_curve25519:[A-Za-z0-9+/_=-]{1,64}$')
TXN = re.compile(r'^[A-Za-z0-9-]{8,64}$')
TYPE = re.compile(r'^[a-z][a-z0-9_.]{2,63}$')
FILE = re.compile(r'^[0-9a-f]{32}$')
DOMAIN = ':droidcore'

KEEP = 30 * 86400
MAX_DEVICES = 5
MAX_ONE_TIME_KEYS = 100
MAX_PENDING = 5000            # events waiting for one device
MAX_PENDING_FROM_ONE = 1000   # of those, from one sender
MAX_CONTENT = 12000
REPLY_BYTES = 45000           # the origin proxy allows 64 KiB
MAX_FILE = 12 * 1024 * 1024
MAX_FILES_PER_ACCOUNT = 250 * 1024 * 1024
FILE_PREFIX = '/v1/chat/files/'

SCHEMA = '''
    CREATE TABLE IF NOT EXISTS chat_devices (
        digest TEXT PRIMARY KEY,
        account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        device TEXT NOT NULL,
        label TEXT NOT NULL,
        keys TEXT,
        created INTEGER NOT NULL,
        last_seen INTEGER NOT NULL,
        UNIQUE(account_id, device));
    CREATE TABLE IF NOT EXISTS chat_keys (
        digest TEXT NOT NULL REFERENCES chat_devices(digest) ON DELETE CASCADE,
        key_id TEXT NOT NULL,
        value TEXT NOT NULL,
        fallback INTEGER NOT NULL,
        used INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY(digest, key_id));
    CREATE TABLE IF NOT EXISTS chat_events (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        digest TEXT NOT NULL REFERENCES chat_devices(digest) ON DELETE CASCADE,
        sender TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        sender_device TEXT NOT NULL,
        type TEXT NOT NULL,
        content TEXT NOT NULL,
        created INTEGER NOT NULL,
        expires INTEGER NOT NULL);
    CREATE INDEX IF NOT EXISTS chat_events_inbox ON chat_events(digest, id);
    CREATE INDEX IF NOT EXISTS chat_events_expiry ON chat_events(expires);
    CREATE TABLE IF NOT EXISTS chat_sent (
        digest TEXT NOT NULL REFERENCES chat_devices(digest) ON DELETE CASCADE,
        txn TEXT NOT NULL,
        created INTEGER NOT NULL,
        PRIMARY KEY(digest, txn));
    CREATE TABLE IF NOT EXISTS chat_watches (
        account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        peer TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        PRIMARY KEY(account_id, peer));
    CREATE INDEX IF NOT EXISTS chat_watches_peer ON chat_watches(peer);
    CREATE TABLE IF NOT EXISTS chat_blocks (
        account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        peer TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        PRIMARY KEY(account_id, peer));
    CREATE TABLE IF NOT EXISTS chat_files (
        id TEXT PRIMARY KEY,
        account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        size INTEGER NOT NULL,
        created INTEGER NOT NULL);
    CREATE INDEX IF NOT EXISTS chat_files_owner ON chat_files(account_id);
'''


def user_name(account_id):
    return '@' + account_id + DOMAIN


def account_of(user):
    if not isinstance(user, str) or not user.startswith('@') or not user.endswith(DOMAIN):
        return None
    value = user[1:-len(DOMAIN)]
    return value if ACCOUNT.fullmatch(value) else None


def compact(value):
    return json.dumps(value, separators=(',', ':'), ensure_ascii=False)


def announce_devices(db, account_id):
    """Tell the account's own phones and everyone who writes to it that its phones changed."""
    now = int(time.time())
    db.execute('''INSERT INTO chat_events(digest,sender,sender_device,type,content,created,expires)
        SELECT d.digest,?,'','dc.devices','{}',?,? FROM chat_devices d
        WHERE d.account_id=? OR d.account_id IN (SELECT account_id FROM chat_watches WHERE peer=?)''',
               (account_id, now, now + KEEP, account_id, account_id))


def remove_all_devices(db, account_id):
    """Used when the password changes, inside the caller's transaction."""
    if db.execute('DELETE FROM chat_devices WHERE account_id=?', (account_id,)).rowcount:
        announce_devices(db, account_id)


def init_chat(app, db_file, conn, authenticate, take):
    files = Path(db_file).parent / 'chat-files'

    def fail(message, status=400):
        return jsonify(error=message), status

    def body(fields, optional=()):
        data = request.get_json(silent=True) if request.is_json else None
        if not isinstance(data, dict) or set(data) - set(fields) - set(optional) or set(fields) - set(data):
            return None
        return data

    def phone():
        value = request.headers.get('Authorization', '')
        if request.headers.get('X-DroidCore-Browser') or not value.startswith('Bearer ') or not TOKEN.fullmatch(value[7:]):
            return None
        return conn().execute('SELECT * FROM chat_devices WHERE digest=?', (hashlib.sha256(value[7:].encode()).hexdigest(),)).fetchone()

    def transaction(work):
        db = conn()
        db.execute('BEGIN IMMEDIATE')
        try:
            result = work(db)
            db.commit()
            return result
        except BaseException:
            db.rollback()
            raise

    def still_there(db, me):
        return db.execute('SELECT 1 FROM chat_devices WHERE digest=?', (me['digest'],)).fetchone() is not None

    signed_out = ('This phone is signed out of chat.', 401)

    def clean():
        """Expired events and files, at most once an hour."""
        if not take('chat-clean', 1, 3600):
            return
        now = int(time.time())
        with conn() as db:
            db.execute('DELETE FROM chat_events WHERE expires<?', (now,))
            db.execute('DELETE FROM chat_sent WHERE created<?', (now - 7 * 86400,))
            db.execute('DELETE FROM chat_files WHERE created<?', (now - KEEP,))
        if files.is_dir():
            # Also covers files of deleted accounts. New uploads get an hour to be recorded.
            for path in files.iterdir():
                if path.stat().st_mtime < now - 3600 and not conn().execute('SELECT 1 FROM chat_files WHERE id=?', (path.name,)).fetchone():
                    path.unlink(missing_ok=True)

    def counts(db, digest):
        ready = db.execute('SELECT COUNT(*) FROM chat_keys WHERE digest=? AND fallback=0', (digest,)).fetchone()[0]
        spare = db.execute('SELECT COUNT(*) FROM chat_keys WHERE digest=? AND fallback=1 AND used=0', (digest,)).fetchone()[0]
        return {'one_time_keys': ready, 'unused_fallback': spare > 0}

    # --- Phones, from the account.

    @app.post('/v1/chat/enroll')
    def chat_enroll():
        row, digest = authenticate()
        if not row or request.headers.get('X-DroidCore-Browser'):
            return fail('Session expired or invalid.', 401)
        data = body(('device', 'label'))
        if data is None or not isinstance(data['device'], str) or not DEVICE.fullmatch(data['device']):
            return fail('Invalid phone.')
        if not take('chat-enroll:' + row['id'], 10, 3600):
            return fail('Try again later.', 429)
        token = 'dc_chat_' + secrets.token_urlsafe(32)
        now = int(time.time())

        def work(db):
            if not db.execute('SELECT 1 FROM sessions WHERE digest=? AND account_id=? AND expires>?', (digest, row['id'], now)).fetchone():
                return fail('Session expired or invalid.', 401)
            if db.execute('SELECT 1 FROM chat_devices WHERE account_id=? AND device=?', (row['id'], data['device'])).fetchone():
                return fail('This phone is already signed in.', 409)
            if db.execute('SELECT COUNT(*) FROM chat_devices WHERE account_id=?', (row['id'],)).fetchone()[0] >= MAX_DEVICES:
                return fail('Chat is already on %d phones. Remove one first.' % MAX_DEVICES, 409)
            db.execute('INSERT INTO chat_devices VALUES (?,?,?,?,NULL,?,?)',
                       (hashlib.sha256(token.encode()).hexdigest(), row['id'], data['device'], clean_label(data['label']), now, now))
            record(db, row['id'], 'chat_phone_added', clean_label(data['label']))
            return jsonify(token=token, user=user_name(row['id']))
        return transaction(work)

    def list_devices(account_id, current=None):
        rows = conn().execute('SELECT device,label,created,last_seen FROM chat_devices WHERE account_id=? ORDER BY created', (account_id,)).fetchall()
        return [{**dict(r), 'current': r['device'] == current} for r in rows]

    def owner():
        """A phone signed in to chat, or a normal account session."""
        me = phone()
        if me:
            return me['account_id'], me['device']
        row, _ = authenticate()
        return (row['id'], None) if row else (None, None)

    @app.get('/v1/chat/devices')
    def chat_devices():
        account_id, device = owner()
        if not account_id:
            return fail('Session expired or invalid.', 401)
        return jsonify(devices=list_devices(account_id, device))

    @app.post('/v1/chat/remove')
    def chat_remove():
        account_id, _ = owner()
        if not account_id:
            return fail('Session expired or invalid.', 401)
        data = body(('device',))
        if data is None or not isinstance(data['device'], str) or not DEVICE.fullmatch(data['device']):
            return fail('Invalid phone.')

        def work(db):
            if not db.execute('DELETE FROM chat_devices WHERE account_id=? AND device=?', (account_id, data['device'])).rowcount:
                return fail('Phone not found.', 404)
            announce_devices(db, account_id)
            record(db, account_id, 'chat_phone_removed')
            return jsonify(ok=True)
        return transaction(work)

    # --- Public keys.

    @app.post('/v1/chat/keys')
    def chat_keys():
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body((), ('device_keys', 'one_time_keys', 'fallback_keys'))
        if data is None or not all(isinstance(v, dict) for v in data.values()):
            return fail('Invalid keys.')
        user = user_name(me['account_id'])
        device_keys = data.get('device_keys')
        if device_keys and (device_keys.get('user_id') != user or device_keys.get('device_id') != me['device'] or len(compact(device_keys)) > 4000):
            return fail('Invalid keys.')
        fresh = [(k, v, 0) for k, v in data.get('one_time_keys', {}).items()] + [(k, v, 1) for k, v in data.get('fallback_keys', {}).items()]
        if any(not KEY_ID.fullmatch(k) or not isinstance(v, dict) or len(compact(v)) > 600 for k, v, _ in fresh) or len(data.get('fallback_keys', {})) > 1:
            return fail('Invalid keys.')

        def work(db):
            if not still_there(db, me):
                return fail(*signed_out)
            if device_keys:
                # A phone's identity never changes. A new identity needs a new sign-in.
                stored = db.execute('SELECT keys FROM chat_devices WHERE digest=?', (me['digest'],)).fetchone()[0]
                if stored and json.loads(stored).get('keys') != device_keys.get('keys'):
                    return fail('The keys of this phone cannot change.', 409)
                db.execute('UPDATE chat_devices SET keys=? WHERE digest=?', (compact(device_keys), me['digest']))
                if not stored:
                    announce_devices(db, me['account_id'])
            if any(f for _, _, f in fresh):
                db.execute('DELETE FROM chat_keys WHERE digest=? AND fallback=1', (me['digest'],))
            db.executemany('INSERT OR IGNORE INTO chat_keys(digest,key_id,value,fallback) VALUES (?,?,?,?)', [(me['digest'], k, compact(v), f) for k, v, f in fresh])
            if counts(db, me['digest'])['one_time_keys'] > MAX_ONE_TIME_KEYS:
                db.rollback()
                db.execute('BEGIN IMMEDIATE')
                return fail('Too many keys.', 409)
            return jsonify(counts(db, me['digest']))
        return transaction(work)

    def users(value, most):
        """Account IDs from a list or a mapping of chat users."""
        if not isinstance(value, (list, dict)) or not 1 <= len(value) <= most:
            return None
        ids = [account_of(u) for u in value]
        return None if None in ids else ids

    @app.post('/v1/chat/query')
    def chat_query():
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body(('users',))
        ids = users(data['users'], 5) if data else None
        if ids is None:
            return fail('Invalid users.')
        if not take('chat-query:' + me['account_id'], 300, 300):
            return fail('Try again later.', 429)
        result = {}

        def work(db):
            if not still_there(db, me):
                return fail(*signed_out)
            for account_id in ids:
                rows = db.execute('SELECT device,keys FROM chat_devices WHERE account_id=? AND keys IS NOT NULL', (account_id,)).fetchall()
                result[user_name(account_id)] = {r['device']: json.loads(r['keys']) for r in rows}
                if account_id != me['account_id'] and db.execute('SELECT 1 FROM accounts WHERE id=?', (account_id,)).fetchone():
                    db.execute('INSERT OR IGNORE INTO chat_watches VALUES (?,?)', (me['account_id'], account_id))
            return jsonify(device_keys=result, failures={})
        return transaction(work)

    @app.post('/v1/chat/claim')
    def chat_claim():
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body(('one_time_keys',))
        wanted = data['one_time_keys'] if data else None
        if not isinstance(wanted, dict) or users(wanted, 5) is None or not all(isinstance(v, dict) and len(v) <= MAX_DEVICES for v in wanted.values()):
            return fail('Invalid users.')
        # Limited per pair, so nobody can use up another account's keys.
        for user in wanted:
            if not take('chat-claim:%s:%s' % (me['account_id'], account_of(user)), 60, 3600):
                return fail('Try again later.', 429)
        result = {}

        def work(db):
            if not still_there(db, me):
                return fail(*signed_out)
            for user, devices in wanted.items():
                for device in devices:
                    row = db.execute('''SELECT k.digest,k.key_id,k.value,k.fallback FROM chat_keys k JOIN chat_devices d ON d.digest=k.digest
                        WHERE d.account_id=? AND d.device=? ORDER BY k.fallback,k.rowid LIMIT 1''', (account_of(user), str(device))).fetchone()
                    if not row:
                        continue
                    if row['fallback']:
                        db.execute('UPDATE chat_keys SET used=1 WHERE digest=? AND key_id=?', (row['digest'], row['key_id']))
                    else:
                        db.execute('DELETE FROM chat_keys WHERE digest=? AND key_id=?', (row['digest'], row['key_id']))
                    result.setdefault(user, {})[device] = {row['key_id']: json.loads(row['value'])}
            return jsonify(one_time_keys=result, failures={})
        return transaction(work)

    # --- People.

    @app.post('/v1/chat/find')
    def chat_find():
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body((), ('username', 'user'))
        if data is None or len(data) != 1:
            return fail('Type a username.')
        if not take('chat-find:' + me['account_id'], 60, 300):
            return fail('Try again later.', 429)
        if 'username' in data:
            found = conn().execute('SELECT * FROM accounts WHERE username=?', (data['username'],)).fetchone() if isinstance(data['username'], str) else None
        else:
            found = conn().execute('SELECT * FROM accounts WHERE id=?', (account_of(data['user']) or '',)).fetchone()
        # An account that doesn't use chat looks the same as one that doesn't exist.
        if not found or not conn().execute('SELECT 1 FROM chat_devices WHERE account_id=? AND keys IS NOT NULL', (found['id'],)).fetchone():
            return fail('Nobody with that username uses DroidCore chat.', 404)
        return jsonify(user=user_name(found['id']), username=found['username'], display_name=found['display_name'])

    @app.post('/v1/chat/block')
    def chat_block():
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body(('user', 'blocked'))
        peer = account_of(data['user']) if data else None
        if not peer or peer == me['account_id'] or not isinstance(data['blocked'], bool):
            return fail('Invalid user.')

        def work(db):
            if not still_there(db, me):
                return fail(*signed_out)
            if not data['blocked']:
                db.execute('DELETE FROM chat_blocks WHERE account_id=? AND peer=?', (me['account_id'], peer))
            elif db.execute('SELECT 1 FROM accounts WHERE id=?', (peer,)).fetchone():
                db.execute('INSERT OR IGNORE INTO chat_blocks VALUES (?,?)', (me['account_id'], peer))
                db.execute('DELETE FROM chat_events WHERE sender=? AND digest IN (SELECT digest FROM chat_devices WHERE account_id=?)', (peer, me['account_id']))
            return jsonify(ok=True)
        return transaction(work)

    # --- Events.

    @app.post('/v1/chat/send')
    def chat_send():
        """Queue one event type. `to` lists users with devices, or "*" for all of a user's other phones."""
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body(('id', 'type', 'messages'), ('ttl',))
        if data is None or not isinstance(data['id'], str) or not TXN.fullmatch(data['id']) or not isinstance(data['type'], str) or not TYPE.fullmatch(data['type']) or data['type'].startswith('dc.'):
            return fail('Invalid message.')
        ttl = data.get('ttl', KEEP)
        messages = data['messages']
        if type(ttl) is not int or not 5 <= ttl <= KEEP or users(messages, 5) is None:
            return fail('Invalid message.')
        for devices in messages.values():
            if not isinstance(devices, dict) or not 1 <= len(devices) <= MAX_DEVICES:
                return fail('Invalid message.')
            if any((d != '*' and not DEVICE.fullmatch(d)) or not isinstance(c, dict) or len(compact(c)) > MAX_CONTENT for d, c in devices.items()):
                return fail('Invalid message.')
        if not take('chat-send:' + me['account_id'], 600, 300):
            return fail('Try again later.', 429)
        now = int(time.time())

        def work(db):
            if not still_there(db, me):
                return fail(*signed_out)
            # A repeated send after a lost reply must not arrive twice.
            if not db.execute('INSERT OR IGNORE INTO chat_sent VALUES (?,?,?)', (me['digest'], data['id'], now)).rowcount:
                return jsonify(ok=True, full=[])
            full = set()
            for user, devices in messages.items():
                peer = account_of(user)
                # The sender isn't told about a block.
                if db.execute('SELECT 1 FROM chat_blocks WHERE account_id=? AND peer=?', (peer, me['account_id'])).fetchone():
                    continue
                for device, content in devices.items():
                    targets = db.execute('SELECT digest FROM chat_devices WHERE account_id=? AND digest<>? AND (?=\'*\' OR device=?)', (peer, me['digest'], device, device)).fetchall()
                    for target in targets:
                        total, mine = db.execute('SELECT COUNT(*),COALESCE(SUM(sender=?),0) FROM chat_events WHERE digest=?', (me['account_id'], target['digest'])).fetchone()
                        if total >= MAX_PENDING or mine >= MAX_PENDING_FROM_ONE:
                            full.add(user)
                            continue
                        db.execute('INSERT INTO chat_events(digest,sender,sender_device,type,content,created,expires) VALUES (?,?,?,?,?,?,?)',
                                   (target['digest'], me['account_id'], me['device'], data['type'], compact(content), now, now + ttl))
            return jsonify(ok=True, full=sorted(full))
        return transaction(work)

    @app.post('/v1/chat/sync')
    def chat_sync():
        """Confirm everything up to `ack` and return what is waiting after it."""
        me = phone()
        if not me:
            return fail(*signed_out)
        data = body(('ack',))
        if data is None or type(data['ack']) is not int or not 0 <= data['ack'] < 2 ** 62:
            return fail('Invalid position.')
        clean()
        now = int(time.time())
        db = conn()
        if data['ack'] and db.execute('SELECT 1 FROM chat_events WHERE digest=? AND id<=? LIMIT 1', (me['digest'], data['ack'])).fetchone():
            with db:
                db.execute('DELETE FROM chat_events WHERE digest=? AND id<=?', (me['digest'], data['ack']))
        if me['last_seen'] < now - 600:
            with db:
                db.execute('UPDATE chat_devices SET last_seen=? WHERE digest=?', (now, me['digest']))
        events, size, more = [], 0, False
        for r in db.execute('SELECT * FROM chat_events WHERE digest=? AND id>? AND expires>=? ORDER BY id LIMIT 101', (me['digest'], data['ack'], now)):
            size += len(r['content'].encode()) + 250
            if events and (size > REPLY_BYTES or len(events) == 100):
                more = True
                break
            events.append({'id': r['id'], 'sender': user_name(r['sender']), 'device': r['sender_device'], 'type': r['type'],
                           'time': r['created'], 'content': json.loads(r['content'])})
        return jsonify(events=events, more=more, now=now, **counts(db, me['digest']))

    # --- Relay for video calls that can't connect directly.

    @app.post('/v1/chat/relay')
    def chat_relay():
        """A TURN sign-in for one hour. The relay only sees encrypted media."""
        me = phone()
        if not me:
            return fail(*signed_out)
        if body(()) is None:
            return fail('Invalid request.')
        url, secret = os.environ.get('DROIDCORE_TURN_URL', ''), os.environ.get('DROIDCORE_TURN_SECRET', '')
        if not url or len(secret) < 32:
            return fail('There is no relay.', 404)
        if not take('chat-relay:' + me['account_id'], 60, 3600):
            return fail('Try again later.', 429)
        # A random name, so the relay's own logs don't say who is calling.
        name = '%d:%s' % (time.time() + 3600, secrets.token_hex(8))
        password = base64.b64encode(hmac.new(secret.encode(), name.encode(), hashlib.sha1).digest()).decode()
        return jsonify(urls=url.split(','), username=name, credential=password)

    # --- Encrypted photos. The key travels inside the encrypted message.

    @app.post('/v1/chat/files')
    def chat_upload():
        me = phone()
        if not me:
            return fail(*signed_out)
        request.max_content_length = MAX_FILE
        if request.mimetype != 'application/octet-stream' or not request.content_length:
            return fail('Send the encrypted file.', 415)
        if request.content_length > MAX_FILE:
            return fail('The file is too large.', 413)
        if not take('chat-file:' + me['account_id'], 60, 300):
            return fail('Try again later.', 429)
        clean()
        used = conn().execute('SELECT COALESCE(SUM(size),0) FROM chat_files WHERE account_id=?', (me['account_id'],)).fetchone()[0]
        if used + request.content_length > MAX_FILES_PER_ACCOUNT:
            return fail('Your photo space is full. Photos are removed after 30 days.', 409)
        files.mkdir(mode=0o700, exist_ok=True)
        name = uuid.uuid4().hex
        path = files / name
        try:
            size = 0
            with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), 'wb') as out:
                while chunk := request.stream.read(65536):
                    size += len(chunk)
                    out.write(chunk)
            if size != request.content_length:
                raise ValueError('Incomplete upload')
            with conn() as db:
                db.execute('INSERT INTO chat_files VALUES (?,?,?,?)', (name, me['account_id'], size, int(time.time())))
        except ValueError:
            path.unlink(missing_ok=True)
            return fail('The upload was interrupted.')
        except BaseException:
            path.unlink(missing_ok=True)
            raise
        return jsonify(file=name)

    @app.get(FILE_PREFIX + '<name>')
    def chat_download(name):
        if not phone():
            return fail(*signed_out)
        if not FILE.fullmatch(name) or not conn().execute('SELECT 1 FROM chat_files WHERE id=? AND created>=?', (name, int(time.time()) - KEEP)).fetchone() or not (files / name).is_file():
            return fail('This photo is no longer available.', 404)
        return send_file(files / name, mimetype='application/octet-stream', max_age=0)

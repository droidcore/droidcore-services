"""Encrypted chat mailbox: access, delivery, blocking, limits, photos, deletion and the proxy."""
import json, os, sqlite3, tempfile, threading, time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from werkzeug.serving import make_server, WSGIRequestHandler
from werkzeug.test import Client
from werkzeug.wrappers import Response

import chat
from app import create_app
from origin_proxy import DroidCoreOriginProxy

PASSWORD = 'long test password'
checks = 0


def check(claim, label):
    global checks
    assert claim, label
    checks += 1


def bearer(token):
    return {'Authorization': 'Bearer ' + token}


class Quiet(WSGIRequestHandler):
    def log(self, *args, **kwargs):
        pass


class Phone:
    def __init__(self, client, name, device, session=None):
        self.c = client
        self.session = session or client.post('/v1/register', json={'username': name, 'password': PASSWORD}).json['token']
        r = client.post('/v1/chat/enroll', headers=bearer(self.session), json={'device': device, 'label': 'Pixel'})
        assert r.status_code == 200, r.json
        self.token, self.user, self.device, self.ack = r.json['token'], r.json['user'], device, 0

    def post(self, path, data):
        return self.c.post('/v1/chat/' + path, headers=bearer(self.token), json=data)

    def publish(self, count=2, first=0):
        return self.post('keys', {
            'device_keys': {'user_id': self.user, 'device_id': self.device, 'keys': {'ed25519:' + self.device: 'pub' + self.device}},
            'one_time_keys': {'signed_curve25519:K%d' % i: {'key': 'k%d' % i} for i in range(first, first + count)},
            'fallback_keys': {'signed_curve25519:F': {'key': 'f', 'fallback': True}}})

    def send(self, to, text, device='*', **extra):
        self.n = getattr(self, 'n', 0) + 1
        return self.post('send', {'id': extra.pop('id', 'message-%d' % self.n), 'type': 'm.room.encrypted', 'messages': {to.user: {device: {'body': text}}}, **extra})

    def sync(self, keep=False):
        r = self.post('sync', {'ack': self.ack})
        assert r.status_code == 200, r.json
        if r.json['events'] and not keep:
            self.ack = r.json['events'][-1]['id']
        return r.json

    def texts(self):
        return [e['content']['body'] for e in self.sync()['events'] if e['type'] == 'm.room.encrypted']


with tempfile.TemporaryDirectory() as td:
    path = Path(td) / 'accounts.sqlite3'
    app = create_app(path)
    c = app.test_client()
    alice, bob, eve = Phone(c, 'alice', 'ALICEPHONE'), Phone(c, 'bob', 'BOBPHONE01'), Phone(c, 'eve', 'EVEPHONE01')

    # --- Signing in to chat.
    check(c.post('/v1/chat/enroll', json={'device': 'NOSESSION1', 'label': ''}).status_code == 401, 'enrolling needs a session')
    check(c.post('/v1/chat/enroll', headers=bearer(alice.session), json={'device': 'ALICEPHONE', 'label': ''}).status_code == 409, 'a phone cannot be replaced')
    # The relay sign-in: none until configured, then short-lived and without a name in it.
    check(alice.post('relay', {}).status_code == 404, 'no relay configured')
    os.environ.update(DROIDCORE_TURN_URL='turn:relay.test:3478', DROIDCORE_TURN_SECRET='s' * 40)
    try:
        relay = alice.post('relay', {})
        check(relay.status_code == 200 and relay.json['urls'] == ['turn:relay.test:3478'], 'relay address')
        expiry, name = relay.json['username'].split(':')
        check(0 < int(expiry) - time.time() <= 3600 and len(name) == 16 and alice.user not in relay.get_data(as_text=True) and 'ssss' not in relay.get_data(as_text=True), 'one hour, no account and no secret')
        check(c.post('/v1/chat/relay', headers=bearer(alice.session), json={}).status_code == 401, 'relay needs a chat phone')
        check(alice.post('relay', {'x': 1}).status_code == 400, 'relay takes no fields')
    finally:
        del os.environ['DROIDCORE_TURN_URL'], os.environ['DROIDCORE_TURN_SECRET']
    check(c.post('/v1/chat/sync', headers=bearer(alice.session), json={'ack': 0}).status_code == 401, 'an account session is not a chat phone')
    check(c.get('/v1/me', headers=bearer(alice.token)).status_code == 401, 'a chat phone cannot open the account')
    check(c.post('/v1/chat/sync', headers={**bearer(alice.token), 'X-DroidCore-Browser': '1'}, json={'ack': 0}).status_code in (401, 403), 'not for the website')
    with sqlite3.connect(path) as db:
        check(alice.token not in json.dumps(db.execute('SELECT * FROM chat_devices').fetchall()), 'token stored only as a digest')

    # --- Finding people and keys.
    check(alice.post('find', {'username': 'bob'}).status_code == 404, 'people without chat keys are not listed')
    for p in (alice, bob, eve):
        check(p.publish().json == {'one_time_keys': 2, 'unused_fallback': True}, 'keys published')
    check(alice.post('find', {'username': 'BOB'}).json['user'] == bob.user, 'found by username')
    a, b = alice.post('find', {'username': 'nobody'}), alice.post('find', {'username': ['x']})
    check(a.status_code == b.status_code == 404, 'unknown people')
    check(alice.post('keys', {'device_keys': {'user_id': bob.user, 'device_id': 'BOBPHONE01', 'keys': {}}}).status_code == 400, 'cannot publish for another account')
    check(alice.post('keys', {'device_keys': {'user_id': alice.user, 'device_id': 'ALICEPHONE', 'keys': {'ed25519:ALICEPHONE': 'other'}}}).status_code == 409, 'a phone keeps its identity')
    check(list(alice.post('query', {'users': [bob.user]}).json['device_keys'][bob.user]) == ['BOBPHONE01'], 'device keys listed')
    claim = {'one_time_keys': {bob.user: {'BOBPHONE01': 'signed_curve25519'}}}
    got = [next(iter(alice.post('claim', claim).json['one_time_keys'][bob.user]['BOBPHONE01'])) for _ in range(4)]
    check(got == ['signed_curve25519:K0', 'signed_curve25519:K1', 'signed_curve25519:F', 'signed_curve25519:F'], 'each key once, then the fallback')
    s = bob.sync()
    check(s['one_time_keys'] == 0 and s['unused_fallback'] is False, 'the phone learns that it needs new keys')
    check(alice.post('keys', {'one_time_keys': {'signed_curve25519:N%d' % i: {'key': 'x'} for i in range(99)}}).status_code == 409, 'key storage is limited')
    check(alice.sync()['one_time_keys'] == 2, 'a refused upload changes nothing')
    for _ in range(61):
        r = eve.post('claim', claim)
    check(r.status_code == 429, 'nobody can drain keys')

    # --- Delivery.
    alice.sync(); bob.sync(); eve.sync()
    check(alice.send(bob, 'one').json == {'ok': True, 'full': []}, 'sent')
    check(bob.sync(keep=True)['events'][0]['sender'] == alice.user, 'the server names the sender')
    check(bob.texts() == ['one'], 'kept until confirmed')
    check(bob.texts() == [], 'confirmed events are gone')
    with sqlite3.connect(path) as db:
        check(db.execute("SELECT COUNT(*) FROM chat_events WHERE type='m.room.encrypted'").fetchone()[0] == 0, 'and deleted from the server')
    alice.send(bob, 'twice', id='same-message'); alice.send(bob, 'twice', id='same-message')
    check(bob.texts() == ['twice'], 'a repeated send arrives once')
    check(eve.texts() == [], 'others receive nothing')
    check(eve.post('sync', {'ack': 10 ** 9}).status_code == 200, 'confirming far ahead')
    alice.send(bob, 'still here')
    eve.post('sync', {'ack': 10 ** 9})
    check(bob.texts() == ['still here'], 'cannot confirm for another phone')
    alice.send(bob, 'typing', ttl=5)
    with sqlite3.connect(path) as db:
        db.execute('UPDATE chat_events SET expires=1')
    check(bob.texts() == [], 'expired events are not delivered')
    for i in range(12):
        alice.send(bob, str(i) + 'x' * 9000)
    first = bob.sync()
    check(first['more'] and len(json.dumps(first)) < 65536, 'large backlogs arrive in parts')
    seen = [e['content']['body'].rstrip('x') for e in first['events']]
    while first['more']:
        first = bob.sync()
        seen += [e['content']['body'].rstrip('x') for e in first['events']]
    check(seen == [str(i) for i in range(12)], 'in order and complete')
    for bad in ({}, {'id': 'x', 'type': 'm.a', 'messages': {}}, {'id': 'message-aa', 'type': 'dc.devices', 'messages': {bob.user: {'*': {}}}},
                {'id': 'message-aa', 'type': 'm.room.encrypted', 'messages': {bob.user: {'*': {'x': 'y' * 13000}}}},
                {'id': 'message-aa', 'type': 'm.room.encrypted', 'messages': {'bob': {'*': {}}}},
                {'id': 'message-aa', 'type': 'm.room.encrypted', 'messages': {bob.user: {'*': {}}}, 'ttl': True}):
        check(alice.post('send', bad).status_code == 400, 'invalid messages are refused')

    # --- A second phone of the same person.
    alice.post('query', {'users': [bob.user]}); bob.sync(); alice.sync(); eve.sync()
    bob2 = Phone(c, 'bob', 'BOBPHONE02', bob.session); bob2.publish()
    check([e['type'] for e in alice.sync()['events']] == ['dc.devices'], 'contacts learn about a new phone')
    check([e['type'] for e in bob.sync()['events']] == ['dc.devices'], 'so do the own phones')
    check(eve.sync()['events'] == [], 'strangers do not')
    bob2.sync(); alice.send(bob, 'both')
    check(bob.texts() == bob2.texts() == ['both'], 'every phone receives it')
    bob.send(bob, 'copy')
    check(bob2.texts() == ['copy'] and bob.texts() == [], 'own copies skip the sending phone')
    check(eve.post('remove', {'device': 'BOBPHONE02'}).status_code == 404, 'cannot remove another account\'s phone')
    check({d['device']: d['current'] for d in c.get('/v1/chat/devices', headers=bearer(bob.token)).json['devices']} == {'BOBPHONE01': True, 'BOBPHONE02': False}, 'phones listed')
    check(c.post('/v1/chat/remove', headers=bearer(bob.session), json={'device': 'BOBPHONE02'}).status_code == 200, 'removed from the account')
    check(bob2.post('sync', {'ack': 0}).status_code == 401, 'a removed phone is signed out')
    for i in range(4):
        Phone(c, 'bob', 'EXTRA0000%d' % i, bob.session)
    check(c.post('/v1/chat/enroll', headers=bearer(bob.session), json={'device': 'EXTRA00009', 'label': ''}).status_code == 409, 'five phones at most')
    for i in range(4):
        bob.post('remove', {'device': 'EXTRA0000%d' % i})

    # --- Blocking.
    bob.sync(); eve.send(bob, 'spam')
    check(bob.post('block', {'user': eve.user, 'blocked': True}).status_code == 200, 'blocked')
    check(bob.texts() == [], 'waiting messages disappear')
    check(eve.send(bob, 'again').json == {'ok': True, 'full': []}, 'the sender is not told')
    check(bob.texts() == [], 'nothing arrives')
    alice.send(bob, 'hello')
    check(bob.texts() == ['hello'], 'others still can')
    bob.post('block', {'user': eve.user, 'blocked': False}); eve.send(bob, 'sorry')
    check(bob.texts() == ['sorry'], 'unblocked')
    bob.sync(); chat.MAX_PENDING_FROM_ONE = 3
    for i in range(5):
        r = eve.send(bob, str(i))
    check(r.json['full'] == [bob.user] and alice.send(bob, 'fits').json['full'] == [], 'one sender cannot fill the mailbox')
    check(bob.texts() == ['0', '1', '2', 'fits'], 'the rest is kept')

    # --- Two workers handing out the last key.
    alice.publish(1, 50); bob.sync()
    with sqlite3.connect(path) as db:
        db.execute("DELETE FROM chat_keys WHERE fallback=0"); db.execute('DELETE FROM chat_keys WHERE fallback=1'); db.execute('DELETE FROM throttle')
    bob.post('keys', {'one_time_keys': {'signed_curve25519:R%d' % i: {'key': 'r'} for i in range(8)}})
    with ThreadPoolExecutor(8) as pool:
        replies = list(pool.map(lambda _: app.test_client().post('/v1/chat/claim', headers=bearer(alice.token), json=claim).json['one_time_keys'], range(12)))
    keys = [k for r in replies if r for k in r[bob.user]['BOBPHONE01']]
    check(len(keys) == len(set(keys)) == 8, 'no key is given out twice')

    # --- Photos, through the real proxy.
    server = make_server('127.0.0.1', 0, app, threaded=True, request_handler=Quiet)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        proxy = Client(DroidCoreOriginProxy(lambda e, s: Response('original')(e, s), server.server_port), Response)
        base, prefix = 'https://bindb.online', '/droidcore-account/v1/chat/'
        blob = os.urandom(3_000_000)
        kind = {'content_type': 'application/octet-stream'}
        up = proxy.post(prefix + 'files', base_url=base, headers=bearer(alice.token), data=blob, **kind)
        check(up.status_code == 200, 'a full-size photo passes the proxy')
        name = up.json['file']
        down = proxy.get(prefix + 'files/' + name, base_url=base, headers=bearer(bob.token))
        check(down.status_code == 200 and down.data == blob and down.headers['Cache-Control'] == 'no-store', 'and arrives unchanged')
        check(proxy.get(prefix + 'files/' + name, base_url=base).status_code == 401, 'photos need a chat phone')
        check(proxy.get(prefix + 'files/' + 'a' * 32, base_url=base, headers=bearer(bob.token)).status_code == 404, 'unknown photo')
        check(proxy.get(prefix + 'files/../../accounts.sqlite3', base_url=base, headers=bearer(bob.token)).status_code == 404, 'no paths')
        check(proxy.post(prefix + 'files', base_url=base, headers=bearer(alice.token), json={}).status_code == 415, 'only encrypted files')
        check(proxy.post(prefix + 'files', base_url=base, headers=bearer(alice.token), data=b'x' * (12 * 1024 * 1024 + 1), **kind).status_code == 413, 'too large')
        check(proxy.post(prefix + 'sync', base_url=base, headers={**bearer(alice.token), 'X-DroidCore-Browser': '1', 'Origin': base}, json={'ack': 0}).status_code == 403, 'phones only')
        check(proxy.post(prefix + 'sync', base_url=base, headers=bearer(alice.token), json={'ack': 0}).status_code == 200, 'normal routes pass')
        check(proxy.post(prefix + 'send', base_url=base, headers=bearer(alice.token), json={'x': 'y' * 20000}).status_code == 413, 'other routes keep the small limit')
        check(proxy.post('/droidcore-account/v1/profile', base_url=base, headers=bearer(alice.session), data=blob, **kind).status_code == 413, 'also outside chat')
    finally:
        server.shutdown()
    folder = Path(td) / 'chat-files'
    check(oct(folder.stat().st_mode)[-3:] == '700' and oct((folder / name).stat().st_mode)[-3:] == '600', 'photos are private on the server')
    chat.MAX_FILES_PER_ACCOUNT = 3_000_100
    check(c.post('/v1/chat/files', headers=bearer(alice.token), data=b'x' * 200, content_type='application/octet-stream').status_code == 409, 'photo space is limited')

    # --- Export, password change and deletion.
    export = json.dumps(c.get('/v1/account/export', headers=bearer(alice.session)).json)
    check('ALICEPHONE' in export and alice.token not in export and 'dc_chat_' not in export, 'export lists phones without credentials')
    r = c.post('/v1/account/password', headers=bearer(alice.session), json={'current_password': PASSWORD, 'new_password': PASSWORD + '2'})
    check(r.status_code == 200 and alice.post('sync', {'ack': 0}).status_code == 401, 'a new password signs chat out')
    eve.sync()
    check(c.post('/v1/account/delete', headers=bearer(alice.session), json={'username': 'alice', 'password': PASSWORD + '2'}).status_code == 200, 'account deleted')
    with sqlite3.connect(path) as db:
        left = sum(db.execute('SELECT COUNT(*) FROM %s WHERE account_id NOT IN (SELECT id FROM accounts)' % t).fetchone()[0] for t in ('chat_devices', 'chat_watches', 'chat_blocks', 'chat_files'))
        check(left == 0 and db.execute('SELECT COUNT(*) FROM chat_files').fetchone()[0] == 0, 'nothing left in the database')
        db.execute("DELETE FROM throttle")
    os.utime(folder / name, (1, 1))
    bob.sync()
    check(not (folder / name).exists(), 'the photo is removed from disk')
    with sqlite3.connect(path) as db:
        check(db.execute('PRAGMA user_version').fetchone()[0] == 2 and not db.execute('PRAGMA foreign_key_check').fetchall(), 'schema is consistent')
print('Chat tests passed:', checks)

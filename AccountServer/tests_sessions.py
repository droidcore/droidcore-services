"""Sessions, activity, export, deletion, per-client rate limits and additive migration."""
import json, sqlite3, tempfile, threading
from pathlib import Path

from werkzeug.security import generate_password_hash

from app import create_app

PASSWORD = 'long test password'
BROWSER = {'X-DroidCore-Browser': '1'}
checks = 0


def check(claim, label):
    global checks
    assert claim, label
    checks += 1


def bearer(token):
    return {'Authorization': 'Bearer ' + token}


def via_proxy(address):
    return {'X-DroidCore-Client-IP': address}


def register(client, name, **extra):
    r = client.post('/v1/register', json={'username': name, 'password': PASSWORD, **extra})
    assert r.status_code == 200, r.json
    return r.json['token'], r.json['account']['id']


with tempfile.TemporaryDirectory() as td:
    root = Path(td)
    path = root / 'accounts.sqlite3'
    app = create_app(path)
    c = app.test_client()

    # --- Rate limits belong to one client, not to every visitor behind the proxy.
    register(c, 'victim')
    for _ in range(40):
        c.post('/v1/login', headers=via_proxy('203.0.113.9'), json={'username': 'victim', 'password': 'wrong password long'})
    blocked = c.post('/v1/login', headers=via_proxy('203.0.113.9'), json={'username': 'victim', 'password': PASSWORD})
    check(blocked.status_code == 429, 'abusive client is limited')
    owner = c.post('/v1/login', headers=via_proxy('198.51.100.7'), json={'username': 'victim', 'password': PASSWORD})
    check(owner.status_code == 200, 'other clients can still sign in to the attacked account')
    for i in range(8):
        c.post('/v1/register', headers=via_proxy('203.0.113.10'), json={'username': 'bulk%d' % i, 'password': PASSWORD})
    check(c.post('/v1/register', headers=via_proxy('203.0.113.10'), json={'username': 'bulk9', 'password': PASSWORD}).status_code == 429, 'bulk registration limited')
    check(c.post('/v1/register', headers=via_proxy('198.51.100.8'), json={'username': 'someone', 'password': PASSWORD}).status_code == 200, 'other registrations unaffected')
    for i in range(31):
        r = c.post('/v1/login', headers=via_proxy('2001:db8:1:2::%x' % (i + 1)), json={'username': 'nobody%d' % i, 'password': PASSWORD})
    check(r.status_code == 429, 'IPv6 clients are limited per /64')
    # A client reaching the service through Caddy cannot choose its own bucket.
    for i in range(31):
        r = c.post('/v1/login', headers={'X-Forwarded-For': '192.0.2.50', **via_proxy('198.18.0.%d' % i)}, json={'username': 'ghost%d' % i, 'password': PASSWORD})
    check(r.status_code == 429, 'spoofed client header ignored when Caddy supplied the address')

    # --- Sessions.
    a1, a_id = register(c, 'alice', device_label='Pixel 7')
    a2 = c.post('/v1/login', json={'username': 'alice', 'password': PASSWORD, 'device_label': 'Firefox on Linux'}).json['token']
    b1, b_id = register(c, 'bob')
    listing = c.get('/v1/sessions', headers=bearer(a1)).json['sessions']
    check(len(listing) == 2, 'both sessions listed')
    check(sum(s['current'] for s in listing) == 1, 'exactly one current session')
    check({s['label'] for s in listing} == {'Pixel 7', 'Firefox on Linux'}, 'labels kept')
    check(a1 not in json.dumps(listing) and a2 not in json.dumps(listing), 'no token in listing')
    with sqlite3.connect(path) as db:
        digests = [r[0] for r in db.execute('SELECT digest FROM sessions')]
    check(not any(d in json.dumps(listing) for d in digests), 'no stored digest in listing')
    other = next(s['id'] for s in listing if not s['current'])
    check(c.post('/v1/sessions/revoke', headers=bearer(b1), json={'id': other}).status_code == 404, 'cannot revoke across accounts')
    check(c.get('/v1/me', headers=bearer(a2)).status_code == 200, 'session survived cross-account attempt')
    check(c.post('/v1/sessions/revoke', headers=bearer(a1), json={'id': other}).json['revoked'] == 1, 'own session revoked')
    check(c.get('/v1/me', headers=bearer(a2)).status_code == 401, 'revoked session rejected')
    check(c.post('/v1/sessions/revoke', headers=bearer(a1), json={'id': other}).status_code == 404, 'repeat revocation is explicit')
    a3 = c.post('/v1/login', json={'username': 'alice', 'password': PASSWORD}).json['token']
    check(c.post('/v1/sessions/revoke', headers=bearer(a1), json={'others': True}).json['revoked'] == 1, 'other sessions revoked')
    check(c.get('/v1/me', headers=bearer(a1)).status_code == 200 and c.get('/v1/me', headers=bearer(a3)).status_code == 401, 'current session kept')
    for bad in ({}, {'id': 'x'}, {'others': False}, {'id': other, 'others': True}, []):
        check(c.post('/v1/sessions/revoke', headers=bearer(a1), json=bad).status_code == 400, 'invalid revoke rejected')
    check(c.get('/v1/sessions').status_code == 401, 'sessions need authentication')
    odd = c.post('/v1/login', json={'username': 'bob', 'password': PASSWORD, 'device_label': 'x\u202ey' * 50})
    check(odd.status_code == 200, 'unusable label never blocks sign-in')
    check(all('\u202e' not in s['label'] for s in c.get('/v1/sessions', headers=bearer(b1)).json['sessions']), 'control characters never stored')

    # --- Activity.
    kinds = [e['kind'] for e in c.get('/v1/account/activity', headers=bearer(a1)).json['events']]
    check('account_created' in kinds and 'signed_in' in kinds and 'session_revoked' in kinds, 'activity recorded')
    check(c.post('/v1/account/password', headers=bearer(a1), json={'current_password': PASSWORD, 'new_password': 'another long password'}).status_code == 200, 'password changed')
    events = c.get('/v1/account/activity', headers=bearer(a1)).json['events']
    check(events[0]['kind'] == 'password_changed', 'newest event first')
    check(PASSWORD not in json.dumps(events) and 'another long password' not in json.dumps(events), 'no secrets in activity')
    check('password_changed' not in json.dumps(c.get('/v1/account/activity', headers=bearer(b1)).json), 'activity isolated')

    # --- Export.
    export = c.get('/v1/account/export', headers=bearer(a1))
    body = export.get_data(as_text=True)
    check(export.json['account']['username'] == 'alice' and b_id not in body, 'export holds only own data')
    check('scrypt' not in body and a1 not in body and not any(d in body for d in digests), 'export holds no credentials')
    with sqlite3.connect(path) as db:
        db.executemany('INSERT INTO security_events(account_id,kind,detail,created) VALUES (?,?,?,?)', [(a_id, 'signed_in', 'x' * 64, 4000000000)] * 3000)
    check(len(c.get('/v1/account/export', headers=bearer(a1)).data) < 65536, 'export fits the origin proxy limit')

    # --- Password hashing upgrades without a reset.
    with sqlite3.connect(path) as db:
        db.execute('UPDATE accounts SET password_hash=? WHERE id=?', (generate_password_hash(PASSWORD, method='scrypt:32768:8:1'), b_id))
    check(c.post('/v1/login', json={'username': 'bob', 'password': PASSWORD}).status_code == 200, 'legacy hash accepted')
    with sqlite3.connect(path) as db:
        check(db.execute('SELECT password_hash FROM accounts WHERE id=?', (b_id,)).fetchone()[0].startswith('scrypt:32768:8:3$'), 'hash upgraded')
    check(c.post('/v1/login', json={'username': 'bob', 'password': PASSWORD}).status_code == 200, 'upgraded hash accepted')

    # --- Cross-site requests are refused even without the origin proxy in front.
    web = app.test_client()
    for hostile in ({'Origin': 'https://evil.example'}, {'Sec-Fetch-Site': 'cross-site'}, {'Origin': 'null'}):
        check(web.post('/v1/login', headers={**BROWSER, **hostile}, json={'username': 'bob', 'password': PASSWORD}).status_code == 403, 'cross-site refused')

    # --- Deletion.
    good = {'password': 'another long password', 'username': 'alice'}
    check(c.post('/v1/account/delete', headers=bearer(a1), json={**good, 'password': PASSWORD}).status_code == 403, 'wrong password refused')
    check(c.post('/v1/account/delete', headers=bearer(a1), json={**good, 'username': 'bob'}).status_code == 400, 'wrong username refused')
    check(c.post('/v1/account/delete', headers=bearer(a1), json={'password': good['password']}).status_code == 400, 'confirmation required')
    results = []

    def attempt():
        results.append(app.test_client().post('/v1/account/delete', headers=bearer(a1), json=good).status_code)

    threads = [threading.Thread(target=attempt) for _ in range(2)]
    [t.start() for t in threads]
    [t.join() for t in threads]
    check(sorted(results) == [200, 401], 'deletion happens once: %s' % results)
    check(c.get('/v1/me', headers=bearer(a1)).status_code == 401, 'deleted account signed out')
    with sqlite3.connect(path) as db:
        tables = [r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")]
        left = [t for t in tables if any(a_id in map(str, row) for row in db.execute('SELECT * FROM "%s"' % t))]
        check(left == [], 'no rows left behind: %s' % left)
    check(c.post('/v1/register', headers=via_proxy('198.51.100.20'), json={'username': 'ALICE', 'password': PASSWORD}).status_code == 409, 'deleted username cannot be impersonated')
    check(c.get('/v1/me', headers=bearer(b1)).status_code == 200, 'other account untouched')

    # --- Errors stay JSON.
    check(c.get('/v1/nope').is_json and c.get('/v1/login').is_json, 'JSON errors')

    # --- Migration from the deployed 0.1.x schema, and rollback to its SQL.
    old = root / 'old.sqlite3'
    with sqlite3.connect(old) as db:
        db.executescript('''
        CREATE TABLE accounts (id TEXT PRIMARY KEY, username TEXT NOT NULL COLLATE NOCASE UNIQUE, password_hash TEXT NOT NULL, display_name TEXT NOT NULL, created INTEGER NOT NULL);
        CREATE TABLE sessions (digest TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, expires INTEGER NOT NULL);
        ''')
        import hashlib, time
        token = 'A' * 43
        db.execute('INSERT INTO accounts VALUES (?,?,?,?,?)', ('id-1', 'legacy', generate_password_hash(PASSWORD, method='scrypt:32768:8:1'), 'Legacy', 1))
        db.execute('INSERT INTO sessions VALUES (?,?,?)', (hashlib.sha256(token.encode()).hexdigest(), 'id-1', int(time.time()) + 5000))
    for _ in range(2):
        upgraded = create_app(old).test_client()
    check(upgraded.get('/v1/me', headers=bearer(token)).status_code == 200, 'existing session survives migration')
    check(len(upgraded.get('/v1/sessions', headers=bearer(token)).json['sessions']) == 1, 'existing session is listed')
    with sqlite3.connect(old) as db:
        check(db.execute('PRAGMA user_version').fetchone()[0] >= 1, 'schema version recorded')
        db.execute('INSERT INTO sessions VALUES (?,?,?)', ('f' * 64, 'id-1', 1))
    check(True, 'previous release SQL still works after migration')

print(f'{checks} session, privacy, rate-limit and migration checks passed')

"""Signed-in sessions, security activity, data export and account deletion."""
import base64
import hashlib
import re
import secrets
import time
import unicodedata

from flask import jsonify, request
from werkzeug.security import check_password_hash

EVENT_DAYS = 90
EVENTS_SHOWN = 50
SEEN_INTERVAL = 600
SESSION_ID = re.compile(r'^[0-9a-f]{32}$')


def record(db, account_id, kind, detail=''):
    """Add one security event inside the caller's transaction. Never pass secrets."""
    now = int(time.time())
    db.execute('INSERT INTO security_events(account_id,kind,detail,created) VALUES (?,?,?,?)', (account_id, kind, detail[:80], now))
    db.execute('DELETE FROM security_events WHERE account_id=? AND created<?', (account_id, now - EVENT_DAYS * 86400))


def clean_label(value):
    """Client-supplied device names are display-only; unusable ones become empty."""
    if not isinstance(value, str):
        return ''
    value = unicodedata.normalize('NFC', value.strip())
    if len(value) > 64 or any(unicodedata.category(c) in ('Cc', 'Cf', 'Cs') for c in value):
        return ''
    return value


def add_session_details(db, digest, browser, label):
    now = int(time.time())
    db.execute('INSERT INTO session_details VALUES (?,?,?,?,?)', (digest, 'web' if browser else 'android', clean_label(label), now, now))


def touch_session(db, digest):
    """Keep 'last active' roughly current without a write per request."""
    now = int(time.time())
    if db.execute('SELECT 1 FROM session_details WHERE digest=? AND last_seen<?', (digest, now - SEEN_INTERVAL)).fetchone():
        with db:
            db.execute('UPDATE session_details SET last_seen=? WHERE digest=?', (now, digest))


def username_digest(username):
    return hashlib.sha256(('dc-retired:' + username.lower()).encode()).hexdigest()


def username_retired(db, username):
    return db.execute('SELECT 1 FROM retired_usernames WHERE digest=?', (username_digest(username),)).fetchone() is not None


def _public_id(digest):
    return hashlib.sha256(('dc-session-id:' + digest).encode()).hexdigest()[:32]


def init_privacy(app, conn, authenticate, take, public):
    def fail(message, status=400):
        return jsonify(error=message), status

    def body():
        return request.get_json(silent=True) if request.is_json else None

    def session_valid(db, row, digest):
        return db.execute('SELECT a.* FROM accounts a JOIN sessions s ON s.account_id=a.id WHERE a.id=? AND s.digest=? AND s.expires>?',
                          (row['id'], digest, int(time.time()))).fetchone()

    def sessions_of(account_id, current):
        rows = conn().execute('''SELECT s.digest,s.expires,d.client,d.label,d.created,d.last_seen
            FROM sessions s LEFT JOIN session_details d ON d.digest=s.digest
            WHERE s.account_id=? AND s.expires>? ORDER BY s.digest=? DESC, d.last_seen DESC LIMIT 50''',
                              (account_id, int(time.time()), current)).fetchall()
        return [{'id': _public_id(r['digest']), 'client': r['client'] or 'unknown', 'label': r['label'] or '',
                 'created': r['created'], 'last_seen': r['last_seen'], 'expires': r['expires'],
                 'current': r['digest'] == current} for r in rows]

    def events_of(account_id):
        rows = conn().execute('SELECT kind,detail,created FROM security_events WHERE account_id=? ORDER BY id DESC LIMIT ?',
                              (account_id, EVENTS_SHOWN)).fetchall()
        return [dict(r) for r in rows]

    @app.get('/v1/sessions')
    def sessions():
        row, digest = authenticate()
        if not row:
            return fail('Session expired or invalid.', 401)
        return jsonify(sessions=sessions_of(row['id'], digest))

    @app.post('/v1/sessions/revoke')
    def revoke_session():
        row, digest = authenticate()
        if not row:
            return fail('Session expired or invalid.', 401)
        data = body()
        others = isinstance(data, dict) and set(data) == {'others'} and data['others'] is True
        single = isinstance(data, dict) and set(data) == {'id'} and isinstance(data['id'], str) and SESSION_ID.fullmatch(data['id'])
        if not others and not single:
            return fail('Select a session or all other sessions.')
        db = conn()
        db.execute('BEGIN IMMEDIATE')
        try:
            if not session_valid(db, row, digest):
                db.rollback()
                return fail('Session expired or invalid.', 401)
            if others:
                count = db.execute('DELETE FROM sessions WHERE account_id=? AND digest<>?', (row['id'], digest)).rowcount
                if count:
                    record(db, row['id'], 'other_sessions_revoked', str(count))
            else:
                own = db.execute('SELECT digest FROM sessions WHERE account_id=?', (row['id'],)).fetchall()
                match = [r['digest'] for r in own if secrets.compare_digest(_public_id(r['digest']), data['id'])]
                if not match:
                    db.rollback()
                    return fail('Session not found.', 404)
                count = db.execute('DELETE FROM sessions WHERE digest=?', (match[0],)).rowcount
                record(db, row['id'], 'session_revoked')
            db.commit()
        except Exception:
            db.rollback()
            raise
        return jsonify(ok=True, revoked=count)

    @app.get('/v1/account/activity')
    def activity():
        row, _ = authenticate()
        if not row:
            return fail('Session expired or invalid.', 401)
        return jsonify(events=events_of(row['id']), kept_days=EVENT_DAYS)

    @app.get('/v1/account/export')
    def export():
        """Everything stored about the account except credentials and token digests."""
        row, digest = authenticate()
        if not row:
            return fail('Session expired or invalid.', 401)
        if not take('export:' + row['id'], 10, 300):
            return fail('Try again later.', 429)
        db = conn()
        uid = row['id']
        photo = db.execute('SELECT jpeg FROM profile_photos WHERE account_id=?', (uid,)).fetchone()

        def rows(sql):
            return [dict(r) for r in db.execute(sql, (uid,)).fetchall()]

        return jsonify(
            exported=int(time.time()),
            account={**public(row), 'created': row['created']},
            usernames=[r['username'] for r in rows('SELECT username FROM reserved_usernames WHERE account_id=?')],
            avatar_jpeg=base64.b64encode(photo[0]).decode('ascii') if photo else None,
            sessions=sessions_of(uid, digest),
            activity=events_of(uid),
            store_terms=rows('SELECT version,accepted FROM store_terms WHERE account_id=?'),
            store_tickets=rows('SELECT issued,expires,terms_version FROM store_keys WHERE account_id=? ORDER BY issued DESC LIMIT 20'),
            corefind_devices=rows('SELECT id,model,product_name,product_id,manufacturer,sdk,admin,created,last_seen FROM corefind_devices WHERE account_id=?'),
            chat_phones=rows('SELECT device,label,created,last_seen FROM chat_devices WHERE account_id=?'),
            chat_blocked=rows('SELECT peer FROM chat_blocks WHERE account_id=?'),
            chat_files=rows('SELECT size,created FROM chat_files WHERE account_id=?'),
            corefind_commands=rows('''SELECT c.device_id,c.action,c.state,c.created FROM corefind_commands c
                JOIN corefind_devices d ON d.id=c.device_id WHERE d.account_id=? ORDER BY c.created DESC LIMIT 50'''))

    @app.post('/v1/account/delete')
    def delete_account():
        row, digest = authenticate()
        if not row:
            return fail('Session expired or invalid.', 401)
        data = body()
        if not isinstance(data, dict) or set(data) != {'username', 'password'} or not all(isinstance(v, str) for v in data.values()):
            return fail('Username and current password required.')
        if data['username'].lower() != row['username'].lower():
            return fail('Type your username to confirm.')
        if not take('delete:' + row['id'], 5, 300):
            return fail('Try again later.', 429)
        if len(data['password']) > 128 or not check_password_hash(row['password_hash'], data['password']):
            return fail('Current password is incorrect.', 403)
        db = conn()
        db.execute('BEGIN IMMEDIATE')
        try:
            latest = session_valid(db, row, digest)
            if not latest:
                db.rollback()
                return fail('Session expired or invalid.', 401)
            if latest['password_hash'] != row['password_hash']:
                db.rollback()
                return fail('Please authenticate again.', 403)
            names = db.execute('SELECT username FROM reserved_usernames WHERE account_id=?', (row['id'],)).fetchall()
            db.executemany('INSERT OR IGNORE INTO retired_usernames VALUES (?)', [(username_digest(n['username']),) for n in names])
            # Foreign keys remove sessions, tickets, devices, photo and activity.
            db.execute('DELETE FROM accounts WHERE id=?', (row['id'],))
            db.execute("DELETE FROM throttle WHERE instr(scope,?)>0", (row['id'],))
            db.commit()
        except Exception:
            db.rollback()
            raise
        return jsonify(ok=True)

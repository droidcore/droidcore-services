"""Versioned, additive schema changes.

Each step only adds tables. The previous release keeps working against a
migrated database, so a code rollback never needs a database restore.
"""
import sqlite3

from chat import SCHEMA as CHAT

STEPS = (
    # 1: session details, security activity and retired usernames.
    '''
    CREATE TABLE IF NOT EXISTS session_details (
        digest TEXT PRIMARY KEY REFERENCES sessions(digest) ON DELETE CASCADE,
        client TEXT NOT NULL CHECK(client IN ('web','android')),
        label TEXT NOT NULL,
        created INTEGER NOT NULL,
        last_seen INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS security_events (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
        kind TEXT NOT NULL,
        detail TEXT NOT NULL,
        created INTEGER NOT NULL);
    CREATE INDEX IF NOT EXISTS security_events_account ON security_events(account_id, id);
    CREATE TABLE IF NOT EXISTS retired_usernames (digest TEXT PRIMARY KEY);
    ''',
    # 2: encrypted chat.
    CHAT,
)


def migrate(db_file):
    """Apply missing steps once, even when several workers start together."""
    db = sqlite3.connect(db_file, timeout=30, isolation_level=None)
    try:
        db.execute('BEGIN IMMEDIATE')
        version = db.execute('PRAGMA user_version').fetchone()[0]
        for number, step in enumerate(STEPS[version:], version + 1):
            for statement in step.split(';'):
                if statement.strip():
                    db.execute(statement)
            db.execute('PRAGMA user_version=%d' % number)
        db.execute('COMMIT')
    except BaseException:
        if db.in_transaction:
            db.execute('ROLLBACK')
        raise
    finally:
        db.close()

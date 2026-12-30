"""Account-scoped F-Droid access. The live repository is disabled until configured."""
import base64, hashlib, json, os, re, secrets, time
from pathlib import Path
from flask import request, jsonify, send_from_directory
from privacy import record

VIEW_RE=re.compile(r'^[a-z0-9][a-z0-9_-]{0,47}$')
KEY_RE=re.compile(r'^dc_repo_[A-Za-z0-9_-]{43}$')
PART_RE=re.compile(r'^[A-Za-z0-9_][A-Za-z0-9_.+-]{0,180}$')
TERMS_VERSION='preview-1'
TERMS_TEXT=('Private DroidCore Store preview. Your Store ticket is personal and read-only; do not share it. '
            'Access is limited to the catalog assigned to your account and may expire or be revoked. '
            'Installed or locally cached copies are not removed when access ends. '
            'This preview has no purchase or subscription. Your account session and terms acceptance are recorded to provide access.')

# The base repository offers DroidCore Services only. The developer one adds previews of DroidCore's own apps.
PUBLIC_APKS={'_public_base':re.compile(r'online\.bindb\.droidcore\.dcs_[0-9]+\.apk'),'_public_dev':re.compile(r'(?:online\.bindb\.droidcore\.(?:dcs|quikmenu)|com\.droidcore\.(?:messagecore|corevid))_[0-9]+\.apk')}

def valid_path(value):
    return isinstance(value,str) and len(value)<=512 and all(PART_RE.fullmatch(p) and p not in ('.','..') for p in value.split('/'))

def init_store(app, db_file, conn, authenticate):
    import sqlite3
    app.config.setdefault('STORE_REPO_ROOT',os.environ.get('DCS_STORE_REPO_ROOT',''))
    app.config.setdefault('STORE_DEFAULT_VIEW',os.environ.get('DCS_STORE_DEFAULT_VIEW',''))
    app.config.setdefault('STORE_REPO_URL',os.environ.get('DCS_STORE_REPO_URL','https://bindb.online/droidcore-account/repo'))
    app.config.setdefault('STORE_TERMS_VERSION',os.environ.get('DCS_STORE_TERMS_VERSION',TERMS_VERSION))
    app.config.setdefault('STORE_TERMS_TEXT',os.environ.get('DCS_STORE_TERMS_TEXT',TERMS_TEXT))
    with sqlite3.connect(db_file) as db:
        db.execute('PRAGMA foreign_keys=ON')
        db.executescript('''
        CREATE TABLE IF NOT EXISTS store_grants(account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE, view_name TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS store_keys(digest TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, session_digest TEXT NOT NULL REFERENCES sessions(digest) ON DELETE CASCADE UNIQUE, terms_version TEXT NOT NULL, issued INTEGER NOT NULL, expires INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS store_terms(account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, version TEXT NOT NULL, accepted INTEGER NOT NULL, PRIMARY KEY(account_id,version));
        ''')
    def fail(message,status):return jsonify(error=message),status
    def get_view(account_id):
        grant=conn().execute('SELECT view_name FROM store_grants WHERE account_id=?',(account_id,)).fetchone()
        view=grant['view_name'] if grant else app.config['STORE_DEFAULT_VIEW']
        if not isinstance(view,str) or not VIEW_RE.fullmatch(view):return None,None
        base=app.config['STORE_REPO_ROOT']
        if not base:return None,None
        root=Path(base).resolve(); branch=root/view; directory=branch/'repo'; manifest=branch/'public-files.json'
        if branch.is_symlink() or directory.is_symlink() or manifest.is_symlink() or not directory.is_dir() or not manifest.is_file():return None,None
        try:
            if manifest.stat().st_size>4*1024*1024:return None,None
            files=json.loads(manifest.read_text())
            if not isinstance(files,list) or len(files)>50000 or any(not valid_path(f) for f in files):return None,None
            if 'entry.jar' not in files:return None,None
            return directory,frozenset(files)
        except (OSError,ValueError,TypeError):return None,None
    def repo_401():
        resp=jsonify(error='DroidCore Store authentication required or ticket expired.');resp.status_code=401;resp.headers['WWW-Authenticate']='Basic realm="DroidCore Store"';return resp
    @app.get('/v1/store/terms')
    def store_terms():
        row,_=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        return jsonify(version=app.config['STORE_TERMS_VERSION'],text=app.config['STORE_TERMS_TEXT'])
    # All account clients use the same live ticket state. Legacy tickets may coexist
    # until their owner revokes/expires them; never invalidate an existing ticket silently.
    def key_id(digest):return hashlib.sha256(('dc-key-id:'+digest).encode()).hexdigest()[:32]
    def active_tickets(account_id,now):
        return conn().execute('SELECT k.digest,k.session_digest,k.issued,MIN(k.expires,s.expires) AS expires FROM store_keys k JOIN sessions s ON s.digest=k.session_digest AND s.account_id=k.account_id WHERE k.account_id=? AND k.expires>? AND s.expires>? AND k.terms_version=? ORDER BY k.issued DESC LIMIT 100',(account_id,now,now,app.config['STORE_TERMS_VERSION'])).fetchall()
    def ticket_info(rows,session):
        return [{'id':key_id(k['digest']),'issued':k['issued'],'expires':k['expires'],'current_session':k['session_digest']==session} for k in rows]
    @app.get('/v1/store/status')
    def store_status():
        row,session=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        directory,_=get_view(row['id'])
        tickets=ticket_info(active_tickets(row['id'],int(time.time())),session)
        return jsonify(available=directory is not None,active=bool(tickets and directory),active_current_session=bool(directory and any(t['current_session'] for t in tickets)),ticket_count=len(tickets),tickets=tickets,terms_version=app.config['STORE_TERMS_VERSION'],expires_at=max((t['expires'] for t in tickets),default=None) if directory else None,repo_url=app.config['STORE_REPO_URL'],repo_username='droidcore')
    @app.post('/v1/store/activate')
    def store_activate():
        row,session=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        payload=request.get_json(silent=True) if request.is_json else None
        if not isinstance(payload,dict) or payload.get('accepted') is not True or payload.get('terms_version')!=app.config['STORE_TERMS_VERSION']:
            return fail('Accept the current Store terms first.',400)
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            now=int(time.time())
            session_row=db.execute('SELECT expires FROM sessions WHERE digest=? AND account_id=? AND expires>?',(session,row['id'],now)).fetchone()
            if not session_row:db.rollback();return fail('Session expired or invalid.',401)
            directory,_=get_view(row['id'])
            if directory is None:db.rollback();return fail('No DroidCore catalog is assigned to this account yet.',403)
            if active_tickets(row['id'],now):db.rollback();return fail('A Store ticket is already active. Revoke it before issuing a new one.',409)
            key='dc_repo_'+secrets.token_urlsafe(32);digest=hashlib.sha256(key.encode()).hexdigest();expires=session_row['expires']
            # A stale/expired ticket for this exact session may be removed; active
            # tickets of any other session are never replaced during activation.
            db.execute('DELETE FROM store_keys WHERE session_digest=?',(session,))
            db.execute('INSERT OR REPLACE INTO store_terms VALUES (?,?,?)',(row['id'],app.config['STORE_TERMS_VERSION'],now))
            db.execute('INSERT INTO store_keys VALUES (?,?,?,?,?,?)',(digest,row['id'],session,app.config['STORE_TERMS_VERSION'],now,expires));record(db,row['id'],'store_ticket_created');db.commit()
        except Exception:db.rollback();raise
        return jsonify(ticket=key,auth_key=key,expires_at=expires,repo_username='droidcore',repo_url=app.config['STORE_REPO_URL'])
    @app.post('/v1/store/revoke')
    def store_revoke():
        row,session=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            if not db.execute('SELECT 1 FROM sessions WHERE digest=? AND account_id=? AND expires>?',(session,row['id'],int(time.time()))).fetchone():db.rollback();return fail('Session expired or invalid.',401)
            count=db.execute('DELETE FROM store_keys WHERE account_id=?',(row['id'],)).rowcount
            if count:record(db,row['id'],'store_ticket_revoked')
            db.commit()
        except Exception:db.rollback();raise
        return jsonify(ok=True,revoked=count)
    @app.get('/v1/store/keys')
    def store_keys():
        row,session=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        tickets=ticket_info(active_tickets(row['id'],int(time.time())),session)
        return jsonify(keys=tickets,tickets=tickets)
    @app.post('/v1/store/keys/revoke')
    def revoke_keys():
        row,session=authenticate()
        if not row:return fail('Sign in to DroidCore Account first.',401)
        payload=request.get_json(silent=True) if request.is_json else None
        if not isinstance(payload,dict) or not (set(payload)=={'all'} and payload['all'] is True or set(payload)=={'id'} and isinstance(payload['id'],str) and re.fullmatch(r'[0-9a-f]{32}',payload['id'])):return fail('Select a ticket or all tickets.',400)
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            if not db.execute('SELECT 1 FROM sessions WHERE digest=? AND account_id=? AND expires>?',(session,row['id'],int(time.time()))).fetchone():db.rollback();return fail('Session expired or invalid.',401)
            if payload.get('all') is True:count=db.execute('DELETE FROM store_keys WHERE account_id=?',(row['id'],)).rowcount
            else:
                own=db.execute('SELECT digest FROM store_keys WHERE account_id=?',(row['id'],)).fetchall()
                digests=[k['digest'] for k in own if secrets.compare_digest(key_id(k['digest']),payload['id'])]
                if not digests:db.rollback();return fail('Ticket not found.',404)
                count=db.execute('DELETE FROM store_keys WHERE account_id=? AND digest=?',(row['id'],digests[0])).rowcount
            if count:record(db,row['id'],'store_ticket_revoked')
            db.commit()
        except Exception:db.rollback();raise
        return jsonify(ok=True,revoked=count)
    @app.get('/repo/base/repo/<path:filename>')
    def base_repo(filename):return public_repo('_public_base',filename)
    @app.get('/repo/dev/repo/<path:filename>')
    def developer_repo(filename):return public_repo('_public_dev',filename)
    def public_repo(folder,filename):
        # Independent public release directories: never an account view and never
        # any private catalog. Their names cannot match VIEW_RE.
        if request.query_string or not valid_path(filename):return fail('Repository file not found.',404)
        base=app.config['STORE_REPO_ROOT']
        if not base:return fail('Repository file not found.',404)
        branch=Path(base).resolve()/folder
        directory=branch/'repo'; manifest=branch/'public-files.json'
        try:
            if branch.is_symlink() or directory.is_symlink() or manifest.is_symlink() or not directory.is_dir() or not manifest.is_file() or manifest.stat().st_size>65536:return fail('Repository file not found.',404)
            allowed=json.loads(manifest.read_text())
            if not isinstance(allowed,list) or len(allowed)>100 or filename not in allowed:return fail('Repository file not found.',404)
            # Strict file types and package name even if a manifest is misconfigured.
            if not (filename in {'entry.jar','index-v2.json'} or PUBLIC_APKS[folder].fullmatch(filename) or re.fullmatch(r'icons(?:-[0-9]+)?/[A-Za-z0-9_.-]+\.png',filename)):return fail('Repository file not found.',404)
            at=directory
            for part in filename.split('/'):
                at=at/part
                if at.is_symlink():return fail('Repository file not found.',404)
            if not at.is_file() or not at.resolve().is_relative_to(directory.resolve()):return fail('Repository file not found.',404)
        except (OSError,ValueError,TypeError):return fail('Repository file not found.',404)
        resp=send_from_directory(directory,filename,conditional=True,max_age=0)
        resp.headers['Cache-Control']='public, max-age=0, must-revalidate'
        return resp
    @app.get('/repo/<path:filename>')
    def store_repo(filename):
        # Never accept account bearer tokens, raw account passwords or URL-query secrets for repository access.
        if request.query_string:return fail('Query strings are not accepted.',400)
        auth=request.authorization
        if not auth or auth.type!='basic' or auth.username!='droidcore' or not isinstance(auth.password,str) or not KEY_RE.fullmatch(auth.password):return repo_401()
        digest=hashlib.sha256(auth.password.encode()).hexdigest();now=int(time.time())
        key=conn().execute('''SELECT k.account_id FROM store_keys k JOIN sessions s ON s.digest=k.session_digest AND s.account_id=k.account_id WHERE k.digest=? AND k.expires>? AND s.expires>? AND k.terms_version=?''',(digest,now,now,app.config['STORE_TERMS_VERSION'])).fetchone()
        if not key:return repo_401()
        directory,files=get_view(key['account_id'])
        if directory is None:return fail('No catalog assigned to this account.',403)
        if not valid_path(filename) or filename not in files:return fail('Repository file not found.',404)
        candidate=directory/filename
        try:
            # Immutable administrator-owned published views; refuse symlinks or escapes.
            at=directory
            for part in filename.split('/'):
                at=at/part
                if at.is_symlink():return fail('Repository file not found.',404)
            if not candidate.is_file() or not candidate.resolve().is_relative_to(directory.resolve()):return fail('Repository file not found.',404)
        except OSError:return fail('Repository file not found.',404)
        # Serve compressed source archives as raw bytes. Their signed index hashes
        # cover the compressed file, not decompressed tar data.
        opts={'mimetype':'application/octet-stream'} if filename.endswith('_src.tar.gz') else {}
        resp=send_from_directory(directory,filename,conditional=True,max_age=0,**opts)
        if opts:resp.headers.pop('Content-Encoding',None)
        resp.headers['Cache-Control']='private, no-store';resp.headers['Vary']='Authorization';return resp

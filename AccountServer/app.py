"""Independent DroidCore Account API. No BinDB account data is used."""
import hashlib, os, re, secrets, sqlite3, time, unicodedata, uuid
from pathlib import Path
from flask import Flask, request, jsonify, g
from werkzeug.security import generate_password_hash, check_password_hash
from werkzeug.exceptions import HTTPException

from clients import client_bucket, cross_site
from privacy import add_session_details, init_privacy, record, touch_session, username_retired
from schema import migrate

USER_RE = re.compile(r'^[a-zA-Z0-9_][a-zA-Z0-9_.-]{2,31}$')
TTL = 7 * 86400
# OWASP-recommended scrypt cost that keeps memory at 32 MiB per attempt.
HASH_METHOD = 'scrypt:32768:8:3'
BROWSER_COOKIE = "__Secure-DroidCoreBrowser"
BROWSER_PATH = "/droidcore-account/v1/"

def browser_mode():
    return request.headers.get("X-DroidCore-Browser") == "1"

def create_app(db_path=None):
    app = Flask(__name__)
    app.config.update(MAX_CONTENT_LENGTH=16384, DATABASE=str(db_path or os.environ.get('DCS_DB', 'data/accounts.sqlite3')))
    db_file = Path(app.config['DATABASE']); db_file.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
    with sqlite3.connect(db_file) as db:
        db.executescript('''
        PRAGMA journal_mode=WAL;
        CREATE TABLE IF NOT EXISTS accounts (id TEXT PRIMARY KEY, username TEXT NOT NULL COLLATE NOCASE UNIQUE, password_hash TEXT NOT NULL, display_name TEXT NOT NULL, created INTEGER NOT NULL);
        CREATE TABLE IF NOT EXISTS sessions (digest TEXT PRIMARY KEY, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE, expires INTEGER NOT NULL);
        CREATE INDEX IF NOT EXISTS session_expiry ON sessions(expires);
        CREATE TABLE IF NOT EXISTS throttle (scope TEXT PRIMARY KEY, start INTEGER NOT NULL, hits INTEGER NOT NULL);
        ''')
    migrate(db_file)
    db_file.chmod(0o600)
    def conn():
        if 'db' not in g:
            g.db=sqlite3.connect(app.config['DATABASE'],timeout=10);g.db.row_factory=sqlite3.Row;g.db.execute('PRAGMA foreign_keys=ON')
        return g.db
    @app.teardown_appcontext
    def close(_):
        db=g.pop('db',None)
        if db:db.close()
    @app.before_request
    def same_origin_only():
        # The origin proxy checks this too; Caddy forwards requests unfiltered.
        if request.method=='POST' and browser_mode() and cross_site():return error('Cross-origin request rejected.',403)
    @app.after_request
    def headers(resp):
        resp.headers.setdefault('Cache-Control','no-store');resp.headers['X-Content-Type-Options']='nosniff'; return resp
    def error(message, status):return jsonify(error=message),status
    def payload():return request.get_json(silent=True) if request.is_json else None
    def take(scope, limit, seconds):
        db=conn(); now=int(time.time()); db.execute('BEGIN IMMEDIATE')
        try:
            row=db.execute('SELECT start,hits FROM throttle WHERE scope=?',(scope,)).fetchone()
            if row is None or now-row['start']>=seconds:
                db.execute('INSERT OR REPLACE INTO throttle VALUES (?,?,1)',(scope,now)); allowed=True
            elif row['hits']>=limit:allowed=False
            else:db.execute('UPDATE throttle SET hits=hits+1 WHERE scope=?',(scope,));allowed=True
            db.execute('DELETE FROM throttle WHERE start<?',(now-86400,));db.commit();return allowed
        except Exception:db.rollback();raise
    def name_ok(v):
        if not isinstance(v,str):return None
        v=unicodedata.normalize('NFC',v.strip())
        if not 1<=len(v)<=32 or any(unicodedata.category(c) in ('Cc','Cf','Cs') for c in v): return None
        return v
    def creds(data):
        if not isinstance(data,dict):return None
        u,p=data.get('username'),data.get('password')
        if not isinstance(u,str) or not USER_RE.fullmatch(u) or not isinstance(p,str) or not 12<=len(p)<=128 or '\x00' in p:return None
        return u,p
    def public(row):return {'id':row['id'],'username':row['username'],'display_name':row['display_name']}
    def issue(row,label='',kind='signed_in'):
        token=secrets.token_urlsafe(32);digest=hashlib.sha256(token.encode()).hexdigest();now=int(time.time()); db=conn()
        db.execute('BEGIN IMMEDIATE')
        try:
            latest=db.execute('SELECT * FROM accounts WHERE id=?',(row['id'],)).fetchone()
            if not latest or latest['password_hash']!=row['password_hash'] or latest['username']!=row['username']:
                db.rollback();return error('Please authenticate again.',401)
            db.execute('DELETE FROM sessions WHERE expires<?',(now,));db.execute('INSERT INTO sessions VALUES (?,?,?)',(digest,row['id'],now+TTL))
            add_session_details(db,digest,browser_mode(),label);record(db,row['id'],kind,'web' if browser_mode() else 'android');db.commit()
            row=latest
        except Exception:db.rollback();raise
        if browser_mode():
            response=jsonify(account=public(row),expires_in=TTL)
            response.set_cookie(BROWSER_COOKIE,token,max_age=TTL,secure=True,httponly=True,samesite='Strict',path=BROWSER_PATH)
            return response
        return jsonify(account=public(row),token=token,expires_in=TTL)
    def authenticate():
        value=request.headers.get('Authorization','')
        if browser_mode():
            if value:return None,None
            values=request.cookies.getlist(BROWSER_COOKIE)
            if len(values)!=1:return None,None
            token=values[0]
        else:
            if not value.startswith('Bearer ') or len(value)>150:return None,None
            token=value[7:];
        if not re.fullmatch(r'[A-Za-z0-9_-]{43}',token):return None,None
        digest=hashlib.sha256(token.encode()).hexdigest()
        row=conn().execute('SELECT a.* FROM sessions s JOIN accounts a ON a.id=s.account_id WHERE s.digest=? AND s.expires>?',(digest,int(time.time()))).fetchone()
        if row:touch_session(conn(),digest)
        return row,digest
    # Constant dummy hash reduces differences between unknown usernames and bad passwords.
    dummy=generate_password_hash(secrets.token_hex(24),method=HASH_METHOD)
    @app.get('/v1/health')
    def health():return jsonify(service='DroidCore Account',api_version=1,status='ok')
    @app.post('/v1/register')
    def register():
        if not take('register:'+client_bucket(),8,3600):return error('Try again later.',429)
        data=payload();pair=creds(data)
        if pair is None:return error('Use a 3–32 character username and 12–128 character password.',400)
        u,p=pair;display=name_ok(data.get('display_name',u))
        if display is None:return error('Invalid display name.',400)
        if username_retired(conn(),u):return error('Username unavailable.',409)
        hashed=generate_password_hash(p,method=HASH_METHOD); uid=str(uuid.uuid4());db=conn()
        try:
            with db:
                db.execute('INSERT INTO accounts VALUES (?,?,?,?,?)',(uid,u,hashed,display,int(time.time())))
                db.execute('INSERT INTO reserved_usernames VALUES (?,?)',(u,uid))
        except sqlite3.IntegrityError:return error('Username unavailable.',409)
        return issue(db.execute('SELECT * FROM accounts WHERE id=?',(uid,)).fetchone(),data.get('device_label'),'account_created')
    @app.post('/v1/login')
    def login():
        data=payload();pair=creds(data)
        if pair is None:return error('Invalid username or password.',401)
        u,p=pair
        # Per-client limits stop guessing without letting a stranger lock the owner out.
        # The wider account limit still slows an attack spread over many addresses.
        who=client_bucket()
        if not take('login-ip:'+who,30,300) or not take('login-user:'+u.lower()+':'+who,8,300) or not take('login-account:'+u.lower(),100,300):return error('Try again later.',429)
        row=conn().execute('SELECT * FROM accounts WHERE username=?',(u,)).fetchone()
        ok=check_password_hash(row['password_hash'] if row else dummy,p)
        if not row or not ok:return error('Invalid username or password.',401)
        if not row['password_hash'].startswith(HASH_METHOD+'$'):
            with conn() as db:db.execute('UPDATE accounts SET password_hash=? WHERE id=? AND password_hash=?',(generate_password_hash(p,method=HASH_METHOD),row['id'],row['password_hash']))
            row=conn().execute('SELECT * FROM accounts WHERE id=?',(row['id'],)).fetchone()
            if not row or not check_password_hash(row['password_hash'],p):return error('Please authenticate again.',401)
        return issue(row,data.get('device_label'))
    @app.get('/v1/me')
    def me():
        row,_=authenticate()
        if not row:return error('Session expired or invalid.',401)
        return jsonify(account=public(row))
    @app.post('/v1/logout')
    def logout():
        row,digest=authenticate()
        if not row and not browser_mode():return error('Session expired or invalid.',401)
        if row:
            with conn() as db:db.execute('DELETE FROM sessions WHERE digest=?',(digest,))
        response=jsonify(ok=True)
        if browser_mode():response.delete_cookie(BROWSER_COOKIE,path=BROWSER_PATH,secure=True,httponly=True,samesite='Strict')
        return response
    from store_access import init_store
    init_store(app, db_file, conn, authenticate)
    from account_web import init_web
    init_web(app,db_file,conn,authenticate,take,name_ok,USER_RE,public)
    from corefind import init_corefind
    init_corefind(app,db_file,conn,authenticate,take)
    init_privacy(app,conn,authenticate,take,public)
    from chat import init_chat
    init_chat(app,db_file,conn,authenticate,take)
    @app.errorhandler(HTTPException)
    def http_error(exc):
        messages={404:'Not found.',405:'Method not allowed.',413:'Request too large.'}
        if exc.code is None or exc.response is not None:return exc
        return error(messages.get(exc.code,'Request failed.'),exc.code)
    return app

if __name__=='__main__':
    os.umask(0o077)
    create_app().run(host='127.0.0.1',port=8766,debug=False)

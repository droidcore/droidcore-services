"""Private self-service profile and static account dashboard (no DB access from JS)."""
import base64, hashlib, io, re, sqlite3, time
from pathlib import Path
from flask import request, jsonify, Response
from werkzeug.security import check_password_hash, generate_password_hash
from PIL import Image, UnidentifiedImageError
from chat import remove_all_devices
from privacy import record, username_retired

MAX_AVATAR=11000
DASHBOARD=Path(__file__).resolve().parent/'dashboard'
ORIGIN_LIMIT=65536

def build_dashboard():
    """Inline the page's one stylesheet and one script and hash both for the CSP."""
    def digest(data):return "'sha256-"+base64.b64encode(hashlib.sha256(data).digest()).decode()+"'"
    html=(DASHBOARD/'account.html').read_bytes();hashes=[]
    for name,tag in (('account.js',b'script'),('account.css',b'style')):
        asset=(DASHBOARD/name).read_bytes().strip();slot=b'<%b>/*%b*/</%b>'%(tag,name.encode(),tag)
        if html.count(slot)!=1 or b'</'+tag in asset.lower():raise RuntimeError('Invalid dashboard assets')
        html=html.replace(slot,b'<%b>%b</%b>'%(tag,asset,tag));hashes.append(digest(asset))
    if len(html)>ORIGIN_LIMIT:raise RuntimeError('Dashboard exceeds the origin proxy limit')
    return html,hashes[0],hashes[1]

def avatar_bytes(encoded):
    if not isinstance(encoded,str) or len(encoded)>14800:raise ValueError('Invalid photo size')
    try:
        blob=base64.b64decode(encoded,validate=True)
        if not blob or len(blob)>MAX_AVATAR:raise ValueError('Invalid photo size')
        with Image.open(io.BytesIO(blob),formats=['JPEG']) as im:
            if im.format!='JPEG' or not 1<=im.width<=256 or not 1<=im.height<=256:raise ValueError('Photo must be at most 256×256')
            im.load(); image=im.convert('RGB')
            out=io.BytesIO();image.save(out,format='JPEG',quality=78,optimize=True)
        result=out.getvalue()
        if len(result)>MAX_AVATAR:raise ValueError('Invalid photo size')
        return result
    except (OSError,ValueError,TypeError,UnidentifiedImageError,Image.DecompressionBombError):raise ValueError('Choose a valid JPEG profile photo under the size limit') from None

def init_web(app,db_file,conn,authenticate,take,name_ok,user_re,public):
    with sqlite3.connect(db_file) as db:
        db.execute('PRAGMA foreign_keys=ON')
        db.executescript('''
        CREATE TABLE IF NOT EXISTS profile_photos(account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE, jpeg BLOB NOT NULL CHECK(length(jpeg)<=11000));
        CREATE TABLE IF NOT EXISTS reserved_usernames(username TEXT PRIMARY KEY COLLATE NOCASE, account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE);
        INSERT OR IGNORE INTO reserved_usernames SELECT username,id FROM accounts;
        ''')
    def fail(msg,code=400):return jsonify(error=msg),code
    def body():return request.get_json(silent=True) if request.is_json else None
    def current(db,row,digest):
        return db.execute('SELECT a.* FROM accounts a JOIN sessions s ON s.account_id=a.id WHERE a.id=? AND s.digest=? AND s.expires>?',(row['id'],digest,int(time.time()))).fetchone()
    def profile(row):
        photo=conn().execute('SELECT jpeg FROM profile_photos WHERE account_id=?',(row['id'],)).fetchone()
        return {'account':public(row),'avatar_jpeg':base64.b64encode(photo[0]).decode('ascii') if photo else None}
    html,script,style=build_dashboard()
    @app.get('/account')
    @app.get('/account/')
    def dashboard():
        csp="default-src 'none'; script-src "+script+"; style-src "+style+"; img-src data: blob:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'; object-src 'none'"
        return Response(html,mimetype='text/html',headers={'Content-Security-Policy':csp,'X-Frame-Options':'DENY','Referrer-Policy':'no-referrer','Permissions-Policy':'camera=(), microphone=(), geolocation=()','Cross-Origin-Opener-Policy':'same-origin','Cross-Origin-Resource-Policy':'same-origin','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'})
    @app.get('/v1/profile')
    def get_profile():
        row,digest=authenticate()
        if not row:return fail('Session expired or invalid.',401)
        return jsonify(profile(row))
    @app.post('/v1/profile')
    def set_profile():
        row,digest=authenticate()
        if not row:return fail('Session expired or invalid.',401)
        payload=body()
        if not isinstance(payload,dict) or not payload or set(payload)-{'display_name','avatar_jpeg'}:return fail('Invalid profile fields.')
        display=name_ok(payload['display_name']) if 'display_name' in payload else None
        if 'display_name' in payload and display is None:return fail('Display name must contain 1–32 visible characters.')
        avatar=None
        if 'avatar_jpeg' in payload and payload['avatar_jpeg'] is not None:
            try:avatar=avatar_bytes(payload['avatar_jpeg'])
            except ValueError as exc:return fail(str(exc))
        if not take('profile:'+row['id'],20,300):return fail('Try again later.',429)
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            latest=current(db,row,digest)
            if not latest:db.rollback();return fail('Session expired or invalid.',401)
            if display is not None:db.execute('UPDATE accounts SET display_name=? WHERE id=?',(display,row['id']))
            if 'avatar_jpeg' in payload:
                if avatar is None:db.execute('DELETE FROM profile_photos WHERE account_id=?',(row['id'],))
                else:db.execute('INSERT OR REPLACE INTO profile_photos VALUES (?,?)',(row['id'],avatar))
            db.commit()
        except Exception:db.rollback();raise
        return jsonify(profile(db.execute('SELECT * FROM accounts WHERE id=?',(row['id'],)).fetchone()))
    @app.post('/v1/account/username')
    def username():
        row,digest=authenticate()
        if not row:return fail('Session expired or invalid.',401)
        data=body()
        if not isinstance(data,dict) or set(data)!={'username','password'}:return fail('New username and current password required.')
        username=data['username'];password=data['password']
        if not isinstance(username,str) or not user_re.fullmatch(username) or not isinstance(password,str) or not 12<=len(password)<=128 or '\x00' in password:return fail('Invalid username or password.')
        if not take('rename:'+row['id'],6,300):return fail('Try again later.',429)
        if not check_password_hash(row['password_hash'],password):return fail('Current password is incorrect.',403)
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            latest=current(db,row,digest)
            if not latest:db.rollback();return fail('Session expired or invalid.',401)
            if latest['password_hash']!=row['password_hash']:db.rollback();return fail('Please authenticate again.',403)
            reserved=db.execute('SELECT account_id FROM reserved_usernames WHERE username=?',(username,)).fetchone()
            if (reserved and reserved[0]!=row['id']) or username_retired(db,username):db.rollback();return fail('Username unavailable.',409)
            if not reserved and db.execute('SELECT COUNT(*) FROM reserved_usernames WHERE account_id=?',(row['id'],)).fetchone()[0]>=32:db.rollback();return fail('Username history limit reached; choose one of your previous usernames.',409)
            db.execute('INSERT OR IGNORE INTO reserved_usernames VALUES (?,?)',(username,row['id']))
            db.execute('UPDATE accounts SET username=? WHERE id=?',(username,row['id']))
            record(db,row['id'],'username_changed')
            db.commit()
        except sqlite3.IntegrityError:db.rollback();return fail('Username unavailable.',409)
        except Exception:db.rollback();raise
        return jsonify(profile(db.execute('SELECT * FROM accounts WHERE id=?',(row['id'],)).fetchone()))

    @app.post('/v1/account/password')
    def change_password():
        row,digest=authenticate()
        if not row:return fail('Session expired or invalid.',401)
        data=body()
        if not isinstance(data,dict) or set(data)!={'current_password','new_password'}:return fail('Current and new password required.')
        old,new=data['current_password'],data['new_password']
        if not all(isinstance(v,str) and 12<=len(v)<=128 and '\x00' not in v for v in (old,new)):return fail('Use 12–128 character passwords.')
        if old==new:return fail('Choose a different password.')
        if not take('password:'+row['id'],5,300):return fail('Try again later.',429)
        if not check_password_hash(row['password_hash'],old):return fail('Current password is incorrect.',403)
        hashed=generate_password_hash(new,method='scrypt:32768:8:3')
        db=conn();db.execute('BEGIN IMMEDIATE')
        try:
            latest=current(db,row,digest)
            if not latest:db.rollback();return fail('Session expired or invalid.',401)
            if latest['password_hash']!=row['password_hash']:db.rollback();return fail('Please authenticate again.',403)
            db.execute('UPDATE accounts SET password_hash=? WHERE id=?',(hashed,row['id']))
            db.execute('DELETE FROM sessions WHERE account_id=? AND digest<>?',(row['id'],digest))
            db.execute('DELETE FROM corefind_unlocks WHERE device_id IN (SELECT id FROM corefind_devices WHERE account_id=?)',(row['id'],))
            db.execute('DELETE FROM corefind_activations WHERE account_id=?',(row['id'],))
            remove_all_devices(db,row['id'])
            record(db,row['id'],'password_changed')
            db.commit()
        except Exception:db.rollback();raise
        return jsonify(ok=True,other_sessions_revoked=True)

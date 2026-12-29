import base64,concurrent.futures,hashlib,json,secrets,sqlite3,tempfile,threading,time
from pathlib import Path
from app import create_app
with tempfile.TemporaryDirectory() as td:
 root=Path(td);d=root/'views/standard/repo';d.mkdir(parents=True);(d/'entry.jar').write_bytes(b'entry');(d.parent/'public-files.json').write_text(json.dumps(['entry.jar']));db=root/'test.db';app=create_app(db);app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');c=app.test_client()
 r=c.post('/v1/register',json={'username':'race_account','password':'disposable-test-password'}).json;aid=r['account']['id'];t1=r['token'];t2=c.post('/v1/login',json={'username':'race_account','password':'disposable-test-password'}).json['token'];A={'Authorization':'Bearer '+t1};B={'Authorization':'Bearer '+t2};payload={'accepted':True,'terms_version':'preview-1'};barrier=threading.Barrier(2)
 def activate(h):
  barrier.wait();return app.test_client().post('/v1/store/activate',headers=h,json=payload)
 with concurrent.futures.ThreadPoolExecutor(2) as pool:r1,r2=list(pool.map(activate,[A,B]))
 assert sorted([r1.status_code,r2.status_code])==[200,409]
 key=(r1 if r1.status_code==200 else r2).json['ticket'];assert (r1 if r1.status_code==200 else r2).json['auth_key']==key
 def basic(k):return {'Authorization':'Basic '+base64.b64encode(('droidcore:'+k).encode()).decode()}
 assert c.get('/repo/entry.jar',headers=basic(key)).status_code==200
 for h in (A,B):
  status=c.get('/v1/store/status',headers=h).json;assert status['active'] and status['ticket_count']==1;assert c.post('/v1/store/activate',headers=h,json=payload).status_code==409
 # Recreate an old-version duplicate as a migration fixture; both existing tickets remain valid.
 losing=t1 if r1.status_code==409 else t2;legacy='dc_repo_'+secrets.token_urlsafe(32);now=int(time.time())
 with sqlite3.connect(db) as con:
  sess=hashlib.sha256(losing.encode()).hexdigest();expires=con.execute('SELECT expires FROM sessions WHERE digest=?',(sess,)).fetchone()[0];con.execute('INSERT INTO store_keys VALUES (?,?,?,?,?,?)',(hashlib.sha256(legacy.encode()).hexdigest(),aid,sess,'preview-1',now,expires))
 st=c.get('/v1/store/status',headers=A).json;assert st['ticket_count']==2 and c.get('/repo/entry.jar',headers=basic(legacy)).status_code==200 and c.get('/repo/entry.jar',headers=basic(key)).status_code==200;assert c.post('/v1/store/activate',headers=A,json=payload).status_code==409
 assert c.post('/v1/store/revoke',headers=B,json={}).json['revoked']==2;assert c.get('/repo/entry.jar',headers=basic(key)).status_code==401;assert c.get('/repo/entry.jar',headers=basic(legacy)).status_code==401;assert c.post('/v1/store/activate',headers=A,json=payload).status_code==200
 with sqlite3.connect(db) as con:con.execute('UPDATE store_keys SET expires=0 WHERE account_id=?',(aid,))
 assert not c.get('/v1/store/status',headers=B).json['active'];assert c.post('/v1/store/activate',headers=B,json=payload).status_code==200
 print('PASS: simultaneous cross-session activation admits one ticket; legacy tickets preserved; explicit account-wide revocation and expiry work')

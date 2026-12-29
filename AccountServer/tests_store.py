import json, tempfile, sqlite3, base64, time, hashlib
from pathlib import Path
from app import create_app
with tempfile.TemporaryDirectory() as td:
 root=Path(td);db=root/'test.sqlite3';app=create_app(db);app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');client=app.test_client();tests=0
 def check(condition):
  global tests
  assert condition;tests+=1
 for view,names in [('standard',['entry.jar','public.apk']),('beta',['entry.jar','public.apk','beta.apk'])]:
  folder=root/'views'/view/'repo';folder.mkdir(parents=True)
  for name in names:(folder/name).write_bytes((view+'-'+name).encode())
  (folder.parent/'public-files.json').write_text(json.dumps(names))
  (folder/'private.key').write_text('never serve')
 def register(name):
  r=client.post('/v1/register',json={'username':name,'password':'disposable-test-password'});assert r.status_code==200
  return r.json['account']['id'],{'Authorization':'Bearer '+r.json['token']}
 def auth(key):return {'Authorization':'Basic '+base64.b64encode(('droidcore:'+key).encode()).decode()}
 def activate(h):return client.post('/v1/store/activate',headers=h,json={'accepted':True,'terms_version':'preview-1'})
 aid,A=register('alice_test');bid,B=register('bob_test');
 with sqlite3.connect(db) as d:d.execute('INSERT INTO store_grants VALUES(?,?)',(bid,'beta'));d.commit()
 check(client.get('/repo/entry.jar').status_code==401)
 check(client.get('/repo/entry.jar',headers=A).status_code==401)
 check(client.get('/v1/store/terms').status_code==401)
 check(client.get('/v1/store/terms',headers=A).json['version']=='preview-1')
 check(client.post('/v1/store/activate',headers=A,json={'accepted':False,'terms_version':'preview-1'}).status_code==400)
 check(client.post('/v1/store/activate',headers=A,json={'accepted':True,'terms_version':'old'}).status_code==400)
 check(client.get('/v1/store/status',headers=A).json['available'])
 r=activate(A);check(r.status_code==200);key=r.json['auth_key'];h=auth(key);check(r.json['repo_username']=='droidcore')
 check(client.get('/repo/entry.jar',headers=h).data==b'standard-entry.jar')
 check(client.get('/repo/public.apk',headers=h).status_code==200)
 check(client.get('/repo/beta.apk',headers=h).status_code==404)
 check(client.get('/repo/private.key',headers=h).status_code==404)
 check(client.get('/repo/entry.jar?key=x',headers=h).status_code==400)
 check(client.get('/repo/../beta/repo/beta.apk',headers=h).status_code==404)
 check(client.get('/repo/entry.jar',headers=h).headers['Cache-Control']=='private, no-store')
 check(client.head('/repo/public.apk',headers=h).status_code==200)
 rr=client.get('/repo/public.apk',headers={**h,'Range':'bytes=0-4'});check(rr.status_code==206 and rr.data==b'stand')
 kb=activate(B).json['auth_key'];hb=auth(kb);check(client.get('/repo/beta.apk',headers=hb).data==b'beta-beta.apk')
 check(client.get('/repo/entry.jar',headers=hb).data==b'beta-entry.jar')
 with sqlite3.connect(db) as d:
  check(d.execute('SELECT digest FROM store_keys WHERE account_id=?',(aid,)).fetchone()[0]==hashlib.sha256(key.encode()).hexdigest())
  d.execute('UPDATE store_grants SET view_name=? WHERE account_id=?',('standard',bid));d.commit()
 check(client.get('/repo/beta.apk',headers=hb).status_code==404)
 check(client.get('/v1/store/status',headers=A).json['active'])
 check(activate(A).status_code==409)
 check(client.get('/repo/entry.jar',headers=h).status_code==200)
 check(client.post('/v1/store/revoke',headers=A).status_code==200)
 newkey=activate(A).json['auth_key'];check(newkey!=key)
 check(client.get('/repo/entry.jar',headers=h).status_code==401)
 check(client.get('/repo/entry.jar',headers=auth(newkey)).status_code==200)
 check(client.post('/v1/store/revoke',headers=A).status_code==200)
 check(client.get('/repo/entry.jar',headers=auth(newkey)).status_code==401)
 check(client.post('/v1/logout',headers=B).status_code==200)
 check(client.get('/repo/entry.jar',headers=hb).status_code==401)
 c=activate(A);h2=auth(c.json['auth_key']);app.config['STORE_TERMS_VERSION']='preview-2';check(client.get('/repo/entry.jar',headers=h2).status_code==401)
 app.config['STORE_DEFAULT_VIEW']='';check(client.get('/v1/store/status',headers=A).json['available']==False)
 print(tests,'store permission/key lifecycle checks passed')

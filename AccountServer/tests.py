import json, tempfile, sqlite3
from pathlib import Path
from app import create_app
with tempfile.TemporaryDirectory() as td:
 p=Path(td)/'test.sqlite3'; app=create_app(p); c=app.test_client(); n=0
 def check(claim):
  global n
  assert claim;n+=1
 check(c.get('/v1/health').status_code==200)
 check(c.get('/v1/me').status_code==401)
 check(c.post('/v1/register',json={'username':'abc','password':'short'}).status_code==400)
 check(c.post('/v1/register',json={'username':'bad space','password':'long test password'}).status_code==400)
 r=c.post('/v1/register',json={'username':'dev_account','password':'long test password','display_name':'Test profile'});check(r.status_code==200);a=r.get_json();t=a['token']; h={'Authorization':'Bearer '+t};check(a['account']['display_name']=='Test profile')
 check(c.post('/v1/register',json={'username':'DEV_ACCOUNT','password':'long test password'}).status_code==409)
 check(c.get('/v1/me',headers=h).json['account']['id']==a['account']['id'])
 check(c.post('/v1/login',json={'username':'dev_account','password':'wrong password long'}).status_code==401)
 r2=c.post('/v1/login',json={'username':'DEV_ACCOUNT','password':'long test password'});check(r2.status_code==200 and r2.json['token']!=t)
 check(c.post('/v1/logout',headers=h).status_code==200);check(c.get('/v1/me',headers=h).status_code==401)
 check(c.get('/v1/me',headers={'Authorization':'Bearer '+r2.json['token']}).status_code==200)
 with sqlite3.connect(p) as db:
  ph=db.execute('select password_hash from accounts').fetchone()[0];check(ph.startswith('scrypt:') and 'long test password' not in ph); dig=db.execute('select digest from sessions').fetchone()[0];check(dig!=r2.json['token'] and len(dig)==64)
  db.execute('update sessions set expires=0');db.commit()
 check(c.get('/v1/me',headers={'Authorization':'Bearer '+r2.json['token']}).status_code==401)
 check(c.get('/v1/health').headers['Cache-Control']=='no-store')
 check(c.post('/v1/login',data='x'*17000,content_type='application/json').status_code==413)
 for i in range(6): c.post('/v1/login',json={'username':'dev_account','password':'wrong password long'})
 check(c.post('/v1/login',json={'username':'dev_account','password':'long test password'}).status_code==429)
 print(f'{n} account API checks passed')

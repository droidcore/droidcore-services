"""Isolated enrollment tests; no actual phone, account, or remote commands."""
import hashlib,sqlite3,time
from pathlib import Path
from tempfile import TemporaryDirectory
from concurrent.futures import ThreadPoolExecutor
from app import create_app
pw='disposable-test-password'
with TemporaryDirectory() as td:
 path=Path(td)/'db';app=create_app(path);n=0
 def post(client,route,data,headers=None,status=200):
  global n
  r=client.post('/v1/'+route,json=data,headers=headers or {})
  assert r.status_code==status,(route,r.status_code,r.json)
  n+=1;return r.json
 def fixture(name):
  c=app.test_client();a=post(c,'register',{'username':name,'password':pw})
  h={'Authorization':'Bearer '+a['token']}
  w=app.test_client();b={'X-DroidCore-Browser':'1'}
  post(w,'login',{'username':name,'password':pw},b)
  w.set_cookie('__Secure-DroidCoreBrowser',w.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/').value,path='/v1/')
  return c,h,w,b,a['account']['id']
 def issue(f,password=pw,status=200):
  return post(f[2],'corefind/activation',{'password':password},f[3],status)
 def enroll(f,ticket,status=200,password=pw,consent=True):
  return post(f[0],'corefind/enroll',dict(model='Fixture',product_name='fixture',product_id='test',manufacturer='Fixture',sdk=34,admin=False,password=password,consent=consent,activation_ticket=ticket),f[1],status)
 a=fixture('ticket_alice');b=fixture('ticket_bob')
 post(a[0],'corefind/activation',{'password':pw},a[1],403)
 issue(a,'incorrect-password',403)
 t=issue(a)['activation_ticket']
 with sqlite3.connect(path) as db:
  digest=db.execute('SELECT digest FROM corefind_activations WHERE account_id=?',(a[4],)).fetchone()[0]
  assert digest==hashlib.sha256(t.encode()).hexdigest() and digest!=t
 enroll(b,t,403);enroll(a,t,400,consent=False)
 enroll(a,t,403,password='wrong-password-123')
 d=enroll(a,t)
 enroll(a,t,403)
 assert len(a[0].get('/v1/corefind/devices',headers=a[1]).json['devices'])==1
 t=issue(b)['activation_ticket']
 with sqlite3.connect(path) as db:db.execute('UPDATE corefind_activations SET expires=? WHERE account_id=?',(int(time.time())-1,b[4]))
 enroll(b,t,403)
 t=issue(b)['activation_ticket'];t2=issue(b)['activation_ticket'];enroll(b,t,403)
 post(b[2],'logout',{},b[3]);enroll(b,t2,403)
 c=fixture('ticket_charlie');t=issue(c)['activation_ticket']
 post(c[2],'account/password',{'current_password':pw,'new_password':'new-test-password'},c[3])
 # Native session revoked; sign in with new password then verify old activation fails.
 fresh=post(c[0],'login',{'username':'ticket_charlie','password':'new-test-password'})
 c=(c[0],{'Authorization':'Bearer '+fresh['token']},c[2],c[3],c[4])
 enroll(c,t,403,password='new-test-password')
 r=fixture('ticket_race');t=issue(r)['activation_ticket']
 def race(_):
  with app.test_client() as client:
   return client.post('/v1/corefind/enroll',headers=r[1],json=dict(model='Fixture',product_name='fixture',product_id='test',manufacturer='Fixture',sdk=34,admin=False,password=pw,consent=True,activation_ticket=t)).status_code
 with ThreadPoolExecutor(2) as pool: assert sorted(pool.map(race,range(2)))==[200,403]
 print(n,'activation tests passed, including atomic concurrent replay rejection')

"""Contact strings are scoped to a pending/active lost notice, never a phone credential."""
import sqlite3,tempfile,time
from pathlib import Path
from app import create_app
pw='disposable-test-password'
with tempfile.TemporaryDirectory() as td:
 path=Path(td)/'db'
 # Test migration from the earlier lost-mode schema.
 app=create_app(path)
 with sqlite3.connect(path) as db:db.execute('ALTER TABLE corefind_lost DROP COLUMN contact')
 app=create_app(path)
 def post(c,route,data,h=None,status=200):
  r=c.post('/v1/'+route,json=data,headers=h or {});assert r.status_code==status,(route,r.status_code,r.json);return r.json
 def fixture(name):
  c=app.test_client();a=post(c,'register',{'username':name,'password':pw});A={'Authorization':'Bearer '+a['token']}
  w=app.test_client();H={'X-DroidCore-Browser':'1'}
  post(w,'login',{'username':name,'password':pw},H)
  w.set_cookie('__Secure-DroidCoreBrowser',w.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/').value,path='/v1/')
  ticket=post(w,'corefind/activation',{'password':pw},H)['activation_ticket']
  d=post(c,'corefind/enroll',dict(model='Fixture',product_name='fixture',product_id='test',manufacturer='Fixture',sdk=34,admin=True,password=pw,consent=True,activation_ticket=ticket),A)
  D={'Authorization':'Bearer '+d['device_token']}
  post(c,'corefind/poll',{'admin':True,'lost_mode_v1':True},D)
  return c,A,D,d['device_id']
 a,A,D,did=fixture('contact_alice');b,B,E,bid=fixture('contact_bob')
 lock={'device_id':did,'action':'lock','password':pw,'release_mode':'account'}
 post(b,'corefind/command',{**lock,'contact':'Not mine'},B,404)
 post(a,'corefind/command',{**lock,'contact':'x'*161},A,400)
 post(a,'corefind/command',{**lock,'contact':'a\nb'},A,400)
 post(a,'corefind/command',{**lock,'contact':{}},A,400)
 contact='If found, call +48 000 000 000'
 cmd=post(a,'corefind/command',{**lock,'contact':contact},A)
 assert post(a,'corefind/poll',{'admin':True,'lost_mode_v1':True},D)['command']['id']==cmd['command_id']
 assert post(b,'corefind/poll',{'admin':True,'lost_mode_v1':True},E)['lost_mode'] is None
 state=post(a,'corefind/ack',{'command_id':cmd['command_id'],'success':True},D)['lost_mode']
 assert state['contact']==contact and state['mode']=='account'
 assert a.get('/v1/corefind/devices',headers=A).json['devices'][0]['lost_mode']['contact']==contact
 assert b.get('/v1/corefind/devices',headers=B).json['devices'][0]['lost_mode'] is None
 assert post(a,'corefind/command',{'device_id':did,'action':'end_lost','password':pw},A)['lost_mode'] is None
 with sqlite3.connect(path) as db:assert db.execute('SELECT contact FROM corefind_lost WHERE device_id=?',(did,)).fetchone()[0]==''
 # New fixture to avoid rate limit: next lock without contact does not carry old message.
 c,C,F,cid=fixture('contact_charlie');q={'device_id':cid,'action':'lock','password':pw,'release_mode':'account'}
 cmd=post(c,'corefind/command',{**q,'contact':'Old contact'},C)
 post(c,'corefind/poll',{'admin':True,'lost_mode_v1':True},F);post(c,'corefind/ack',{'command_id':cmd['command_id'],'success':True},F)
 post(c,'corefind/command',{'device_id':cid,'action':'end_lost','password':pw},C)
 cmd=post(c,'corefind/command',q,C);post(c,'corefind/poll',{'admin':True,'lost_mode_v1':True},F)
 assert post(c,'corefind/ack',{'command_id':cmd['command_id'],'success':True},F)['lost_mode']['contact']==''
 print('PASS: migration, contact validation, cross-account isolation, lifecycle clear and no stale contact')

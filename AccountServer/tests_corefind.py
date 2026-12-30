"""Synthetic account/device lifecycle tests; no real phone commands."""
import hashlib,json,sqlite3,tempfile,time,threading
from pathlib import Path
from werkzeug.serving import make_server,WSGIRequestHandler
from werkzeug.test import Client
from werkzeug.wrappers import Response
from app import create_app
from origin_proxy import DroidCoreOriginProxy
class Quiet(WSGIRequestHandler):
 def log(self,*args,**kwargs):pass
with tempfile.TemporaryDirectory() as td:
 root=Path(td);dbfile=root/'db';app=create_app(dbfile);server=make_server('127.0.0.1',0,app,request_handler=Quiet);threading.Thread(target=server.serve_forever,daemon=True).start()
 try:
  client=Client(DroidCoreOriginProxy(lambda e,s:Response('original')(e,s),server.server_port),Response);base='https://bindb.online';prefix='/droidcore-account/v1/';pw='disposable-test-password';n=0
  def post(path,data,h=None,expected=200):
   global n
   r=client.post(prefix+path,base_url=base,json=data,headers=h or {});assert r.status_code==expected,(path,r.status_code,r.json);n+=1;return r.json
  def get(path,h=None,expected=200):
   global n
   r=client.get(prefix+path,base_url=base,headers=h or {});assert r.status_code==expected,(path,r.status_code,r.json);n+=1;return r.json
  def reg(name):return post('register',{'username':name,'password':pw})
  def auth(r):return {'Authorization':'Bearer '+r['token']}
  def device(r):return {'Authorization':'Bearer '+r['device_token']}
  def ticket(name):
   h={'X-DroidCore-Browser':'1','Origin':base,'Sec-Fetch-Site':'same-origin'}
   post('login',{'username':name,'password':pw},h)
   return post('corefind/activation',{'password':pw},h)['activation_ticket']
  def info(admin):return {'model':'Fixture phone','product_name':'fixture_product','product_id':'fixture_device','manufacturer':'Fixture','sdk':34,'admin':admin,'password':pw,'consent':True}
  a=reg('corefind_alice');A=auth(a);b=reg('corefind_bob');B=auth(b)
  A2=auth(post('login',{'username':'corefind_alice','password':pw}))
  get('corefind/devices',expected=401)
  post('corefind/enroll',{**info(True),'consent':False},A,400)
  for sdk in (28,38):post('corefind/enroll',{**info(True),'sdk':sdk,'activation_ticket':ticket('corefind_alice')},A,400)
  d=post('corefind/enroll',{**info(True),'sdk':29,'activation_ticket':ticket('corefind_alice')},A);did=d['device_id'];D=device(d);e=post('corefind/enroll',{**info(False),'activation_ticket':ticket('corefind_bob')},B);eid=e['device_id'];E=device(e)
  assert get('corefind/devices',A)['devices'][0]['product_id']=='fixture_device';assert get('corefind/devices',B)['devices'][0]['id']==eid
  assert 'digest' not in get('corefind/devices',A)['devices'][0]
  get('profile',D,401);get('corefind/devices',D,401)
  post('corefind/poll',{'admin':True},A,401)
  post('corefind/command',{'device_id':did,'action':'lock','password':pw},B,404)
  post('corefind/command',{'device_id':eid,'action':'lock','password':pw},B,409)
  post('corefind/command',{'device_id':did,'action':'wipe','password':pw},A,400)
  post('corefind/command',{'device_id':did,'action':'ring','password':'incorrect-test-password'},A,403)
  ring=post('corefind/command',{'device_id':did,'action':'ring','password':pw},A);cid=ring['command_id']
  post('corefind/command',{'device_id':did,'action':'lock','password':pw},A,409)
  assert post('corefind/poll',{'admin':False},E)['command'] is None
  assert post('corefind/poll',{'admin':True},D)['command']['id']==cid
  assert post('corefind/poll',{'admin':True},D)['command'] is None
  post('corefind/ack',{'command_id':cid,'success':True},E,404);post('corefind/ack',{'command_id':cid,'success':True},D)
  assert get('corefind/devices',A)['devices'][0]['latest_command']['state']=='completed'
  lock=post('corefind/command',{'device_id':did,'action':'lock','password':pw},A)
  assert post('corefind/poll',{'admin':True},D)['command']['action']=='lock'
  post('corefind/ack',{'command_id':lock['command_id'],'success':True},D)
  post('corefind/unlock',{'device_id':did,'password':pw,'accept_risk':False},A,400);post('corefind/unlock',{'device_id':did,'password':pw,'accept_risk':True},B,404)
  u=post('corefind/unlock',{'device_id':did,'password':pw,'accept_risk':True},A)['unlock_token']
  req={'unlock_token':u,'password':pw,'action':'remove_immutables'}
  post('corefind/consume-unlock',req,E,403)
  post('corefind/consume-unlock',req,D);post('corefind/consume-unlock',req,D,403);assert get('corefind/devices',A)['devices'][0]['admin'] is False
  u=post('corefind/unlock',{'device_id':did,'password':pw,'accept_risk':True},A)['unlock_token']
  with sqlite3.connect(dbfile) as db:db.execute('UPDATE corefind_unlocks SET expires=? WHERE digest=?',(int(time.time())-1,hashlib.sha256(u.encode()).hexdigest()))
  post('corefind/consume-unlock',{'unlock_token':u,'password':pw,'action':'remove_security'},D,403)
  post('account/password',{'current_password':'wrong-test-password','new_password':'new-test-password'},A,403)
  post('account/password',{'current_password':pw,'new_password':'new-test-password'},A)
  get('me',A2,401);get('me',A)
  post('login',{'username':'corefind_alice','password':pw},expected=401);post('login',{'username':'corefind_alice','password':'new-test-password'})
  assert post('corefind/poll',{'admin':False},D)['command'] is None
  u=post('corefind/unlock',{'device_id':did,'password':'new-test-password','accept_risk':True},A)['unlock_token']
  post('corefind/consume-unlock',{'unlock_token':u,'password':'new-test-password','action':'remove_security'},D)
  post('corefind/poll',{'admin':False},D,401);assert get('corefind/devices',A)['devices']==[]
  post('corefind/remove',{'device_id':eid,'password':'new-test-password'},A,404)
  post('corefind/unenroll',{},E);assert get('corefind/devices',B)['devices']==[]
  print(n,'Corefind account isolation, password rotation, device command/one-time unlock lifecycle checks passed')
 finally:server.shutdown()

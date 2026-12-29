"""Simulated phone confirmations only; never sends actual device commands."""
from tempfile import TemporaryDirectory
from pathlib import Path
from app import create_app
pw='disposable-test-password'
with TemporaryDirectory() as td:
 app=create_app(Path(td)/'db');client=app.test_client()
 def post(path,data,h=None,status=200):
  r=client.post('/v1/'+path,json=data,headers=h or {});assert r.status_code==status,(path,r.status_code,r.json);return r.json
 def auth(t):return {'Authorization':'Bearer '+t}
 def fixture(name):
  a=post('register',{'username':name,'password':pw});A=auth(a['token'])
  web=app.test_client();H={'X-DroidCore-Browser':'1'}
  assert web.post('/v1/login',json={'username':name,'password':pw},headers=H).status_code==200
  web.set_cookie('__Secure-DroidCoreBrowser',web.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/').value,path='/v1/')
  ticket=web.post('/v1/corefind/activation',json={'password':pw},headers=H).json['activation_ticket']
  d=post('corefind/enroll',{'model':'Fixture','product_name':'fixture','product_id':'test','manufacturer':'Fixture','sdk':34,'admin':True,'password':pw,'activation_ticket':ticket,'consent':True},A)
  return A,auth(d['device_token']),d['device_id']
 B,E,eid=fixture('lost_bob')
 for ix,mode in enumerate(('account','phone','both','both')):
  A,D,did=fixture('lost_fixture'+str(ix))
  lock={'device_id':did,'action':'lock','password':pw,'release_mode':mode}
  end={'device_id':did,'action':'end_lost','password':pw}
  post('corefind/command',lock,A,409)
  post('corefind/poll',{'admin':True,'lost_mode_v1':True},D)
  post('corefind/command',lock,B,404)
  c=post('corefind/command',lock,A)
  cid=c['command_id']
  assert post('corefind/poll',{'admin':True,'lost_mode_v1':True},D)['command']['id']==cid
  assert post('corefind/ack',{'command_id':cid,'success':True},D)['lost_mode']['mode']==mode
  phone={'lost_id':cid,'phone_confirmed':True}
  post('corefind/ack',phone,E,409);post('corefind/command',end,B,404)
  if mode=='account':
   post('corefind/ack',phone,D,409);assert post('corefind/command',end,A)['lost_mode'] is None
  elif mode=='phone':
   post('corefind/command',end,A,409);assert post('corefind/ack',phone,D)['lost_mode'] is None
  elif ix==2:
   assert post('corefind/command',end,A)['lost_mode']['web_ok']==1;assert post('corefind/ack',phone,D)['lost_mode'] is None
  else:
   assert post('corefind/ack',phone,D)['lost_mode']['phone_ok']==1;assert post('corefind/command',end,A)['lost_mode'] is None
  assert post('corefind/poll',{'admin':True,'lost_mode_v1':True},D)['lost_mode'] is None
  post('corefind/ack',phone,D,409)
 print('PASS: all release modes, both confirmation orders, older-client gate, cross-device/account rejection, replay rejection')

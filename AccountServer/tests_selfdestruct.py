"""Synthetic one-phone decommissioning test using existing scoped revoke endpoints."""
import tempfile,json,base64,sqlite3
from pathlib import Path
from app import create_app
pw='disposable-test-password'
with tempfile.TemporaryDirectory() as td:
 root=Path(td);db=root/'test.db';app=create_app(db);app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');client=app.test_client();checks=0
 folder=root/'views/standard/repo';folder.mkdir(parents=True);(folder/'entry.jar').write_bytes(b'fixture');(folder.parent/'public-files.json').write_text(json.dumps(['entry.jar']))
 def post(route,data,h=None,expected=200,c=client):
  global checks
  r=c.post('/v1/'+route,json=data,headers=h or {});assert r.status_code==expected,(route,r.status_code,r.json);checks+=1;return r.json
 def get(route,h,expected=200):
  global checks
  r=client.get('/v1/'+route,headers=h);assert r.status_code==expected,(route,r.status_code,r.json);checks+=1;return r.json
 def auth(r):return {'Authorization':'Bearer '+r['token']}
 def dev(r):return {'Authorization':'Bearer '+r['device_token']}
 A=auth(post('register',{'username':'removal_fixture','password':pw}));B=auth(post('login',{'username':'removal_fixture','password':pw}));C=auth(post('register',{'username':'other_fixture','password':pw}))
 def enroll(h):
  w=app.test_client();browser={'X-DroidCore-Browser':'1'};post('login',{'username':'removal_fixture','password':pw},browser,c=w);w.set_cookie('__Secure-DroidCoreBrowser',w.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/').value,path='/v1/');ticket=post('corefind/activation',{'password':pw},browser,c=w)['activation_ticket']
  return post('corefind/enroll',dict(model='Fixture',product_name='fixture',product_id='test',manufacturer='Fixture',sdk=35,admin=True,password=pw,consent=True,activation_ticket=ticket),h)
 d,e=enroll(A),enroll(B);D,E=dev(d),dev(e)
 key=post('store/activate',{'accepted':True,'terms_version':'preview-1'},A)['auth_key'];K={'Authorization':'Basic '+base64.b64encode(('droidcore:'+key).encode()).decode()};assert client.get('/repo/entry.jar',headers=K).status_code==200
 post('corefind/unenroll',{},A,401);post('corefind/unenroll',{},D);post('corefind/unenroll',{},D,401);post('corefind/poll',{'admin':True},D,401)
 assert len(get('corefind/devices',B)['devices'])==1 and get('corefind/devices',B)['devices'][0]['id']==e['device_id']
 post('logout',{},A);get('me',A,401);post('logout',{},A,401);get('me',B);get('me',C);post('corefind/poll',{'admin':True},E)
 assert client.get('/repo/entry.jar',headers=K).status_code==401
 assert post('login',{'username':'removal_fixture','password':pw})['account']['username']=='removal_fixture'
 print(checks,'scoped decommissioning API checks passed; other account/device untouched and revoked Store ticket rejected.')

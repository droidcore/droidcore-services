import base64,hashlib,io,json,re,sqlite3,tempfile,threading
from pathlib import Path
from PIL import Image
from werkzeug.serving import make_server,WSGIRequestHandler
from werkzeug.test import Client
from werkzeug.wrappers import Response
from app import create_app
from origin_proxy import DroidCoreOriginProxy

class Quiet(WSGIRequestHandler):
 def log(self,*args,**kw):pass
with tempfile.TemporaryDirectory() as td:
 root=Path(td);d=root/'views/standard/repo';d.mkdir(parents=True);(d/'entry.jar').write_bytes(b'entry');(d.parent/'public-files.json').write_text(json.dumps(['entry.jar']))
 db=root/'db';app=create_app(db);app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');server=make_server('127.0.0.1',0,app,request_handler=Quiet);threading.Thread(target=server.serve_forever,daemon=True).start()
 try:
  proxy=Client(DroidCoreOriginProxy(lambda e,s:Response('BinDB original')(e,s),server.server_port),Response);base='https://bindb.online';prefix='/droidcore-account';n=0
  def check(cond):
   global n
   assert cond;n+=1
  def get(path,h=None):return proxy.get(prefix+path,base_url=base,headers=h or {})
  def post(path,data,h=None):return proxy.post(prefix+path,base_url=base,headers=h or {},json=data)
  def reg(name):
   r=post('/v1/register',{'username':name,'password':'disposable-test-password'});assert r.status_code==200
   return r.json['account']['id'],{'Authorization':'Bearer '+r.json['token']}
  def activate(h):return post('/v1/store/activate',{'accepted':True,'terms_version':'preview-1'},h).json['auth_key']
  def auth(key):return {'Authorization':'Basic '+base64.b64encode(('droidcore:'+key).encode()).decode()}
  check(proxy.get('/',base_url=base).text=='BinDB original')
  webpage=get('/account');check(webpage.status_code==200 and b'DroidCore Account' in webpage.data);check(webpage.headers['X-Frame-Options']=='DENY');check(webpage.headers['Referrer-Policy']=='no-referrer');check(webpage.headers['Cache-Control']=='no-store');check(not webpage.headers.get('Set-Cookie'))
  for tag in [b'script',b'style']:
   data=re.search(b'<'+tag+b'>(.*?)</'+tag+b'>',webpage.data,re.S)[1];h=base64.b64encode(hashlib.sha256(data).digest()).decode();check("'sha256-"+h+"'" in webpage.headers['Content-Security-Policy'])
  check(get('/account/').status_code==200);check(proxy.head(prefix+'/account',base_url=base).status_code==200);check(get('/account?unexpected=1').status_code==404);check(post('/account',{}).status_code==405)
  check(get('/v1/profile').status_code==401);check(post('/v1/profile',{'display_name':'No'}).status_code==401);check(post('/v1/account/username',{}).status_code==401);check(get('/v1/store/keys').status_code==401);check(post('/v1/store/keys/revoke',{'all':True}).status_code==401)
  aid,A=reg('alice_web');bid,B=reg('bob_web');check(aid!=bid)
  check(post('/v1/profile',{'display_name':'No'},{**A,'Origin':'https://evil.invalid'}).status_code==403)
  check(post('/v1/profile',{'display_name':'<img onerror=alert(1)>'},{**A,'Origin':base}).status_code==200)
  check(get('/v1/profile',B).json['account']['display_name']=='bob_web');check(get('/v1/me',A).json['account']['id']==aid)
  check(post('/v1/profile',{'account_id':bid,'display_name':'hijack'},A).status_code==400);check(post('/v1/profile',{'display_name':'a\u202eb'},A).status_code==400)
  photo=io.BytesIO();Image.new('RGB',(128,128),(40,120,75)).save(photo,format='JPEG');jpeg=base64.b64encode(photo.getvalue()).decode()
  photo=post('/v1/profile',{'avatar_jpeg':jpeg},A);check(photo.status_code==200 and photo.json['avatar_jpeg']);check(get('/v1/profile',B).json['avatar_jpeg'] is None);check(get('/v1/profile',A).json['avatar_jpeg']==photo.json['avatar_jpeg']);check(post('/v1/profile',{'avatar_jpeg':base64.b64encode(b'<svg onload=alert(1)>').decode()},A).status_code==400)
  large=io.BytesIO();Image.new('RGB',(257,257)).save(large,format='JPEG');check(post('/v1/profile',{'avatar_jpeg':base64.b64encode(large.getvalue()).decode()},A).status_code==400)
  check(post('/v1/profile',{'avatar_jpeg':None},A).json['avatar_jpeg'] is None)
  akey=activate(A);bkey=activate(B);login=post('/v1/login',{'username':'alice_web','password':'disposable-test-password'});A2={'Authorization':'Bearer '+login.json['token']};check(post('/v1/store/activate',{'accepted':True,'terms_version':'preview-1'},A2).status_code==409)
  check(get('/repo/entry.jar',auth(akey)).status_code==200);ks=get('/v1/store/keys',A).json['keys'];check(len(ks)==1 and ks[0]['current_session']);check(get('/v1/store/status',A2).json['active'] and not get('/v1/store/status',A2).json['active_current_session']);check(get('/v1/store/status',A2).json['ticket_count']==1);check(len(get('/v1/store/keys',B).json['keys'])==1);check(all('digest' not in x and 'auth_key' not in x for x in ks))
  check(post('/v1/store/keys/revoke',{'id':get('/v1/store/keys',B).json['keys'][0]['id']},A).status_code==404);check(get('/repo/entry.jar',auth(bkey)).status_code==200)
  check(post('/v1/account/username',{'username':'alice_new','password':'incorrect-test-password'},A).status_code==403);check(post('/v1/account/username',{'username':'BOB_WEB','password':'disposable-test-password'},A).status_code==409)
  ren=post('/v1/account/username',{'username':'alice_new','password':'disposable-test-password'},A);check(ren.status_code==200 and ren.json['account']['id']==aid);check(get('/repo/entry.jar',auth(akey)).status_code==200);check(post('/v1/register',{'username':'ALICE_WEB','password':'disposable-test-password'}).status_code==409)
  check(post('/v1/login',{'username':'alice_web','password':'disposable-test-password'}).status_code==401);check(post('/v1/login',{'username':'alice_new','password':'disposable-test-password'}).status_code==200);check(get('/v1/profile',A2).json['account']['username']=='alice_new')
  other=get('/v1/store/keys',A2).json['keys'][0];check(not other['current_session']);check(post('/v1/store/keys/revoke',{'id':other['id']},A2).status_code==200);check(get('/repo/entry.jar',auth(akey)).status_code==401);check(not get('/v1/store/status',A).json['active']);key2=activate(A2);check(get('/repo/entry.jar',auth(key2)).status_code==200);check(post('/v1/store/revoke',{},A).status_code==200);check(get('/repo/entry.jar',auth(key2)).status_code==401);check(post('/v1/store/keys/revoke',{'all':True},A).status_code==200);check(get('/repo/entry.jar',auth(bkey)).status_code==200);check(get('/v1/store/keys',A).json['keys']==[])
  check(post('/v1/logout',{},A).status_code==200);check(get('/v1/profile',A).status_code==401)
  print(n,'dashboard, CSP, profile photo, username reservation, and key-isolation checks passed')
 finally:server.shutdown()

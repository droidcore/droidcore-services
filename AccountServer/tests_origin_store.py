import tempfile,threading,base64,json,sqlite3
from pathlib import Path
from werkzeug.serving import make_server,WSGIRequestHandler
from werkzeug.test import Client
from werkzeug.wrappers import Response
from app import create_app
from origin_proxy import DroidCoreOriginProxy
class Quiet(WSGIRequestHandler):
 def log(self,*args,**kwargs):pass
with tempfile.TemporaryDirectory() as td:
 root=Path(td);d=root/'views/standard/repo';d.mkdir(parents=True);(d/'entry.jar').write_bytes(b'j');(d/'large.apk').write_bytes(b'x'*180000);(d.parent/'public-files.json').write_text(json.dumps(['entry.jar','large.apk']))
 app=create_app(root/'db');app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');server=make_server('127.0.0.1',0,app,request_handler=Quiet);threading.Thread(target=server.serve_forever,daemon=True).start()
 try:
  proxy=Client(DroidCoreOriginProxy(lambda e,s:Response('original')(e,s),server.server_port),Response);base='https://bindb.online';prefix='/droidcore-account'
  assert proxy.get('/',base_url=base).text=='original'
  r=proxy.get(prefix+'/repo/entry.jar',base_url=base);assert r.status_code==401 and r.headers['WWW-Authenticate'].startswith('Basic')
  a=proxy.post(prefix+'/v1/register',base_url=base,json={'username':'proxy_test','password':'disposable-test-password'});assert a.status_code==200
  h={'Authorization':'Bearer '+a.json['token']};act=proxy.post(prefix+'/v1/store/activate',base_url=base,headers=h,json={'accepted':True,'terms_version':'preview-1'});assert act.status_code==200
  b={'Authorization':'Basic '+base64.b64encode(('droidcore:'+act.json['auth_key']).encode()).decode()}
  r=proxy.get(prefix+'/repo/large.apk',base_url=base,headers=b);assert r.status_code==200 and len(r.data)==180000 and r.headers['Cache-Control']=='private, no-store'
  r=proxy.get(prefix+'/repo/large.apk',base_url=base,headers={**b,'Range':'bytes=1-10'});assert r.status_code==206 and len(r.data)==10
  r=proxy.head(prefix+'/repo/large.apk',base_url=base,headers=b);assert r.status_code==200 and r.headers['Content-Length']=='180000'
  assert proxy.get(prefix+'/repo/large.apk',base_url=base,headers=h).status_code==401
  assert proxy.post(prefix+'/v1/logout',base_url=base,headers=h,json={}).status_code==200
  assert proxy.get(prefix+'/repo/large.apk',base_url=base,headers=b).status_code==401
  print('Origin proxy tests passed: Basic challenge, activation, >64KB APK streaming, Range, HEAD, revocation, unaffected BinDB fallback')
 finally:server.shutdown()

import tempfile,threading,sqlite3
from pathlib import Path
from werkzeug.serving import make_server,WSGIRequestHandler
from werkzeug.test import Client
from werkzeug.wrappers import Response
from app import create_app
from origin_proxy import DroidCoreOriginProxy
class Quiet(WSGIRequestHandler):
 def log(self,*args,**kwargs):pass
with tempfile.TemporaryDirectory() as td:
 app=create_app(Path(td)/'db');server=make_server('127.0.0.1',0,app,request_handler=Quiet);threading.Thread(target=server.serve_forever,daemon=True).start()
 try:
  proxy=Client(DroidCoreOriginProxy(lambda e,s:Response('original')(e,s),server.server_port),Response)
  base='https://bindb.online';prefix='/droidcore-account/v1/';h={'X-DroidCore-Browser':'1','Origin':base,'Sec-Fetch-Site':'same-origin'}
  r=proxy.post(prefix+'register',base_url=base,headers=h,json={'username':'browser_fixture','password':'disposable-test-password'})
  assert r.status_code==200,(r.status_code,r.json)
  assert 'token' not in r.json
  cookie=r.headers['Set-Cookie'];assert all(x in cookie for x in ('Max-Age=604800','Secure','HttpOnly','SameSite=Strict','Path=/droidcore-account/v1/'))
  assert proxy.get(prefix+'profile',base_url=base,headers=h).status_code==200
  assert proxy.get(prefix+'profile',base_url=base).status_code==401
  assert proxy.post(prefix+'profile',base_url=base,headers={**h,'Origin':'https://evil.invalid'},json={'display_name':'bad'}).status_code==403
  assert proxy.post(prefix+'profile',base_url=base,headers={'X-DroidCore-Browser':'1'},json={'display_name':'bad'}).status_code==403
  assert proxy.get(prefix+'profile',base_url=base,headers={**h,'Sec-Fetch-Site':'cross-site'}).status_code==403
  assert proxy.get('/droidcore-account/repo/entry.jar',base_url=base,headers=h).status_code==401
  native=proxy.post(prefix+'login',base_url=base,json={'username':'browser_fixture','password':'disposable-test-password'})
  assert native.status_code==200 and 'token' in native.json and 'Set-Cookie' not in native.headers
  assert proxy.post(prefix+'logout',base_url=base,headers=h,json={}).status_code==200
  assert proxy.get(prefix+'profile',base_url=base,headers=h).status_code==401
  assert proxy.get(prefix+'profile',base_url=base,headers={'Authorization':'Bearer '+native.json['token']}).status_code==200
  print('PASS: persistent secure cookie, no JS token, scoped API, CSRF, native independence, logout revocation')
 finally:server.shutdown()

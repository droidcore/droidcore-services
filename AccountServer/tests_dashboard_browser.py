import json,os,subprocess,tempfile,threading,time
from pathlib import Path
from PIL import Image
from werkzeug.serving import make_server,WSGIRequestHandler
from werkzeug.middleware.dispatcher import DispatcherMiddleware
from werkzeug.wrappers import Response
from app import create_app
class Quiet(WSGIRequestHandler):
 def log(self,*args,**kwargs):pass
with tempfile.TemporaryDirectory(prefix='droidcore-web-test-') as td:
 root=Path(td);d=root/'views/standard/repo';d.mkdir(parents=True);(d/'entry.jar').write_bytes(b'entry');(d.parent/'public-files.json').write_text(json.dumps(['entry.jar']))
 app=create_app(root/'db');app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard');existing=app.test_client().post('/v1/register',json={'username':'web_preview','password':'disposable-test-password'});assert existing.status_code==200;assert app.test_client().post('/v1/store/activate',headers={'Authorization':'Bearer '+existing.json['token']},json={'accepted':True,'terms_version':'preview-1'}).status_code==200
 web=app.test_client();H={'X-DroidCore-Browser':'1'}
 assert web.post('/v1/login',headers=H,json={'username':'web_preview','password':'disposable-test-password'}).status_code==200
 web.set_cookie('__Secure-DroidCoreBrowser',web.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/').value,path='/v1/')
 ticket=web.post('/v1/corefind/activation',headers=H,json={'password':'disposable-test-password'}).json['activation_ticket']
 assert app.test_client().post('/v1/corefind/enroll',headers={'Authorization':'Bearer '+existing.json['token']},json={'model':'Fixture phone','product_name':'fixture_product','product_id':'fixture_device','manufacturer':'Fixture','sdk':34,'admin':True,'password':'disposable-test-password','activation_ticket':ticket,'consent':True}).status_code==200
 photo=root/'avatar.jpg';Image.new('RGB',(180,180),(45,160,103)).save(photo,format='JPEG');server=make_server('127.0.0.1',0,DispatcherMiddleware(Response('not found',status=404),{'/droidcore-account':app}),request_handler=Quiet,threaded=True);threading.Thread(target=server.serve_forever,daemon=True).start()
 browser=subprocess.Popen(['nice','-n','19','ionice','-c','3','chromium','--headless=new','--disable-gpu','--no-first-run','--no-default-browser-check','--remote-debugging-port=0','--user-data-dir='+str(root/'browser'),'about:blank'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
 try:
  pf=root/'browser/DevToolsActivePort'
  for i in range(100):
   if pf.is_file():break
   time.sleep(.1)
  assert pf.is_file(),'Chromium did not launch';port=pf.read_text().splitlines()[0]
  subprocess.run(['node','tests_dashboard_browser.mjs',port,f'http://127.0.0.1:{server.server_port}/droidcore-account/account',str(photo)],check=True,timeout=90)
 finally:
  browser.terminate();browser.wait(timeout=20);server.shutdown()

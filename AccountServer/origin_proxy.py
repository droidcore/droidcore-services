"""Narrow HTTP bridge for Cloudflare's existing BinDB origin; only scoped DroidCore browser tickets and approved headers."""
import http.client,ipaddress,json,re
from werkzeug.wrappers import Request,Response
PREFIX='/droidcore-account/'
ROUTES={'v1/health':'GET','v1/register':'POST','v1/login':'POST','v1/me':'GET','v1/logout':'POST','v1/store/terms':'GET','v1/store/status':'GET','v1/store/activate':'POST','v1/store/revoke':'POST','v1/profile':('GET','POST'),'v1/account/username':'POST','v1/account/password':'POST','v1/corefind/devices':'GET','v1/corefind/activation':'POST','v1/corefind/enroll':'POST','v1/corefind/command':'POST','v1/corefind/remove':'POST','v1/corefind/poll':'POST','v1/corefind/ack':'POST','v1/corefind/unenroll':'POST','v1/corefind/unlock':'POST','v1/corefind/consume-unlock':'POST','v1/store/keys':'GET','v1/store/keys/revoke':'POST','v1/sessions':'GET','v1/sessions/revoke':'POST','v1/account/activity':'GET','v1/account/export':'GET','v1/account/delete':'POST','v1/chat/enroll':'POST','v1/chat/devices':'GET','v1/chat/remove':'POST','v1/chat/keys':'POST','v1/chat/query':'POST','v1/chat/claim':'POST','v1/chat/find':'POST','v1/chat/block':'POST','v1/chat/send':'POST','v1/chat/sync':'POST','v1/chat/files':'POST','v1/chat/relay':'POST'}
# Encrypted chat photos are the only requests with a larger, non-JSON body.
UPLOAD='v1/chat/files';DOWNLOAD=re.compile(r'^v1/chat/files/[0-9a-f]{32}$');MAX_UPLOAD=12*1024*1024
NATIVE=('v1/chat/enroll','v1/chat/keys','v1/chat/query','v1/chat/claim','v1/chat/find','v1/chat/block','v1/chat/send','v1/chat/sync','v1/chat/relay',UPLOAD)
MAX_BODY=16384;MAX_JSON=65536;MAX_FILE=512*1024*1024
HOSTS={'bindb.online','api.bindb.online'}
BROWSER_COOKIE='__Secure-DroidCoreBrowser'
PART=re.compile(r'^[A-Za-z0-9_][A-Za-z0-9_.+-]{0,180}$')
ALLOWED_RESPONSE_TYPES={'application/json','application/java-archive','application/x-java-archive','application/zip','application/vnd.android.package-archive','application/octet-stream','image/png','image/jpeg','image/webp','image/svg+xml'}
def error(message,status):return Response(json.dumps({'error':message}),status=status,mimetype='application/json',headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff'})
def valid_path(s):return len(s)<=512 and all(PART.fullmatch(x) and x not in ('.','..') for x in s.split('/'))
class DroidCoreOriginProxy:
    def __init__(self,original,port=8766):self.original=original;self.port=port
    def __call__(self,environ,start_response):
        path=environ.get('PATH_INFO','');host=environ.get('HTTP_HOST','').lower().split(':',1)[0]
        if host not in HOSTS or not path.startswith(PREFIX):return self.original(environ,start_response)
        suffix=path[len(PREFIX):];method=environ.get('REQUEST_METHOD','');repo=suffix.startswith('repo/') and valid_path(suffix[5:]);site=suffix in ('account','account/');upload=suffix==UPLOAD;photo=bool(DOWNLOAD.fullmatch(suffix));finish=lambda resp:resp(environ,start_response)
        if environ.get('QUERY_STRING') or (not repo and not site and not photo and suffix not in ROUTES):return finish(error('Not found.',404))
        allowed=('GET','HEAD') if repo or site else 'GET' if photo else ROUTES[suffix];allowed=(allowed,) if isinstance(allowed,str) else allowed
        if method not in allowed:return finish(error('Method not allowed.',405))
        origin=environ.get('HTTP_ORIGIN')
        if method=='POST' and origin and origin!='https://'+host:return finish(error('Cross-origin request rejected.',403))
        req=Request(environ);headers={'Accept':'application/octet-stream, application/json' if repo else 'application/json'}
        # Cloudflare sets this on every request that reaches the BinDB origin.
        try:headers['X-DroidCore-Client-IP']=str(ipaddress.ip_address(req.headers.get('CF-Connecting-IP','')))
        except ValueError:pass
        auth=req.headers.get('Authorization','')
        browser=not repo and not site and req.headers.get('X-DroidCore-Browser')=='1'
        if browser:
            if suffix in ('v1/corefind/enroll','v1/corefind/poll','v1/corefind/ack','v1/corefind/unenroll','v1/corefind/consume-unlock') or suffix in NATIVE or photo:return finish(error('Native device endpoint only.',403))
            if host!='bindb.online' or auth or req.headers.get('Sec-Fetch-Site','same-origin')!='same-origin' or (method=='POST' and origin!='https://'+host):
                return finish(error('Invalid browser request.',403))
            headers['X-DroidCore-Browser']='1'
            cookies=req.cookies.getlist(BROWSER_COOKIE)
            if len(cookies)==1 and re.fullmatch(r'[A-Za-z0-9_-]{43}',cookies[0]):
                headers['Cookie']=BROWSER_COOKIE+'='+cookies[0]
        if repo:
            if auth.startswith('Basic ') and len(auth)<=200:headers['Authorization']=auth
            for name in ('Range','If-None-Match','If-Modified-Since','If-Range'):
                value=req.headers.get(name,'')
                if value and len(value)<=256 and not any(x in value for x in '\r\n'):headers[name]=value
        elif not site and auth.startswith('Bearer ') and len(auth)<=150:headers['Authorization']=auth
        most=MAX_UPLOAD if upload else MAX_BODY
        if req.content_length is not None and req.content_length>most:return finish(error('Request too large.',413))
        if upload and (req.mimetype!='application/octet-stream' or not req.content_length):return finish(error('Encrypted file required.',415))
        if method=='POST' and not upload and suffix not in ('v1/logout','v1/store/revoke') and not req.is_json:return finish(error('JSON required.',415))
        if method=='POST' and req.content_length is None and not environ.get('wsgi.input_terminated'):return finish(error('Content-Length required.',411))
        if req.is_json:headers['Content-Type']='application/json'
        if upload:headers.update({'Content-Type':'application/octet-stream','Content-Length':str(req.content_length)})
        conn=http.client.HTTPConnection('127.0.0.1',self.port,timeout=15);handed=False
        try:
            body=(req.stream if upload else req.stream.read(MAX_BODY+1)) if method=='POST' else None
            if body is not None and not upload and len(body)>MAX_BODY:return finish(error('Request too large.',413))
            conn.request(method,'/'+suffix,body=body,headers=headers);result=conn.getresponse();ctype=result.getheader('Content-Type','').split(';',1)[0].strip().lower()
            if result.status not in (200,201,206,304,400,401,403,404,405,409,413,415,416,429):return finish(error('Account service unavailable.',502))
            common={'Cache-Control':'private, no-store' if repo else 'no-store','X-Content-Type-Options':'nosniff'}
            if site:
                if result.status!=200 or ctype!='text/html':return finish(error('Dashboard unavailable.',502))
                for name in ('Content-Security-Policy','X-Frame-Options','Referrer-Policy','Permissions-Policy','Cross-Origin-Opener-Policy','Cross-Origin-Resource-Policy'):
                    val=result.getheader(name)
                    if not val or len(val)>4096 or any(x in val for x in '\r\n'):return finish(error('Dashboard security headers unavailable.',502))
                    common[name]=val
                if method=='HEAD':
                    size=result.getheader('Content-Length','')
                    if size.isdigit() and int(size)<=MAX_JSON:common['Content-Length']=size
                    return finish(Response(status=200,mimetype='text/html',headers=common))
                payload=result.read(MAX_JSON+1)
                if len(payload)>MAX_JSON:return finish(error('Dashboard too large.',502))
                return finish(Response(payload,status=200,mimetype='text/html',headers=common))
            if repo:
                common['Vary']='Authorization'
                for name in ('Content-Length','Content-Range','Accept-Ranges','ETag','Last-Modified','WWW-Authenticate'):
                    val=result.getheader(name)
                    if val and len(val)<=256 and not any(x in val for x in '\r\n'):common[name]=val
                if result.status==304 or method=='HEAD':return finish(Response(status=result.status,headers=common))
                if ctype not in ALLOWED_RESPONSE_TYPES:return finish(error('Repository service unavailable.',502))
                size=common.get('Content-Length','')
                if not size.isdigit() or int(size)>MAX_FILE:return finish(error('Repository response size invalid.',502))
                length=int(size)
                def stream():
                    remaining=length
                    try:
                        while remaining:
                            chunk=result.read(min(65536,remaining))
                            if not chunk:break
                            remaining-=len(chunk);yield chunk
                    finally:conn.close()
                response=Response(stream(),status=result.status,mimetype=ctype,headers=common,direct_passthrough=False);response.call_on_close(conn.close);handed=True;return finish(response)
            if photo and result.status==200:
                data=result.read(MAX_UPLOAD+1)
                if ctype!='application/octet-stream' or len(data)>MAX_UPLOAD:return finish(error('Account service unavailable.',502))
                return finish(Response(data,status=200,mimetype=ctype,headers=common))
            if ctype!='application/json':return finish(error('Account service unavailable.',502))
            if browser:
                common['Vary']='Cookie'
                if suffix in ('v1/register','v1/login','v1/logout') and result.status==200:
                    cookie=result.getheader('Set-Cookie','')
                    if not re.fullmatch(r'__Secure-DroidCoreBrowser=(?:[A-Za-z0-9_-]{43}|); Expires=[A-Za-z0-9 ,:-]+ GMT; Max-Age=(?:604800|0); Secure; HttpOnly; Path=/droidcore-account/v1/; SameSite=Strict',cookie):
                        return finish(error('Browser session unavailable.',502))
                    common['Set-Cookie']=cookie
            payload=result.read(MAX_JSON+1)
            if len(payload)>MAX_JSON:return finish(error('Account service unavailable.',502))
            return finish(Response(payload,status=result.status,mimetype='application/json',headers=common))
        except (OSError,http.client.HTTPException,ValueError):return finish(error('Account service unavailable.',502))
        finally:
            if not handed:conn.close()

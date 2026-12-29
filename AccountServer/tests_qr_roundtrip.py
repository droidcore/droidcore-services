"""Decode the actual account API's QR matrix with Android's ZXing luminance/reader path."""
import os,subprocess,tempfile
from pathlib import Path
from app import create_app
pw='disposable-test-password'
jar=os.environ.get('ZXING_JAR')
if not jar:jar=str(next((Path.home()/'.gradle/caches/modules-2/files-2.1/com.google.zxing/core/3.5.3').glob('*/*.jar')))
java=r'''
import java.nio.file.*;
import java.util.*;
import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.*;
class QrRoundtrip {
 public static void main(String[] args) throws Exception {
  List<String> rows=Files.readAllLines(Path.of(args[0]));
  int size=rows.size(), n=size*8;
  byte[] pixels=new byte[n*n];
  for(int y=0;y<n;y++) for(int x=0;x<n;x++)pixels[y*n+x]=(byte)(rows.get(y/8).charAt(x/8)=='1'?0:255);
  String got=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new PlanarYUVLuminanceSource(pixels,n,n,0,0,n,n,false)))).getText();
  if(!got.equals(Files.readString(Path.of(args[1]))))throw new AssertionError("QR contents changed");
 }
}
'''
with tempfile.TemporaryDirectory() as d:
 d=Path(d);app=create_app(d/'db');c=app.test_client()
 h={'X-DroidCore-Browser':'1'}
 assert c.post('/v1/register',headers=h,json={'username':'qr_fixture','password':pw}).status_code==200
 cookie=c.get_cookie('__Secure-DroidCoreBrowser',path='/droidcore-account/v1/')
 c.set_cookie('__Secure-DroidCoreBrowser',cookie.value,path='/v1/')
 (d/'QrRoundtrip.java').write_text(java)
 for i in range(3):
  r=c.post('/v1/corefind/activation',json={'password':pw},headers=h)
  assert r.status_code==200
  result=r.json;rows=result['qr_rows'];assert len(rows)>=29 and len(set(map(len,rows)))==1
  (d/'matrix.txt').write_text('\n'.join(rows));(d/'expected.txt').write_text(result['activation_ticket'])
  subprocess.run(['java','-cp',jar,str(d/'QrRoundtrip.java'),str(d/'matrix.txt'),str(d/'expected.txt')],check=True)
 native=app.test_client()
 login=native.post('/v1/login',json={'username':'qr_fixture','password':pw});assert login.status_code==200
 auth={'Authorization':'Bearer '+login.json['token']}
 enroll=native.post('/v1/corefind/enroll',headers=auth,json=dict(model='Fixture',product_name='fixture',product_id='test',manufacturer='Fixture',sdk=34,admin=False,password=pw,consent=True,activation_ticket=result['activation_ticket']))
 assert enroll.status_code==200,enroll.json
 device=enroll.json
 for i in range(3):
  r=c.post('/v1/corefind/unlock',headers=h,json={'password':pw,'device_id':device['device_id'],'accept_risk':True})
  assert r.status_code==200
  result=r.json;rows=result['qr_rows']
  (d/'matrix.txt').write_text('\n'.join(rows));(d/'expected.txt').write_text(result['unlock_token'])
  subprocess.run(['java','-cp',jar,str(d/'QrRoundtrip.java'),str(d/'matrix.txt'),str(d/'expected.txt')],check=True)
  token=result['unlock_token']
  payload={'unlock_token':token,'password':pw,'action':'remove_immutables'}
  dev={'Authorization':'Bearer '+device['device_token']}
  assert native.post('/v1/corefind/consume-unlock',headers=dev,json=payload).status_code==200
  assert native.post('/v1/corefind/consume-unlock',headers=dev,json=payload).status_code==403
 print('PASS: 3 enrollment and 3 unlock QR codes decoded exactly; unlock replay rejected')

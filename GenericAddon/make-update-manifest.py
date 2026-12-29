"""Create the signed-update manifest from an independently checked public release APK."""
import argparse,hashlib,json,re,subprocess
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--apk',type=Path,required=True);p.add_argument('--version',required=True);p.add_argument('--aapt',required=True);p.add_argument('--apksigner',required=True);p.add_argument('--out',type=Path,required=True);a=p.parse_args()
assert re.fullmatch(r'(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]{0,5})',a.version)
assert a.apk.name=='DroidCoreServices-v'+a.version+'.apk'
info=subprocess.check_output([a.aapt,'dump','badging',str(a.apk)],text=True)
m=re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",info,re.M);assert m and m[1]=='online.bindb.droidcore.dcs' and m[3]==a.version and 0<int(m[2])<=2147483647
cert=subprocess.check_output([a.apksigner,'verify','--print-certs',str(a.apk)],text=True,stderr=subprocess.DEVNULL)
assert re.findall(r'certificate SHA-256 digest: ([0-9a-f]{64})',cert)==['d3de2bef394be249c6ec67a48976adf2d937a8412953e4ade6de0638972d2b98']
b=a.apk.read_bytes();assert 0<len(b)<=20*1024*1024
manifest={'schema':1,'package':m[1],'versionCode':int(m[2]),'version':a.version,'apk':a.apk.name,'size':len(b),'sha256':hashlib.sha256(b).hexdigest()}
(a.out/'dcs-update.json').write_text(json.dumps(manifest,sort_keys=True,separators=(',',':'))+'\n')
print('Verified APK identity and digest; prepared public update manifest.')

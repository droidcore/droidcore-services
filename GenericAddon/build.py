"""Package original generic release candidates; no device serials or firmware images."""
import argparse,hashlib,re,stat,zipfile
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--version',required=True);p.add_argument('--dcs',required=True,type=Path);p.add_argument('--out',required=True,type=Path);p.add_argument('--previous',type=Path,action='append',default=[]);p.add_argument('--previous-quik',type=Path,action='append',default=[]);a=p.parse_args()
root=Path(__file__).resolve().parent
gradle=(root.parent/'DCS/app/build.gradle').read_text()
code=re.search(r'versionCode\s+(\d+)',gradle)[1]
assert re.search(r"versionName\s+'([^']+)'",gradle)[1]==a.version,'DCS versionName does not match this package'
apps={'DroidCoreServices':a.dcs.read_bytes()}
repos=(root/'src/additional_repos.json').read_bytes()
def sums(files):return ''.join(f'{hashlib.sha256(data).hexdigest()}  {name}\n' for name,data in files.items()).encode()
def hashes(earlier,current=None):
 found=sorted({hashlib.sha256(f.read_bytes()).hexdigest() for f in earlier}-({hashlib.sha256(current.read_bytes()).hexdigest()} if current else set()));return ' '.join(found)
def write(z,name,data,executable=False):
 info=zipfile.ZipInfo(name);info.create_system=3;info.external_attr=(stat.S_IFREG|(0o755 if executable else 0o644))<<16;info.compress_type=zipfile.ZIP_DEFLATED;z.writestr(info,data)
base='DroidCore-Lineage17.1-24-generic'
for mode in ('preflight','install','remove'):
 path=a.out/f'{base}-{mode}-v{a.version}-unsigned.zip'
 with zipfile.ZipFile(path,'w') as z:
  updater=(root/'src/update-binary').read_text().replace('@VERSION@',a.version).replace('@MODE@',mode)
  shell=(root/'src/install.sh').read_text().replace('@VERSION@',a.version).replace('@BUILD_CHANNEL@','release').replace("APPROVED_PREVIOUS_DCS=''","APPROVED_PREVIOUS_DCS='"+hashes(a.previous,a.dcs)+"'")
  shell=shell.replace("APPROVED_PREVIOUS_QUIK=''","APPROVED_PREVIOUS_QUIK='"+hashes(a.previous_quik)+"'")
  assert '@VERSION@' not in shell and '@BUILD_CHANNEL@' not in shell and 'DEVICE_HASHES' not in shell
  write(z,'META-INF/com/google/android/update-binary',updater.encode(),True)
  write(z,'META-INF/com/google/android/updater-script',b'# Installer logic is in the architecture-independent update-binary.\n')
  write(z,'payload/install.sh',shell.encode(),True)
  payload={**{name+'.apk':data for name,data in apps.items()},'additional_repos.json':repos}
  write(z,'payload/SHA256SUMS',sums(payload))
  for name,data in payload.items():write(z,'payload/'+name,data)
  write(z,'README.txt',(root/'README.md').read_bytes())
 # No pre-device metadata or device matching: installer detects hardware at runtime.
 with zipfile.ZipFile(path) as z:assert z.testzip() is None
payload={**{f'system/app/{name}/{name}.apk':data for name,data in apps.items()},'system/etc/fdroid/additional_repos.json':repos}
def explain(z,name,hint):
 write(z,'META-INF/com/google/android/update-binary',(root/'src/explain-binary').read_text().replace('@NAME@',name).replace('@HINT@',hint).encode(),True)
 write(z,'META-INF/com/google/android/updater-script',b'#MAGISK\n')
with zipfile.ZipFile(a.out/f'{base}-v{a.version}-magisk-module.zip','w') as z:
 explain(z,'DroidCore module for Magisk','Install it in the Magisk app, on a phone that already has Magisk.')
 write(z,'module.prop',f'id=droidcore_generic\nname=DroidCore Generic (systemless)\nversion={a.version}\nversionCode={code}\nauthor=DroidCore Project\ndescription=Fresh release for existing Magisk on LineageOS 17.1-24; no firmware writes.\n'.encode())
 write(z,'customize.sh',(root/'src/module-customize.sh').read_bytes(),True)
 write(z,'SHA256SUMS',sums(payload))
 for name,data in payload.items():write(z,name,data)
with zipfile.ZipFile(a.out/f'{base}-v{a.version}-rom-builders-only.zip','w') as z:
 explain(z,'DroidCore files for ROM builders','It is for people who build their own ROM.')
 bp=[]
 for name,data in apps.items():
  write(z,name+'.apk',data)
  bp.append('android_app_import {\n    name: "'+name+'",\n    apk: "'+name+'.apk",\n    presigned: true,\n    dex_preopt: { enabled: false },\n}\n')
 write(z,'additional_repos.json',repos)
 bp.append('prebuilt_etc {\n    name: "droidcore_fdroid_repos",\n    src: "additional_repos.json",\n    filename: "additional_repos.json",\n    sub_dir: "fdroid",\n}\n')
 write(z,'Android.bp','\n'.join(bp).encode())
 write(z,'droidcore.mk',b'PRODUCT_PACKAGES += DroidCoreServices droidcore_fdroid_repos\n')
 write(z,'README.md',(root/'README.md').read_bytes())
print('Packaged generic recovery, removal, existing-Magisk and ROM integration variants.')

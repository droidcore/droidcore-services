"""Build scoped onclite recovery packages using the user's compatible ROM Edify updater."""
import argparse, hashlib, json, re, stat, zipfile
from pathlib import Path
root=Path(__file__).resolve().parent;base=root.parent
p=argparse.ArgumentParser();p.add_argument('--channel',choices=['pdb','release'],required=True);p.add_argument('--dev-file',type=Path);p.add_argument('--upgrade-from',type=Path);p.add_argument('--rom',required=True,type=Path);p.add_argument('--dcs',required=True,type=Path);p.add_argument('--quik',required=True,type=Path);p.add_argument('--output',type=Path,default=root/'dist');p.add_argument('--version',default='0.4.1');p.add_argument('--revision',default='r1');args=p.parse_args()
if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+',args.version):p.error('Invalid version')
if not re.fullmatch(r'r[0-9]+',args.revision):p.error('Invalid revision')
ids=[]
if args.channel=='pdb':
 if not args.dev_file or not args.dev_file.is_file():p.error('PDB requires dev.txt')
 for lineno,line in enumerate(args.dev_file.read_text().splitlines(),1):
  value=line.split('#',1)[0].strip()
  if not value:continue
  if not re.fullmatch(r'[A-Za-z0-9._-]{3,64}',value):p.error(f'Invalid device ID at line {lineno}')
  if value not in ids:ids.append(value)
 if not ids or len(ids)>100:p.error('PDB requires 1–100 approved device IDs')
else:
 if args.dev_file:p.error('Release builds must not include dev.txt')
digests=' '.join(hashlib.sha256(value.encode('ascii')).hexdigest() for value in ids)
previous=hashlib.sha256(args.upgrade_from.read_bytes()).hexdigest() if args.upgrade_from else ''
with zipfile.ZipFile(args.rom) as z: updater=z.read('META-INF/com/google/android/update-binary')
if not updater.startswith(b'\x7fELF') or int.from_bytes(updater[18:20],'little')!=183:p.error('Expected an ARM64 onclite Edify updater')
a=args.dcs.read_bytes();b=args.quik.read_bytes();sha=(hashlib.sha256(a).hexdigest()+'  DroidCoreServices.apk\n'+hashlib.sha256(b).hexdigest()+'  DroidCoreQuikMenu.apk\n').encode()
s=(root/'src/install.sh').read_text();s=s.replace('@BUILD_CHANNEL@',args.channel).replace('@DEVICE_HASHES@',digests).replace('@PREVIOUS_DCS_HASH@',previous).replace('@VERSION@',args.version);s=s.replace('ui() {','ui() { if [ "$OUT" = edify ]; then printf "result=%s\\n" "$*" > "$WORK/result.prop"; printf "%s\\n" "$*"; return; fi;')
logo=(base/'Branding/DroidCore-recovery-logo-small.txt').read_text();args.output.mkdir(parents=True,exist_ok=True)
for mode in ('preflight','install'):
 target='/tmp/droidcore-native-v'+args.version.replace('.','')+'-'+args.channel
 banner='\n'.join('ui_print('+json.dumps(line)+');' for line in logo.splitlines())+'\n' if mode=='install' else ''
 title='Personal Testing Installer (PDB)' if args.channel=='pdb' else 'Release Installer'
 if mode=='preflight': title=title+' (Preflight)'
 # Show values from the actual recovery and this explicitly selected private device.
 # The independently hashed serial check in install.sh remains mandatory.
 device_check=''
 if args.channel=='pdb':
  actual='ifelse(getprop("ro.boot.serialno") == "", getprop("ro.serialno"), getprop("ro.boot.serialno"))'
  allowed=' || '.join(f'({actual} == {json.dumps(value)})' for value in ids)
  required=json.dumps(ids[0] if len(ids)==1 else f'one of {len(ids)} IDs in dev.txt')
  device_check=f'''ui_print("checking device signature (invoked by PRIVATE_BETA = 1)");
ui_print("deviceId = ", {actual});
ui_print("requiredId = ", {required});
ifelse({allowed}, ui_print("Device Signature matches."), abort("ERROR: deviceId did not match requiredId. {{Errno.2}}"));
'''
 edify=banner+f'''ui_print("DroidCoreServices v{args.version}");
ui_print("{title}");
{device_check}assert(package_extract_dir("payload", "{target}"));
ifelse(run_program("/sbin/sh", "{target}/install.sh", "edify", "{target}", "{mode}") == "0",
  (ui_print(file_getprop("{target}/result.prop", "result")); ui_print("DroidCore {mode} completed successfully.")),
  (ui_print(file_getprop("{target}/result.prop", "result")); abort("DroidCore {mode} failed. Read the preceding message.")));
'''
 dest=args.output/f'DroidCore-Lineage18-24-onclite-{mode}-{args.version}-{args.channel}-{args.revision}-unsigned.zip'
 with zipfile.ZipFile(dest,'w',zipfile.ZIP_DEFLATED) as z:
  zi=zipfile.ZipInfo('META-INF/com/google/android/update-binary');zi.external_attr=(stat.S_IFREG|0o755)<<16;zi.compress_type=zipfile.ZIP_DEFLATED;z.writestr(zi,updater)
  z.writestr('META-INF/com/google/android/updater-script',edify);z.writestr('META-INF/com/android/metadata','ota-type=BLOCK\npre-device=onclite,onc\n');z.writestr('payload/install.sh',s);z.writestr('payload/DroidCoreServices.apk',a);z.writestr('payload/DroidCoreQuikMenu.apk',b);z.writestr('payload/SHA256SUMS',sha);z.writestr('DroidCore-logo.txt',logo);z.writestr('NOTICE.txt',"Modified from Google's Android robot artwork, CC BY 3.0. Android is a trademark of Google LLC.\nSee https://developer.android.com/distribute/marketing-tools/brand-guidelines for required attribution and branding conditions.\n");z.writestr('payload/result.prop','result=Compatibility script did not start.\n')
 with zipfile.ZipFile(dest) as z:assert z.testzip() is None and z.read('META-INF/com/google/android/update-binary')==updater
 print(dest.name)

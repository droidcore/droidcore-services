"""Simulate recovery partition discovery and installation without touching real devices."""
import hashlib,os,subprocess,tempfile,zipfile
from pathlib import Path
src=(Path(__file__).resolve().parents[1]/'src/install.sh').read_text().replace('@VERSION@','0.1.0').replace('@BUILD_CHANNEL@','release')
count=0
def superblock(fs,shared,old_verity):
 b=bytearray(8192+4096)
 if fs=='erofs':b[1024:1028]=bytes.fromhex('e2e1f5e0')
 else:
  b[1028:1032]=(2).to_bytes(4,'little');b[1048]=2;b[1080:1082]=b'\x53\xef';b[1125]=0x40 if shared else 0x04
 if old_verity:b[8192:8196]=bytes.fromhex('01b001b0')
 return bytes(b)
def run_case(label,*,repo_list=None,repo_fail=False,slot='',dynamic=False,fs='ext4',ro='0',merge='none',flags=1,lock='0',version='24.0-test',sdk='37',mode='preflight',expected=True,other_slot=False,ambiguous=False,existing=False,stage_fail=False,short='',no_vbmeta=False,missing_mapper=False,matching=False,extra=False,remove_fail=False,one=False,prior=False,bootctl=True,pending=None,shared=False,old_phone=False,old_verity=False,mounted=None,setrw=True):
 global count
 with tempfile.TemporaryDirectory(prefix='dc-generic-test-') as td:
  r=Path(td);bin=r/'bin';bin.mkdir();dev=r/'dev/block';by=dev/'by-name';mp=dev/'mapper';bd=dev/'bootdevice/by-name'
  for d in (by,mp,bd):d.mkdir(parents=True)
  work=r/'work';work.mkdir();system=work/'system';app=system/'app';app.mkdir(parents=True)
  (system/'build.prop').write_text(f'ro.lineage.version={version}\nro.build.version.sdk={sdk}\n')
  (work/'DroidCoreServices.apk').write_bytes(b'DroidCoreServices-fixture');(work/'additional_repos.json').write_text('[]\n');etc=system/'etc';etc.mkdir();repos=etc/'fdroid/additional_repos.json'
  if repo_list is not None:repos.parent.mkdir();repos.write_text(repo_list)
  (work/'SHA256SUMS').write_text(''.join(f'{hashlib.sha256(f.read_bytes()).hexdigest()}  {f.name}\n' for f in (work/'DroidCoreServices.apk',work/'additional_repos.json')))
  actual=('_b' if slot=='_a' else '_a') if other_slot else (slot or ('_'+short if short else ''))
  if not missing_mapper:(mp if dynamic else by).joinpath('system'+actual).write_bytes(superblock(fs,shared,old_verity))
  if dynamic:(by/'super').write_bytes(b'superfixture')
  if ambiguous:(bd/('system'+actual)).write_bytes(b'other')
  if not no_vbmeta:
   h=bytearray(124);h[:4]=b'AVB0';h[123]=flags;(by/('vbmeta'+actual)).write_bytes(h)
  if existing:
   d=app/'DroidCoreServices';d.mkdir();(d/'DroidCoreServices.apk').write_bytes(b'foreign-build')
  if matching:
   for name in ('DroidCoreServices','DroidCoreQuikMenu'):
    if one and name=='DroidCoreQuikMenu':continue
    d=app/name;d.mkdir();(d/(name+'.apk')).write_bytes((name+('-prior' if prior or name=='DroidCoreQuikMenu' else '-fixture')).encode())
   if extra:(app/'DroidCoreServices'/'do-not-delete.txt').write_text('additional file')
  mounts=r/'mounts';mounts.write_text(f'{(mp if dynamic else by)}/system{actual} /system_root ext4 {mounted},relatime 0 0\n' if mounted else '')
  if pending is not None:
   (by/'metadata').write_bytes(b'metadata');(work/'metadata/ota').mkdir(parents=True);(work/'metadata/ota/state').write_bytes(pending)
  log=r/'mount-log'
  props={'ro.product.device':'fixture','ro.boot.flash.locked':lock,'ro.boot.verifiedbootstate':'orange','ro.boot.slot_suffix':slot,'ro.boot.slot':short,'ro.boot.dynamic_partitions':'true' if dynamic else 'false','ro.virtual_ab.enabled':'true' if dynamic and slot else 'false'}
  if old_phone:props['ro.boot.flash.locked']=props['ro.boot.verifiedbootstate']=''
  def shim(n,body):
   f=bin/n;f.write_text('#!/bin/sh\n'+body+'\n');f.chmod(0o755)
  cases='\n'.join(f'{k}) printf "%s\\n" "{v}";;' for k,v in props.items())
  shim('getprop','case "$1" in\n'+cases+'\nesac')
  shim('id','echo 0');shim('blkid','echo unexpected blkid >&2; exit 1');shim('blockdev',f'case "$1" in --getro) echo {ro};; --setrw) exit {0 if setrw else 1};; esac')
  if bootctl:shim('bootctl',f'case "$1" in get-current-slot) echo {"1" if (slot or "_"+short)=="_b" else "0"};; get-snapshot-merge-status) echo {merge};; *) exit 1;; esac')
  shim('mount',f'printf "%s\\n" "$*" >> "{log}"');shim('umount','case "$1" in */metadata) rm -r "$1/ota";; esac');shim('chown','exit 0')
  shim('chcon','case "$*" in *DroidCoreServices.apk*) exit 1;; esac' if stage_fail else 'case "$*" in *additional_repos.json*) exit 1;; esac' if repo_fail else 'exit 0')
  if remove_fail:shim('mv','case "$1" in */DroidCoreQuikMenu) exit 1;; *) exec /usr/bin/mv "$@";; esac')
  script=r/'installer.sh'
  # Only test harness substitutes paths and regular fixture files for block nodes.
  test_src=src
  if prior or matching:
   for field,name in [('APPROVED_PREVIOUS_DCS','DroidCoreServices'),('APPROVED_PREVIOUS_QUIK','DroidCoreQuikMenu')]:
    test_src=test_src.replace(field+"=''",field+"='0000 "+hashlib.sha256((name+'-prior').encode()).hexdigest()+"'")
  script.write_text(test_src.replace('/dev/block',str(dev)).replace('/proc/mounts',str(mounts)).replace('/proc/cmdline',str(r/'cmdline')).replace('/proc/bootconfig',str(r/'bootconfig')).replace('[ -b ','[ -f '))
  env={**os.environ,'PATH':str(bin)+':'+os.environ['PATH']}
  before={str(f.relative_to(app)):f.read_bytes() for f in app.rglob('*') if f.is_file()}
  result=subprocess.run(['sh',str(script),'1',str(work),mode],env=env,capture_output=True,text=True,timeout=10)
  ok=result.returncode==0
  assert ok==expected,(label,result.returncode,result.stdout,result.stderr)
  after={str(f.relative_to(app)):f.read_bytes() for f in app.rglob('*') if f.is_file()}
  if mode=='preflight' or not expected:assert after==before,(label,after,before)
  elif mode=='remove':assert not after,(label,after)
  else:assert set(after)=={'DroidCoreServices/DroidCoreServices.apk'}
  listed=repos.read_text() if repos.exists() else None
  if mode=='preflight' or not expected:assert listed==repo_list,(label,listed)
  elif mode=='remove':assert listed==(None if repo_list=='[]\n' else repo_list),(label,listed)
  else:assert listed==(repo_list or '[]\n'),(label,listed)
  assert (etc/'fdroid').exists()==(listed is not None),label
  if mode=='preflight':assert not log.exists() or 'remount,rw' not in log.read_text() and ' rw' not in log.read_text()
  assert not any(p.name.startswith('.') for p in app.iterdir())
  print('PASS',label);count+=1
run_case('legacy ext4 preflight')
run_case('static A/B slot A',slot='_a')
run_case('static A/B slot B',slot='_b')
run_case('dynamic A/B slot A',slot='_a',dynamic=True)
run_case('dynamic A/B slot B',slot='_b',dynamic=True)
run_case('dynamic non-A/B',dynamic=True)
run_case('slot property fallback',short='b')
run_case('wrong slot cannot fall back',slot='_a',other_slot=True,expected=False)
run_case('conflicting slot properties',slot='_a',short='b',expected=False)
run_case('ambiguous system aliases',ambiguous=True,expected=False)
run_case('unmapped dynamic partition',dynamic=True,missing_mapper=True,expected=False)
run_case('snapshot merging blocked',slot='_a',dynamic=True,merge='merging',expected=False)
run_case('unknown snapshot state blocked',slot='_a',dynamic=True,merge='unknown',expected=False)
run_case('EROFS blocked',fs='erofs',expected=False)
run_case('read-only static partition blocked',ro='1',expected=False)
run_case('read-only logical mapping installs',ro='1',dynamic=True,mode='install')
run_case('read-only logical mapping that stays read-only',ro='1',dynamic=True,mode='install',setrw=False,expected=False)
run_case('shared blocks blocked',shared=True,expected=False)
run_case('already mounted read-only installs',mounted='ro',mode='install')
run_case('already mounted writable installs',mounted='rw',mode='install')
run_case('no bootctl, no update pending',slot='_a',dynamic=True,bootctl=False,pending=b'\x22\x01a',mode='install')
run_case('no bootctl, empty update state',slot='_b',dynamic=True,bootctl=False,pending=b'')
run_case('no bootctl, update pending blocked',slot='_a',dynamic=True,bootctl=False,pending=b'\x08\x03',expected=False)
run_case('no bootctl, unknown update state blocked',slot='_a',dynamic=True,bootctl=False,expected=False)
run_case('verified hashtree blocked',flags=0,expected=False)
run_case('locked bootloader blocked',lock='1',expected=False)
run_case('older phone without vbmeta',no_vbmeta=True,old_phone=True,version='17.1-test',sdk='29',mode='install')
run_case('older phone with dm-verity blocked',no_vbmeta=True,old_phone=True,old_verity=True,expected=False)
run_case('dynamic without vbmeta blocked',no_vbmeta=True,dynamic=True,expected=False)
run_case('vbmeta but no bootloader state blocked',old_phone=True,expected=False)
run_case('verification disabled flag',flags=2)
run_case('wrong ROM blocked',version='26.0-test',expected=False)
run_case('missing SDK blocked',sdk='',expected=False)
run_case('foreign signing/build conflict blocked',existing=True,expected=False)
run_case('generic direct install stages two apps',mode='install')
run_case('dynamic direct install stages two apps',mode='install',slot='_b',dynamic=True)
run_case('failed second stage rolls back all new files',mode='install',stage_fail=True,expected=False)
run_case('upgrade from an earlier public version',mode='install',matching=True,prior=True)
run_case('failed upgrade restores the earlier version',mode='install',matching=True,prior=True,stage_fail=True,expected=False)
run_case('Lineage 17.0 blocked',version='17.0-test',sdk='29',expected=False)
for v,sdk in [('17.1-20210131-NIGHTLY-onclite','29'),('18.1','30'),('19.1','32'),('20.0','33'),('21.0','34'),('22.0','35'),('23.0','36'),('24.0','37')]:run_case('Lineage '+v,version=v,sdk=sdk)
run_case('remove matching public packages',mode='remove',matching=True)
run_case('remove exact signed prior system packages',mode='remove',matching=True,prior=True)
run_case('remove only already-present matching DCS',mode='remove',matching=True,one=True)
run_case('remove when both already absent',mode='remove')
run_case('removal rejects unknown build',mode='remove',existing=True,expected=False)
run_case('removal refuses additional files',mode='remove',matching=True,extra=True,expected=False)
run_case('second removal move fails and restores first',mode='remove',matching=True,remove_fail=True,expected=False)
run_case('remove A/B dynamic ext4 matching',mode='remove',matching=True,slot='_a',dynamic=True)
run_case('removal refuses EROFS',mode='remove',matching=True,fs='erofs',expected=False)
run_case('install keeps the phone\'s own repository list',mode='install',repo_list='[1]\n')
run_case('install again keeps the repository list',mode='install',matching=True,repo_list='[]\n')
run_case('failed repository list rolls everything back',mode='install',matching=True,prior=True,repo_fail=True,expected=False)
run_case('upgrade removes the old QuikMenu',mode='install',matching=True,prior=True)
run_case('remove takes the repository list away',mode='remove',matching=True,repo_list='[]\n')
run_case('remove keeps the phone\'s own repository list',mode='remove',matching=True,repo_list='[1]\n')
print(count,'isolated installer simulations passed (not hardware tests).')
# Recovery's message channel can be any number: TWRP on a Redmi 7 used 26. Android's shell rejects two digits
# after ">&", but the shell running this test may not, so the source is checked as well as the behavior.
source=Path(__file__).resolve().parents[1]/'src'
for name in('install.sh','update-binary'):assert '>&"$' not in (source/name).read_text(),name
with tempfile.TemporaryDirectory() as folder:
  script=Path(folder)/'update-binary';script.write_text((source/'update-binary').read_text().split('command -v unzip')[0])
  reader,writer=os.pipe();os.dup2(writer,26);os.close(writer)
  result=subprocess.run(['sh',str(script),'3','26','none.zip'],pass_fds=(26,),capture_output=True,text=True,timeout=10);os.close(26)
  with os.fdopen(reader) as channel:text=channel.read()
  assert result.returncode==0 and text.startswith('ui_print DroidCore Services') and not result.stderr,(result,text)
print('PASS two-digit message channel')

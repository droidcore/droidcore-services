"""Export only files referenced by a trusted signed F-Droid v2 catalog."""
import argparse,hashlib,json,re,shutil,subprocess,tempfile,zipfile
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--repo',type=Path,required=True);p.add_argument('--output-root',type=Path,required=True);p.add_argument('--view',required=True);p.add_argument('--fingerprint',required=True);p.add_argument('--repo-url',required=True);p.add_argument('--allow-app',action='append',required=True);a=p.parse_args()
if not re.fullmatch(r'[a-z0-9][a-z0-9_-]{0,47}',a.view):p.error('Invalid view name')
root=a.repo.resolve();output=a.output_root.resolve()/a.view
if output.exists():p.error('Choose a new immutable view; do not overwrite an existing one')
normalized=lambda s:s.replace(':','').replace(' ','').upper()
expected=normalized(a.fingerprint)
if not re.fullmatch(r'[0-9A-F]{64}',expected):p.error('Expected SHA-256 certificate fingerprint required')
entryjar=root/'entry.jar'
if entryjar.is_symlink() or not entryjar.is_file():p.error('Missing entry.jar')
verify=subprocess.run(['jarsigner','-verify',str(entryjar)],capture_output=True,text=True,check=True)
if 'jar verified' not in verify.stdout.lower() or 'unsigned' in verify.stdout.lower():p.error('Index JAR was not verifiably signed')
cert=subprocess.check_output(['keytool','-printcert','-jarfile',str(entryjar)],text=True)
fps=re.findall(r'SHA256:\s*([0-9A-Fa-f:]+)',cert)
if len(fps)!=1 or normalized(fps[0])!=expected:p.error('Repo signer fingerprint mismatch')
with zipfile.ZipFile(entryjar) as z: entry=json.loads(z.read('entry.json'))
files={'entry.jar'}
def copy_record(f):
 name=f.get('name');sha=f.get('sha256');size=f.get('size')
 if not isinstance(name,str) or not name.startswith('/') or not isinstance(sha,str) or not re.fullmatch(r'[0-9a-f]{64}',sha):p.error('Invalid index file record')
 relative=name[1:];parts=relative.split('/')
 if any(not re.fullmatch(r'[A-Za-z0-9_][A-Za-z0-9_.+-]{0,180}',part) for part in parts):p.error('Unsafe index path')
 candidate=root
 for part in parts:
  candidate=candidate/part
  if candidate.is_symlink():p.error('Symlinks not allowed')
 if not candidate.is_file() or candidate.stat().st_size!=size:p.error('Missing file or size mismatch: '+relative)
 h=hashlib.sha256()
 with candidate.open('rb') as stream:
  for chunk in iter(lambda:stream.read(1024*1024),b''):h.update(chunk)
 if h.hexdigest()!=sha:p.error('Hash mismatch: '+relative)
 files.add(relative);return candidate
index=json.loads(copy_record(entry['index']).read_text())
if index['repo']['address'].rstrip('/')!=a.repo_url.rstrip('/'):p.error('Catalog URL mismatch')
if index['repo'].get('mirrors'):p.error('Private views cannot advertise public mirrors')
if set(index['packages'])!=set(a.allow_app):p.error('Catalog application IDs differ from the explicit allowlist')
def visit(obj):
 if isinstance(obj,dict):
  if {'name','sha256','size'}<=obj.keys() and isinstance(obj.get('name'),str) and obj['name'].startswith('/'):copy_record(obj)
  for value in obj.values():visit(value)
 elif isinstance(obj,list):
  for value in obj:visit(value)
visit(index)
# Diffs are intentionally omitted from an access-specific catalog. Full index remains authoritative.
# Build a new view with clean history/entry if clients require diff support, never share a broader view's diffs.
if entry.get('diffs'):p.error('Build the signed catalog with a fresh view history (no diffs) to avoid disclosure of older catalog metadata')
a.output_root.mkdir(parents=True,exist_ok=True)
with tempfile.TemporaryDirectory(dir=a.output_root) as tmp:
 staging=Path(tmp)/'view';(staging/'repo').mkdir(parents=True)
 for name in sorted(files):
  dest=staging/'repo'/name;dest.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(root/name,dest)
  dest.chmod(0o644)
 (staging/'public-files.json').write_text(json.dumps(sorted(files)))
 staging.rename(output)
print('Published immutable view',a.view,'with',len(files),'signed/public files. No signing key copied.')

"""Local-only administration for signed catalog view grants. No remote admin route."""
import argparse,sqlite3,re,json
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('--db',type=Path,required=True);p.add_argument('--repo-root',type=Path,required=True);p.add_argument('action',choices=['grant','deny']);p.add_argument('username');p.add_argument('view',nargs='?');a=p.parse_args()
if a.action=='grant':
 if not a.view or not re.fullmatch(r'[a-z0-9][a-z0-9_-]{0,47}',a.view):p.error('Invalid catalog view')
 root=a.repo_root.resolve();folder=root/a.view
 if folder.is_symlink() or not (folder/'repo/entry.jar').is_file() or not (folder/'public-files.json').is_file():p.error('Signed view is not published')
 view=a.view
else:
 if a.view:p.error('Do not supply a view when denying access')
 view=''
with sqlite3.connect(a.db) as db:
 row=db.execute('SELECT id FROM accounts WHERE username=? COLLATE NOCASE',(a.username,)).fetchone()
 if not row:p.error('Unknown account')
 db.execute('INSERT OR REPLACE INTO store_grants VALUES (?,?)',(row[0],view))
print('Catalog grant updated. Revoked or changed access takes effect on the next download.')

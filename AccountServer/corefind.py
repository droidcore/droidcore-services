"""Opt-in account-owned remote ring/lock. No location, IMEI, root or wipe capability."""
import hashlib,re,secrets,sqlite3,time,unicodedata,uuid
import qrcode
from flask import request,jsonify
from werkzeug.security import check_password_hash
from privacy import record
IDENT=re.compile(r'^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
DEVICE_TOKEN=re.compile(r'^dc_device_[A-Za-z0-9_-]{43}$')
COMMAND_TTL=600
ACTIVATION_TTL=600
ACTIVATION_TOKEN=re.compile(r'^dc_activate_[A-Za-z0-9_-]{43}$')
def ticket_qr_rows(ticket):
 qr=qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M,border=4,box_size=1)
 qr.add_data(ticket);qr.make(fit=True)
 return [''.join('1' if x else '0' for x in row) for row in qr.get_matrix()]
def init_corefind(app,dbfile,conn,authenticate,take):
 with sqlite3.connect(dbfile) as db:
  db.execute('PRAGMA foreign_keys=ON')
  db.executescript('''
  CREATE TABLE IF NOT EXISTS corefind_devices (
   id TEXT PRIMARY KEY,account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
   digest TEXT NOT NULL UNIQUE, model TEXT NOT NULL,product_name TEXT NOT NULL,product_id TEXT NOT NULL,
   manufacturer TEXT NOT NULL,sdk INTEGER NOT NULL,
   admin INTEGER NOT NULL,created INTEGER NOT NULL,last_seen INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS corefind_owner ON corefind_devices(account_id);
  CREATE TABLE IF NOT EXISTS corefind_commands (
   id TEXT PRIMARY KEY,device_id TEXT NOT NULL REFERENCES corefind_devices(id) ON DELETE CASCADE,
   action TEXT NOT NULL CHECK(action IN ('ring','lock')),state TEXT NOT NULL CHECK(state IN ('queued','delivered','completed','failed','expired')),
   created INTEGER NOT NULL,expires INTEGER NOT NULL,updated INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS corefind_cmd_device ON corefind_commands(device_id,created);
  CREATE TABLE IF NOT EXISTS corefind_unlocks (
   digest TEXT PRIMARY KEY,device_id TEXT NOT NULL REFERENCES corefind_devices(id) ON DELETE CASCADE,
   expires INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS corefind_unlock_device ON corefind_unlocks(device_id);
  CREATE TABLE IF NOT EXISTS corefind_activations(
   digest TEXT PRIMARY KEY,account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
   session_digest TEXT NOT NULL REFERENCES sessions(digest) ON DELETE CASCADE,
   expires INTEGER NOT NULL);
  CREATE UNIQUE INDEX IF NOT EXISTS corefind_activation_owner ON corefind_activations(account_id);
  CREATE TABLE IF NOT EXISTS corefind_lost_capable(device_id TEXT PRIMARY KEY REFERENCES corefind_devices(id) ON DELETE CASCADE);
  CREATE TABLE IF NOT EXISTS corefind_lost(device_id TEXT PRIMARY KEY REFERENCES corefind_devices(id) ON DELETE CASCADE,
   command_id TEXT NOT NULL,mode TEXT NOT NULL CHECK(mode IN ('account','phone','both')),
   active INTEGER NOT NULL DEFAULT 0,web_ok INTEGER NOT NULL DEFAULT 0,phone_ok INTEGER NOT NULL DEFAULT 0,contact TEXT NOT NULL DEFAULT '');


  ''')
  if 'contact' not in {row[1] for row in db.execute('PRAGMA table_info(corefind_lost)')}:
   db.execute("ALTER TABLE corefind_lost ADD COLUMN contact TEXT NOT NULL DEFAULT ''")
 def err(msg,status=400):return jsonify(error=msg),status
 def payload():return request.get_json(silent=True) if request.is_json else None
 def clean(v):
  if not isinstance(v,str):return None
  v=unicodedata.normalize('NFC',v.strip())
  if not 1<=len(v)<=80 or any(unicodedata.category(c) in ('Cc','Cf','Cs') for c in v):return None
  return v
 def boolok(v):return type(v) is bool
 def valid_id(v):return isinstance(v,str) and IDENT.fullmatch(v)
 def check_password(row,pw):return isinstance(pw,str) and 12<=len(pw)<=128 and '\x00' not in pw and check_password_hash(row['password_hash'],pw)
 def current_account(db,row,digest):
  return db.execute('SELECT a.* FROM accounts a JOIN sessions s ON s.account_id=a.id WHERE a.id=? AND s.digest=? AND s.expires>?',(row['id'],digest,int(time.time()))).fetchone()
 def device_auth():
  if request.headers.get('X-DroidCore-Browser'):return None
  auth=request.headers.get('Authorization','')
  if not auth.startswith('Bearer '):return None
  token=auth[7:]
  if not DEVICE_TOKEN.fullmatch(token):return None
  return conn().execute('SELECT * FROM corefind_devices WHERE digest=?',(hashlib.sha256(token.encode()).hexdigest(),)).fetchone()
 def expire(db,now):
  db.execute("UPDATE corefind_commands SET state='expired',updated=? WHERE state IN ('queued','delivered') AND expires<=?",(now,now))
  db.execute('DELETE FROM corefind_commands WHERE updated<?',(now-7*86400,))
  db.execute("UPDATE corefind_lost SET contact='' WHERE active=0 AND NOT EXISTS (SELECT 1 FROM corefind_commands WHERE id=corefind_lost.command_id AND state IN ('queued','delivered'))")
 def lost_state(db,device_id):
  row=db.execute('SELECT command_id,mode,web_ok,phone_ok,contact FROM corefind_lost WHERE device_id=? AND active=1',(device_id,)).fetchone()
  return dict(row) if row else None
 def clear_if_verified(db,device_id):
  db.execute("UPDATE corefind_lost SET active=0,contact='' WHERE device_id=? AND active=1 AND ((mode='account' AND web_ok=1) OR (mode='phone' AND phone_ok=1) OR (mode='both' AND web_ok=1 AND phone_ok=1))",(device_id,))
 def show_device(db,d,now):
  fields={k:d[k] for k in ('id','model','product_name','product_id','manufacturer','sdk','created','last_seen')}
  fields['admin']=bool(d['admin']);fields['online']=now-d['last_seen']<=90
  cmd=db.execute('SELECT id,action,state,created,expires,updated FROM corefind_commands WHERE device_id=? ORDER BY created DESC,rowid DESC LIMIT 1',(d['id'],)).fetchone()
  fields['latest_command']=dict(cmd) if cmd else None
  fields['lost_mode_supported']=bool(db.execute('SELECT 1 FROM corefind_lost_capable WHERE device_id=?',(d['id'],)).fetchone());fields['lost_mode']=lost_state(db,d['id'])
  return fields
 @app.get('/v1/corefind/devices')
 def devices():
  a,digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  now=int(time.time());db=conn()
  with db:expire(db,now)
  rows=db.execute('SELECT * FROM corefind_devices WHERE account_id=? ORDER BY last_seen DESC',(a['id'],)).fetchall()
  return jsonify(devices=[show_device(db,d,now) for d in rows])
 @app.post('/v1/corefind/activation')
 def activation():
  if request.headers.get('X-DroidCore-Browser')!='1':return err('Generate activation tickets from the signed-in account website.',403)
  a,session_digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data)!={'password'}:return err('Current password required.')
  if not take('corefind-activation:'+a['id'],5,300):return err('Try again later.',429)
  if not check_password(a,data['password']):return err('Current password is incorrect.',403)
  now=int(time.time());ticket='dc_activate_'+secrets.token_urlsafe(32)
  qr_rows=ticket_qr_rows(ticket)
  db=conn();db.execute('BEGIN IMMEDIATE')
  try:
   latest=current_account(db,a,session_digest)
   if not latest or latest['password_hash']!=a['password_hash']:db.rollback();return err('Please authenticate again.',401)
   db.execute('DELETE FROM corefind_activations WHERE account_id=? OR expires<=?',(a['id'],now))
   db.execute('INSERT INTO corefind_activations VALUES (?,?,?,?)',(hashlib.sha256(ticket.encode()).hexdigest(),a['id'],session_digest,now+ACTIVATION_TTL))
   record(db,a['id'],'activation_ticket_created')
   db.commit()
  except Exception:db.rollback();raise
  return jsonify(activation_ticket=ticket,expires=now+ACTIVATION_TTL,qr_rows=qr_rows)
 @app.post('/v1/corefind/enroll')
 def enroll():
  if request.headers.get('X-DroidCore-Browser'):return err('Native device endpoint only.',403)
  a,digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data)!={'model','product_name','product_id','manufacturer','sdk','admin','password','consent','activation_ticket'} or data['consent'] is not True:return err('An activation ticket and explicit enrollment consent are required. Update DroidCore if necessary.')
  if not isinstance(data['activation_ticket'],str) or not ACTIVATION_TOKEN.fullmatch(data['activation_ticket']):return err('Invalid activation ticket.')
  fields=[clean(data[k]) for k in ('model','product_name','product_id','manufacturer')]
  if not all(fields) or type(data['sdk']) is not int or not 29<=data['sdk']<=37 or not boolok(data['admin']):return err('Invalid device info.')
  if not take('corefind-enroll:'+a['id'],5,300):return err('Try again later.',429)
  if not check_password(a,data['password']):return err('Current password is incorrect.',403)
  token='dc_device_'+secrets.token_urlsafe(32);uid=str(uuid.uuid4());now=int(time.time());db=conn()
  db.execute('BEGIN IMMEDIATE')
  try:
   latest=current_account(db,a,digest)
   if not latest or latest['password_hash']!=a['password_hash']:db.rollback();return err('Please authenticate again.',401)
   if db.execute('SELECT COUNT(*) FROM corefind_devices WHERE account_id=?',(a['id'],)).fetchone()[0]>=20:db.rollback();return err('Device limit reached.',409)
   ticket_digest=hashlib.sha256(data['activation_ticket'].encode()).hexdigest()
   consumed=db.execute('DELETE FROM corefind_activations WHERE digest=? AND account_id=? AND expires>? AND session_digest IN (SELECT digest FROM sessions WHERE account_id=? AND expires>?)',(ticket_digest,a['id'],now,a['id'],now)).rowcount
   if consumed!=1:db.rollback();return err('Invalid, expired or already used activation ticket.',403)
   db.execute('INSERT INTO corefind_devices VALUES (?,?,?,?,?,?,?,?,?,?,?)',(uid,a['id'],hashlib.sha256(token.encode()).hexdigest(),*fields,data['sdk'],int(data['admin']),now,now));record(db,a['id'],'device_enrolled',fields[0]);db.commit()
  except Exception:db.rollback();raise
  return jsonify(device_id=uid,device_token=token)
 @app.post('/v1/corefind/command')
 def command():
  a,digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data) not in ({'device_id','action','password'},{'device_id','action','password','release_mode'},{'device_id','action','password','release_mode','contact'}) or not valid_id(data['device_id']) or data['action'] not in ('ring','lock','end_lost'):return err('Invalid action.')
  mode=data.get('release_mode')
  if 'release_mode' in data and (data['action']!='lock' or mode not in ('account','phone','both')):return err('Invalid release mode.')
  contact=data.get('contact','')
  if not isinstance(contact,str) or len(contact)>160 or any(unicodedata.category(c) in ('Cc','Cf','Cs') for c in contact):return err('Invalid contact message (maximum 160 characters, single line).')
  contact=unicodedata.normalize('NFC',contact.strip())
  if len(contact)>160 or ('contact' in data and data['action']!='lock'):return err('Invalid contact message.')
  if not take('corefind-command:'+a['id'],8,300):return err('Try again later.',429)
  if not check_password(a,data['password']):return err('Current password is incorrect.',403)
  now=int(time.time());uid=str(uuid.uuid4());db=conn();db.execute('BEGIN IMMEDIATE')
  try:
   latest=current_account(db,a,digest)
   if not latest or latest['password_hash']!=a['password_hash']:db.rollback();return err('Please authenticate again.',401)
   d=db.execute('SELECT * FROM corefind_devices WHERE id=? AND account_id=?',(data['device_id'],a['id'])).fetchone()
   if not d:db.rollback();return err('Device not found.',404)
   if data['action']=='end_lost':
    lost=lost_state(db,d['id'])
    if not lost or lost['mode']=='phone':db.rollback();return err('Use the enrolled phone to end this Lost Mode.',409)
    db.execute('UPDATE corefind_lost SET web_ok=1 WHERE device_id=? AND active=1',(d['id'],));clear_if_verified(db,d['id']);record(db,a['id'],'lost_mode_verified',d['model']);db.commit()
    return jsonify(ok=True,lost_mode=lost_state(db,d['id']))
   if mode and not db.execute('SELECT 1 FROM corefind_lost_capable WHERE device_id=?',(d['id'],)).fetchone():db.rollback();return err('Update DroidCore on this device first.',409)
   if data['action']=='lock' and lost_state(db,d['id']):db.rollback();return err('Lost Mode is already active.',409)
   if data['action']=='lock' and not d['admin']:db.rollback();return err('Device Administrator is not enabled.',409)
   expire(db,now)
   if db.execute("SELECT 1 FROM corefind_commands WHERE device_id=? AND state IN ('queued','delivered')",(d['id'],)).fetchone():db.rollback();return err('A command is already pending.',409)
   db.execute('INSERT INTO corefind_commands VALUES (?,?,?,?,?,?,?)',(uid,d['id'],data['action'],'queued',now,now+COMMAND_TTL,now))
   if mode:db.execute('INSERT OR REPLACE INTO corefind_lost(device_id,command_id,mode,contact) VALUES (?,?,?,?)',(d['id'],uid,mode,contact))
   record(db,a['id'],'device_'+data['action']+'_requested',d['model'])
   db.commit()
  except Exception:db.rollback();raise
  return jsonify(command_id=uid,state='queued',expires=now+COMMAND_TTL)
 @app.post('/v1/corefind/remove')
 def remove():
  a,digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data)!={'device_id','password'} or not valid_id(data['device_id']):return err('Invalid device.')
  if not take('corefind-remove:'+a['id'],8,300):return err('Try again later.',429)
  if not check_password(a,data['password']):return err('Current password is incorrect.',403)
  db=conn();db.execute('BEGIN IMMEDIATE')
  try:
   latest=current_account(db,a,digest)
   if not latest or latest['password_hash']!=a['password_hash']:db.rollback();return err('Please authenticate again.',401)
   removed=db.execute('DELETE FROM corefind_devices WHERE id=? AND account_id=?',(data['device_id'],a['id'])).rowcount
   if removed:record(db,a['id'],'device_removed')
   db.commit()
  except Exception:db.rollback();raise
  return jsonify(ok=True) if removed else err('Device not found.',404)
 @app.post('/v1/corefind/poll')
 def poll():
  d=device_auth()
  if not d:return err('Device enrollment expired or invalid.',401)
  if not take('corefind-device:'+d['id'],50,60):return err('Try again later.',429)
  data=payload()
  if not isinstance(data,dict) or set(data) not in ({'admin'},{'admin','lost_mode_v1'}) or not boolok(data['admin']) or ('lost_mode_v1' in data and data['lost_mode_v1'] is not True):return err('Invalid poll.')
  now=int(time.time());db=conn();db.execute('BEGIN IMMEDIATE')
  try:
   if not db.execute('SELECT 1 FROM corefind_devices WHERE id=? AND digest=?',(d['id'],d['digest'])).fetchone():db.rollback();return err('Device enrollment expired or invalid.',401)
   expire(db,now);db.execute('UPDATE corefind_devices SET last_seen=?,admin=? WHERE id=?',(now,int(data['admin']),d['id']))
   if data.get('lost_mode_v1'):db.execute('INSERT OR IGNORE INTO corefind_lost_capable VALUES (?)',(d['id'],))
   else:db.execute('DELETE FROM corefind_lost_capable WHERE device_id=?',(d['id'],))
   if not data['admin']:db.execute("UPDATE corefind_lost SET active=0,contact='' WHERE device_id=?",(d['id'],))
   c=db.execute("SELECT id,action,expires FROM corefind_commands WHERE device_id=? AND state='queued' ORDER BY created,rowid LIMIT 1",(d['id'],)).fetchone()
   if c:db.execute("UPDATE corefind_commands SET state='delivered',updated=? WHERE id=?",(now,c['id']))
   db.commit()
  except Exception:db.rollback();raise
  return jsonify(command=dict(c) if c else None,server_time=now,lost_mode=lost_state(db,d['id']))
 @app.post('/v1/corefind/ack')
 def ack():
  d=device_auth()
  if not d:return err('Device enrollment expired or invalid.',401)
  if not take('corefind-device:'+d['id'],50,60):return err('Try again later.',429)
  data=payload()
  if isinstance(data,dict) and set(data)=={'lost_id','phone_confirmed'}:
   if not valid_id(data['lost_id']) or data['phone_confirmed'] is not True:return err('Invalid phone confirmation.')
   db=conn()
   with db:
    changed=db.execute("UPDATE corefind_lost SET phone_ok=1 WHERE device_id=? AND command_id=? AND active=1 AND mode IN ('phone','both')",(d['id'],data['lost_id'])).rowcount
    if changed:clear_if_verified(db,d['id'])
   return jsonify(ok=True,lost_mode=lost_state(db,d['id'])) if changed else err('No matching active Lost Mode.',409)
  if not isinstance(data,dict) or set(data)!={'command_id','success'} or not valid_id(data['command_id']) or not boolok(data['success']):return err('Invalid acknowledgement.')
  now=int(time.time());db=conn()
  with db:
   changed=db.execute("UPDATE corefind_commands SET state=?,updated=? WHERE id=? AND device_id=? AND state='delivered' AND expires>?",('completed' if data['success'] else 'failed',now,data['command_id'],d['id'],now)).rowcount
   if changed and data['success']:db.execute('UPDATE corefind_lost SET active=1 WHERE device_id=? AND command_id=?',(d['id'],data['command_id']))
  return jsonify(ok=True,lost_mode=lost_state(db,d['id'])) if changed else err('Command not found or no longer active.',404)
 @app.post('/v1/corefind/unenroll')
 def unenroll():
  d=device_auth()
  if not d:return err('Device enrollment expired or invalid.',401)
  with conn() as db:
   if db.execute('DELETE FROM corefind_devices WHERE id=? AND digest=?',(d['id'],d['digest'])).rowcount:record(db,d['account_id'],'device_removed',d['model'])
  return jsonify(ok=True)

 @app.post('/v1/corefind/unlock')
 def unlock():
  a,digest=authenticate()
  if not a:return err('Session expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data)!={'device_id','password','accept_risk'} or not valid_id(data['device_id']) or data['accept_risk'] is not True:return err('Explicit risk acceptance required.')
  if not take('corefind-unlock:'+a['id'],5,300):return err('Try again later.',429)
  if not check_password(a,data['password']):return err('Current password is incorrect.',403)
  now=int(time.time());token='dc_unlock_'+secrets.token_urlsafe(32);qr_rows=ticket_qr_rows(token);db=conn();db.execute('BEGIN IMMEDIATE')
  try:
   latest=current_account(db,a,digest)
   if not latest or latest['password_hash']!=a['password_hash']:db.rollback();return err('Please authenticate again.',401)
   device=db.execute('SELECT id FROM corefind_devices WHERE id=? AND account_id=?',(data['device_id'],a['id'])).fetchone()
   if not device:db.rollback();return err('Device not found.',404)
   db.execute('DELETE FROM corefind_unlocks WHERE device_id=? OR expires<=?',(device['id'],now))
   db.execute('INSERT INTO corefind_unlocks VALUES (?,?,?)',(hashlib.sha256(token.encode()).hexdigest(),device['id'],now+COMMAND_TTL));record(db,a['id'],'unlock_token_created');db.commit()
  except Exception:db.rollback();raise
  return jsonify(unlock_token=token,expires=now+COMMAND_TTL,qr_rows=qr_rows)
 @app.post('/v1/corefind/consume-unlock')
 def consume_unlock():
  device=device_auth()
  if not device:return err('Device enrollment expired or invalid.',401)
  data=payload()
  if not isinstance(data,dict) or set(data)!={'unlock_token','password','action'} or not isinstance(data['unlock_token'],str) or not re.fullmatch(r'dc_unlock_[A-Za-z0-9_-]{43}',data['unlock_token']) or data['action'] not in ('remove_immutables','remove_security','remove_entirely'):return err('Invalid removal authorization.')
  if not take('corefind-consume:'+device['id'],6,300):return err('Try again later.',429)
  db=conn();account=db.execute('SELECT * FROM accounts WHERE id=?',(device['account_id'],)).fetchone()
  if not account or not check_password(account,data['password']):return err('Current password is incorrect.',403)
  now=int(time.time());digest=hashlib.sha256(data['unlock_token'].encode()).hexdigest();db.execute('BEGIN IMMEDIATE')
  try:
   latest=db.execute('SELECT * FROM accounts WHERE id=?',(device['account_id'],)).fetchone()
   current=db.execute('SELECT id FROM corefind_devices WHERE id=? AND digest=?',(device['id'],device['digest'])).fetchone()
   if not latest or latest['password_hash']!=account['password_hash'] or not current:db.rollback();return err('Please authenticate again.',401)
   token=db.execute('SELECT digest FROM corefind_unlocks WHERE device_id=? AND digest=? AND expires>?',(device['id'],digest,now)).fetchone()
   if not token:db.rollback();return err('Invalid, expired or already used unlock token.',403)
   db.execute('DELETE FROM corefind_unlocks WHERE device_id=?',(device['id'],))
   if data['action']=='remove_immutables':
    db.execute('UPDATE corefind_devices SET admin=0 WHERE id=?',(device['id'],))
    db.execute("UPDATE corefind_lost SET active=0,contact='' WHERE device_id=?",(device['id'],))
    db.execute("UPDATE corefind_commands SET state='expired',updated=? WHERE device_id=? AND action='lock' AND state='queued'",(now,device['id']))
   else:
    db.execute('DELETE FROM corefind_devices WHERE id=?',(device['id'],))
   record(db,account['id'],'unlock_token_used',device['model'])
   db.commit()
  except Exception:db.rollback();raise
  return jsonify(ok=True,action=data['action'])

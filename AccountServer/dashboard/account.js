'use strict';
const API = '/droidcore-account/v1/';
const REPO = 'https://bindb.online/droidcore-account/repo';
const REPO_PRINT = '8AEFFF2C0469F773048018FAFA6C649188E29070C7F1FFD864EB584E834745AB';
const BASE_REPO = REPO + '/base/repo';
const BASE_PRINT = '18BB0D66124EDFD3A4A0A3482A87063808090A1C4E47BE121F8BCCECB3DCE408';
const TABS = ['overview', 'personal', 'security', 'devices', 'store', 'privacy', 'about'];
const OLD_TABS = {profile: 'personal', username: 'personal', corefind: 'devices'};
const POLL_MS = 15000;

const $ = id => document.getElementById(id);
let signedIn = null;   // A new symbol per sign-in, so late replies from an old one are ignored.
let profile = null, terms = null, store = null, registering = false, dialogRun = null;
const shown = new Map();

// --- Small helpers -------------------------------------------------------

function el(tag, className, ...children) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  node.append(...children.filter(c => c !== null && c !== undefined));
  return node;
}
function button(label, className, run) {
  const b = el('button', className, label);
  b.type = 'button';
  b.addEventListener('click', run);
  return b;
}
const DATE = new Intl.DateTimeFormat(undefined, {dateStyle: 'medium', timeStyle: 'short'});
const RELATIVE = new Intl.RelativeTimeFormat(undefined, {numeric: 'auto'});
const date = seconds => DATE.format(new Date(seconds * 1000));
function ago(seconds) {
  const minutes = Math.round((seconds * 1000 - Date.now()) / 60000);
  if (minutes > -1) return 'just now';
  if (minutes > -60) return RELATIVE.format(minutes, 'minute');
  if (minutes > -1440) return RELATIVE.format(Math.round(minutes / 60), 'hour');
  return RELATIVE.format(Math.round(minutes / 1440), 'day');
}
/** Redraw a list only when its data changed, so polling never moves keyboard focus. */
function changed(name, data) {
  const text = JSON.stringify(data);
  if (shown.get(name) === text) return false;
  shown.set(name, text);
  return true;
}
let noticeTimer;
function notice(text) {
  clearTimeout(noticeTimer);
  $('notice').textContent = text;
  if (text) noticeTimer = setTimeout(() => { $('notice').textContent = ''; }, 6000);
}
function browserName() {
  const ua = navigator.userAgent;
  const find = pairs => (pairs.find(([pattern]) => pattern.test(ua)) || [null, ''])[1];
  const browser = find([[/Edg/, 'Edge'], [/OPR/, 'Opera'], [/Firefox|FxiOS/, 'Firefox'], [/Chrome|CriOS/, 'Chrome'], [/Safari/, 'Safari']]) || 'Browser';
  const system = find([[/Android/, 'Android'], [/iPhone|iPad/, 'iOS'], [/Windows/, 'Windows'], [/Mac OS/, 'macOS'], [/CrOS/, 'ChromeOS'], [/Linux/, 'Linux']]);
  return system ? browser + ' on ' + system : browser;
}

class Offline extends Error {}
async function api(path, body) {
  const session = signedIn;
  const options = {method: body === undefined ? 'GET' : 'POST', headers: {'Accept': 'application/json', 'X-DroidCore-Browser': '1'},
    cache: 'no-store', credentials: 'same-origin', referrerPolicy: 'no-referrer', redirect: 'error'};
  if (body !== undefined) {
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(body);
  }
  let response, data;
  try { response = await fetch(API + path, options); }
  catch { throw new Offline('Can’t reach DroidCore. Check your connection and try again.'); }
  try { data = await response.json(); }
  catch { throw new Offline('DroidCore isn’t responding properly. Try again in a few minutes.'); }
  if (response.ok) return data;
  if (response.status === 401 && session) {
    if (session === signedIn) { signOutLocally(); notice('Your session ended. Sign in again.'); }
    throw Error('Your session ended. Sign in again.');
  }
  const error = Error(data.error || 'That didn’t work. Try again.');
  error.status = response.status;
  throw error;
}

/** An origin proxy that is older than this page answers 404 for newer routes. */
const unlessMissing = e => { if (e.status === 404) return null; throw e; };

/** Run one form action: no double submits, and errors next to the form. */
function onSubmit(form, run) {
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (form.dataset.busy) return;
    const error = form.querySelector('.error'), submit = form.querySelector('[type=submit]');
    form.dataset.busy = '1';
    submit.disabled = true;
    error.hidden = true;
    try { await run(); }
    catch (e) {
      error.textContent = e.message;
      error.hidden = false;
      form.querySelector('input[type=password]:not([hidden])')?.focus();
    } finally {
      for (const input of form.querySelectorAll('input[type=password]')) input.value = '';
      submit.disabled = false;
      delete form.dataset.busy;
    }
  });
}
function onClick(id, run) {
  const b = $(id);
  b.addEventListener('click', async () => {
    b.disabled = true;
    try { await run(); } catch (e) { notice(e.message); } finally { b.disabled = false; }
  });
}
async function copy(text, message) {
  try { await navigator.clipboard.writeText(text); }
  catch { throw Error('Your browser blocked copying. Select the text and copy it yourself.'); }
  notice(message);
}

/** Ask before a consequential action. The dialog stays open if the server refuses. */
function ask({title, text, confirm, danger, fields = [], run}) {
  $('dialog-title').textContent = title;
  $('dialog-text').textContent = text;
  $('dialog-confirm').textContent = confirm;
  $('dialog-confirm').className = 'filled' + (danger ? ' danger' : '');
  $('dialog-form').querySelector('.error').hidden = true;
  for (const wrap of document.querySelectorAll('[data-field]')) {
    const input = wrap.querySelector('input'), used = fields.includes(wrap.dataset.field);
    wrap.hidden = !used;
    input.value = '';
    input.required = used && wrap.dataset.field !== 'contact';
    input.disabled = !used;
  }
  dialogRun = run;
  $('dialog').showModal();
}
onSubmit($('dialog-form'), async () => {
  const run = dialogRun;
  await run({username: $('dialog-username').value.trim(), contact: $('dialog-contact').value.trim(), password: $('dialog-password').value});
  if (dialogRun === run) $('dialog').close();
});
$('dialog-cancel').addEventListener('click', () => $('dialog').close());
$('dialog').addEventListener('close', () => {
  dialogRun = null;
  for (const input of $('dialog').querySelectorAll('input')) input.value = '';
});

// --- Navigation ----------------------------------------------------------

function currentTab() {
  const name = location.hash.slice(1);
  return TABS.includes(name) ? name : OLD_TABS[name] || 'overview';
}
function showTab(focus) {
  if (!signedIn) return;
  const name = currentTab();
  for (const tab of TABS) $(tab + '-panel').hidden = tab !== name;
  for (const link of $('tabs').children) {
    const current = link.hash === '#' + name;
    if (current) { link.setAttribute('aria-current', 'page'); link.scrollIntoView({block: 'nearest', inline: 'nearest'}); }
    else link.removeAttribute('aria-current');
  }
  const heading = $(name + '-panel').querySelector('h1');
  document.title = (name === 'overview' ? '' : heading.textContent + ' – ') + 'DroidCore Account';
  if (name !== 'devices') { activation.clear(); removal.clear(); }
  if (focus) { scrollTo(0, 0); heading.tabIndex = -1; heading.focus({preventScroll: true}); }
  refresh();
}
const LOADERS = {overview: loadOverview, security: loadSecurity, devices: loadDevices, store: loadStore};
let refreshing = false;
async function refresh(quiet) {
  const load = LOADERS[currentTab()];
  if (!signedIn || !load || document.hidden || refreshing) return;
  refreshing = true;
  const tab = currentTab();
  try { await load(); }
  catch (e) { if (!quiet && signedIn) notice(e.message); }
  finally {
    refreshing = false;
    if (tab !== currentTab()) refresh();
  }
}
addEventListener('hashchange', () => { if (location.hash !== '#main') showTab(true); });
addEventListener('focus', () => refresh(true));
document.addEventListener('visibilitychange', () => refresh(true));
setInterval(() => { if (['devices', 'store'].includes(currentTab())) refresh(true); }, POLL_MS);
$('skip').addEventListener('click', event => { event.preventDefault(); $('main').focus(); });

// --- Signing in and out --------------------------------------------------

function only(id) {
  for (const part of ['loading', 'offline', 'signin', 'dashboard']) $(part).hidden = part !== id;
  $('logout').hidden = id !== 'dashboard';
}
function signOutLocally() {
  signedIn = profile = terms = store = null;
  shown.clear();
  activation.clear();
  removal.clear();
  hideTicket();
  if ($('dialog').open) $('dialog').close();
  for (const input of document.querySelectorAll('input')) input.value = '';
  for (const list of ['overview-rows', 'sessions-list', 'activity-list', 'devices-list', 'keys-list']) $(list).replaceChildren();
  document.title = 'DroidCore Account';
  only('signin');
}
async function start() {
  only('loading');
  try {
    const data = await api('profile');
    signedIn = Symbol('session');
    showProfile(data);
    only('dashboard');
    showTab(false);
  } catch (e) {
    if (e.status === 401) return only('signin');
    $('offline-text').textContent = e.message;
    only('offline');
  }
}
$('retry').addEventListener('click', start);
$('toggle-register').addEventListener('click', () => {
  registering = !registering;
  $('signin-title').textContent = registering ? 'Create account' : 'Sign in';
  $('signin-sub').textContent = registering ? 'One account for DroidCore on your phones and here. No email or phone number needed.' : 'Use your DroidCore Account. This is separate from a BinDB account.';
  $('reg-name-wrap').hidden = $('password-hint').hidden = !registering;
  $('login-button').textContent = registering ? 'Create account' : 'Sign in';
  $('toggle-register').textContent = registering ? 'Sign in instead' : 'Create account';
  $('login-password').autocomplete = registering ? 'new-password' : 'current-password';
  $('login-form').querySelector('.error').hidden = true;
});
onSubmit($('login-form'), async () => {
  const body = {username: $('login-user').value.trim(), password: $('login-password').value, device_label: browserName()};
  if (registering) body.display_name = $('reg-name').value.trim() || body.username;
  await api(registering ? 'register' : 'login', body);
  await start();
});
onClick('logout', async () => {
  const leave = async () => { await api('logout', {}); signOutLocally(); notice('Signed out.'); };
  const status = await api('store/status');
  if (!status.active_current_session) return leave();
  ask({title: 'Sign out?', text: 'The Store ticket created in this browser will stop working in F-Droid.', confirm: 'Sign out', run: leave});
});

// --- Overview and profile ------------------------------------------------

function showProfile(data) {
  profile = data;
  const {username, display_name: name} = data.account;
  $('welcome').textContent = name;
  $('handle').textContent = '@' + username;
  $('display-name').value = name;
  $('new-username').value = $('password-user').value = username;
  $('remove-photo').hidden = !data.avatar_jpeg;
  for (const slot of document.querySelectorAll('[data-avatar]')) {
    if (data.avatar_jpeg && /^[A-Za-z0-9+/]+={0,2}$/.test(data.avatar_jpeg)) {
      const image = el('img');
      image.width = image.height = 72;
      image.alt = 'Your profile picture';
      image.src = 'data:image/jpeg;base64,' + data.avatar_jpeg;
      slot.replaceChildren(image);
    } else {
      const letter = el('span', '', Array.from(name)[0].toUpperCase());
      letter.setAttribute('aria-hidden', 'true');
      slot.replaceChildren(letter);
    }
  }
}
const count = (n, one, many) => n === 1 ? '1 ' + one : n + ' ' + many;
async function loadOverview() {
  const session = signedIn;
  const [sessions, devices, status] = await Promise.all([api('sessions').catch(unlessMissing), api('corefind/devices'), api('store/status')]);
  if (session !== signedIn) return;
  const online = devices.devices.filter(d => d.online).length;
  const lost = devices.devices.filter(d => d.lost_mode).length;
  const rows = [
    ['security', 'Security', sessions ? 'Signed in on ' + count(sessions.sessions.length, 'device', 'devices') : 'Password and signed-in devices'],
    ['devices', 'Devices', !devices.devices.length ? 'No phones use Corefind' : count(devices.devices.length, 'phone', 'phones') + ', ' + online + ' online' + (lost ? ', ' + lost + ' in lost mode' : '')],
    ['store', 'Store', !status.available ? 'No private catalog assigned' : status.active ? 'Private catalog active' : 'Private catalog ready to activate']];
  if (!changed('overview', rows)) return;
  $('overview-rows').replaceChildren(...rows.map(([tab, title, summary]) => {
    const row = el('a', 'item', el('div', '', el('div', 'title', title), el('div', 'muted', summary)));
    row.href = '#' + tab;
    return row;
  }));
}
onSubmit($('display-form'), async () => {
  showProfile(await api('profile', {display_name: $('display-name').value}));
  notice('Name saved.');
});
onSubmit($('rename-form'), async () => {
  showProfile(await api('account/username', {username: $('new-username').value.trim(), password: $('rename-password').value}));
  notice('Username changed. Use it next time you sign in.');
});
$('choose-photo').addEventListener('click', () => $('photo-file').click());
$('photo-file').addEventListener('change', async () => {
  const file = $('photo-file').files[0];
  $('photo-file').value = '';
  if (!file) return;
  try {
    showProfile(await api('profile', {avatar_jpeg: await squareJpeg(file)}));
    notice('Picture saved.');
  } catch (e) { notice(e.message); }
});
onClick('remove-photo', async () => {
  showProfile(await api('profile', {avatar_jpeg: null}));
  notice('Picture removed.');
});
async function squareJpeg(file) {
  if (file.size > 8 * 1024 * 1024) throw Error('Choose a picture under 8 MB.');
  let bitmap;
  try { bitmap = await createImageBitmap(file); }
  catch { throw Error('That file isn’t a picture this browser can open. Choose a JPEG, PNG or WebP.'); }
  const canvas = el('canvas'), side = Math.min(bitmap.width, bitmap.height);
  canvas.width = canvas.height = 128;
  const context = canvas.getContext('2d', {alpha: false});
  context.fillStyle = '#eee';
  context.fillRect(0, 0, 128, 128);
  context.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, 128, 128);
  bitmap.close();
  for (const quality of [.78, .55, .35]) {
    const jpeg = canvas.toDataURL('image/jpeg', quality).split(',')[1];
    if (jpeg.length <= 14600) return jpeg;
  }
  throw Error('That picture couldn’t be made small enough. Choose another.');
}

// --- Security ------------------------------------------------------------

const ACTIVITY = {account_created: 'Account created', signed_in: 'Signed in', session_revoked: 'Signed out a device', other_sessions_revoked: 'Signed out all other devices',
  password_changed: 'Password changed', chat_phone_added: 'Phone added to chat', chat_phone_removed: 'Phone removed from chat', username_changed: 'Username changed', store_ticket_created: 'Store ticket created', store_ticket_revoked: 'Store ticket revoked',
  activation_ticket_created: 'Corefind activation code created', device_enrolled: 'Corefind turned on', device_removed: 'Corefind phone removed',
  device_ring_requested: 'Ring requested', device_lock_requested: 'Lock requested', device_end_lost_requested: 'End of lost mode requested',
  lost_mode_verified: 'Lost mode verified', unlock_token_created: 'Removal code created', unlock_token_used: 'Removal code used'};
const ACTIVITY_DETAIL = {web: 'Website', android: 'Android'};

async function loadSecurity() {
  const session = signedIn;
  const [known, activity] = await Promise.all([api('sessions').catch(unlessMissing), api('account/activity').catch(unlessMissing)]);
  if (session !== signedIn) return;
  if (!known || !activity) {
    $('revoke-others').hidden = true;
    $('sessions-list').removeAttribute('aria-busy');
    for (const list of ['sessions-list', 'activity-list']) $(list).replaceChildren(el('p', 'muted', 'Not available right now.'));
    return;
  }
  const {sessions} = known, {events} = activity;
  $('revoke-others').hidden = sessions.length < 2;
  $('sessions-list').removeAttribute('aria-busy');
  if (changed('sessions', sessions)) $('sessions-list').replaceChildren(...sessions.map(sessionRow));
  if (changed('events', events)) $('activity-list').replaceChildren(...events.length ? events.map(event => {
    const time = el('time', 'muted', date(event.created));
    time.dateTime = new Date(event.created * 1000).toISOString();
    const detail = ACTIVITY_DETAIL[event.detail] || (event.kind.startsWith('other_') ? '' : event.detail);
    return el('div', 'activity', el('div', '', ACTIVITY[event.kind] || 'Account activity', detail ? el('div', 'muted', detail) : null), time);
  }) : [el('p', 'muted', 'Nothing in the last 90 days.')]);
}
function sessionRow(item) {
  const name = item.label || {web: 'Website', android: 'Android phone'}[item.client] || 'Signed in before this update';
  const seen = item.current ? el('span', 'on', 'This browser') : item.last_seen ? 'Active ' + ago(item.last_seen) : 'Expires ' + date(item.expires);
  const row = el('div', 'item', el('div', '', el('div', 'title', name), el('div', 'muted', seen, item.created ? ' · Signed in ' + date(item.created) : '')));
  if (!item.current) {
    const b = button('Sign out', 'text', () => ask({title: 'Sign out ' + name + '?', text: 'It will need the password to sign in again. A Store ticket created there stops working.', confirm: 'Sign out',
      run: async () => { await api('sessions/revoke', {id: item.id}); await loadSecurity(); notice('Signed out ' + name + '.'); }}));
    b.setAttribute('aria-label', 'Sign out ' + name);
    row.append(b);
  }
  return row;
}
$('revoke-others').addEventListener('click', () => ask({title: 'Sign out everywhere else?', text: 'Every device except this browser is signed out, and their Store tickets stop working.', confirm: 'Sign out',
  run: async () => { await api('sessions/revoke', {others: true}); await loadSecurity(); notice('Signed out everywhere else.'); }}));
onSubmit($('password-form'), async () => {
  if ($('new-password').value !== $('confirm-password').value) throw Error('The new passwords don’t match.');
  await api('account/password', {current_password: $('current-password').value, new_password: $('new-password').value});
  await loadSecurity();
  notice('Password changed. Other devices were signed out.');
});

// --- Devices -------------------------------------------------------------

/** A one-time code shown as text and QR, forgotten when hidden or expired. */
function secretPanel(name, pattern) {
  let value = null, timer;
  const panel = {
    clear() {
      value = null;
      clearTimeout(timer);
      $(name + '-code').textContent = '';
      $(name + '-qr').width = $(name + '-qr').height = 1;
      $(name + '-result').hidden = true;
    },
    show(code, rows, expires) {
      if (!pattern.test(code) || !Array.isArray(rows) || rows.length < 29 || rows.length > 81 || !rows.every(r => typeof r === 'string' && r.length === rows.length && /^[01]+$/.test(r))) throw Error('DroidCore sent an unexpected reply. Try again.');
      panel.clear();
      const canvas = $(name + '-qr'), context = canvas.getContext('2d');
      canvas.width = canvas.height = rows.length * 6;
      context.fillStyle = '#fff';
      context.fillRect(0, 0, canvas.width, canvas.height);
      context.fillStyle = '#000';
      rows.forEach((row, y) => Array.from(row).forEach((v, x) => { if (v === '1') context.fillRect(x * 6, y * 6, 6, 6); }));
      value = code;
      $(name + '-code').textContent = code;
      $(name + '-result').hidden = false;
      $(name + '-result').scrollIntoView({block: 'nearest'});
      timer = setTimeout(panel.clear, Math.max(0, Math.min(600000, expires * 1000 - Date.now())));
    },
  };
  $('clear-' + name).addEventListener('click', panel.clear);
  onClick('copy-' + name, async () => { if (value) await copy(value, 'Code copied. Keep it private.'); });
  return panel;
}
const activation = secretPanel('activation', /^dc_activate_[A-Za-z0-9_-]{43}$/);
const removal = secretPanel('unlock', /^dc_unlock_[A-Za-z0-9_-]{43}$/);

const REQUEST = {ring: 'Ring', lock: 'Lock'};
const REQUEST_STATE = {queued: 'waiting for the phone', delivered: 'received, no result yet', completed: 'done', failed: 'failed on the phone', expired: 'expired before the phone answered'};
const ANDROID = {24: '7.0', 25: '7.1', 26: '8.0', 27: '8.1', 28: '9', 29: '10', 30: '11', 31: '12', 32: '12L', 33: '13', 34: '14', 35: '15', 36: '16', 37: '17'};

async function loadDevices() {
  const session = signedIn;
  const {devices} = await api('corefind/devices');
  if (session !== signedIn || !changed('devices', [devices, Math.floor(Date.now() / 60000)])) return;
  const focused = document.activeElement?.dataset?.key;
  $('devices-list').replaceChildren(...devices.length ? devices.map(deviceRow) : [el('p', 'muted', 'No phones yet.')]);
  if (focused) $('devices-list').querySelector('[data-key="' + focused + '"]')?.focus();
}
function deviceRow(d) {
  const name = d.model.toLowerCase().startsWith(d.manufacturer.toLowerCase()) ? d.model : d.manufacturer + ' ' + d.model;
  const pending = ['queued', 'delivered'].includes(d.latest_command?.state);
  const row = el('div', 'device', el('div', 'title', name),
    el('div', 'muted', d.online ? el('span', 'on', 'Online') : 'Offline, last seen ' + ago(d.last_seen), ' · Android ' + (ANDROID[d.sdk] || 'API ' + d.sdk)));
  if (d.latest_command) row.append(el('div', 'muted', (REQUEST[d.latest_command.action] || 'Request') + ': ' + REQUEST_STATE[d.latest_command.state]));
  if (!d.admin) row.append(el('div', 'muted', 'Can’t be locked. Turn on screen locking under Corefind on the phone.'));
  if (d.lost_mode) {
    row.append(el('div', '', 'Lost mode is on' + (d.lost_mode.web_ok ? '. Unlock the phone to finish.' : '.')));
    if (d.lost_mode.contact) row.append(el('div', 'muted', 'Message: ' + d.lost_mode.contact));
  }
  const actions = el('div', 'actions');
  const add = (key, label, blocked, danger, options) => {
    const b = button(label, 'text' + (danger ? ' danger' : ''), () => ask({fields: ['password'], confirm: label, ...options}));
    b.setAttribute('aria-label', label + ', ' + name);
    b.dataset.key = d.id + ':' + key;
    b.disabled = blocked;
    actions.append(b);
  };
  const command = (action, extra) => async ({password, contact}) => {
    const result = await api('corefind/command', {device_id: d.id, action, password, ...extra?.(contact)});
    await loadDevices();
    notice(action !== 'end_lost' ? 'Sent. The result appears here when the phone answers.' : result.lost_mode ? 'Verified. Unlock the phone to finish.' : 'Lost mode ended.');
  };
  add('ring', 'Ring', pending, false, {title: 'Ring ' + name + '?', text: 'It plays a loud sound for up to 30 seconds.', run: command('ring')});
  add('lock', 'Lock', pending || !d.admin || !!d.lost_mode, false, {title: 'Lock ' + name + '?', text: 'The screen locks with the phone’s own PIN, pattern or password, and lost mode turns on.',
    fields: d.lost_mode_supported ? ['contact', 'password'] : ['password'], run: command('lock', contact => d.lost_mode_supported ? {release_mode: 'account', contact} : {})});
  if (d.lost_mode && d.lost_mode.mode !== 'phone' && !d.lost_mode.web_ok) add('end', 'End lost mode', false, false, {title: 'End lost mode?', text: 'This clears the DroidCore message on ' + name + '. The screen lock doesn’t change.', run: command('end_lost')});
  add('unlock', 'Removal code', false, false, {title: 'Create a removal code?', text: 'Whoever has this code and your password can turn off Corefind protection on ' + name + '. You then can’t find or lock it.', confirm: 'Create code',
    run: async ({password}) => {
      const result = await api('corefind/unlock', {device_id: d.id, password, accept_risk: true});
      removal.show(result.unlock_token, result.qr_rows, result.expires || Date.now() / 1000 + 600);
    }});
  add('remove', 'Remove', false, true, {title: 'Remove ' + name + '?', text: 'You can’t ring or lock it until Corefind is turned on again from the phone.', danger: true,
    run: async ({password}) => { await api('corefind/remove', {device_id: d.id, password}); await loadDevices(); notice(name + ' removed.'); }});
  row.append(actions);
  return row;
}
onSubmit($('activation-form'), async () => {
  const result = await api('corefind/activation', {password: $('activation-password').value});
  if (currentTab() === 'devices') activation.show(result.activation_ticket, result.qr_rows, result.expires);
});

// --- Store ---------------------------------------------------------------

let ticketUrl = null;
function hideTicket() {
  ticketUrl = null;
  $('repo-key').textContent = '';
  $('new-key-panel').hidden = true;
}
async function loadStore() {
  const session = signedIn;
  const status = await api('store/status');
  if (status.repo_url.replace(/\/$/, '') !== REPO || status.repo_username !== 'droidcore' || !Array.isArray(status.tickets)) throw Error('DroidCore sent an unexpected Store address. Don’t add it to F-Droid.');
  if (!terms || terms.version !== status.terms_version) terms = await api('store/terms');
  if (session !== signedIn) return;
  store = status;
  if (!status.active_current_session) hideTicket();
  if (!changed('store', status)) return;
  const tickets = status.tickets;
  $('store-state').textContent = !status.available ? 'No private catalog is assigned to your account. The public repository below works without one.'
    : tickets.length ? 'Active. To set up F-Droid again, revoke the ticket and activate the Store once more.' : 'Ready to activate. You get one ticket that connects F-Droid to your catalog.';
  $('activate-panel').hidden = !status.available || tickets.length > 0;
  $('terms-text').textContent = terms.text;
  $('revoke-all').hidden = tickets.length < 2;
  $('keys-list').replaceChildren(...tickets.map(ticket => {
    const row = el('div', 'item', el('div', '', el('div', 'title', ticket.current_session ? 'Ticket from this browser' : 'Ticket from another device'), el('div', 'muted', 'Expires ' + date(ticket.expires))));
    row.append(button('Revoke ticket', 'text danger', () => ask({title: 'Revoke this ticket?', text: 'F-Droid loses access to your private catalog. Installed apps stay.', confirm: 'Revoke ticket', danger: true,
      run: async () => { await api('store/keys/revoke', {id: ticket.id}); await loadStore(); notice('Ticket revoked.'); }})));
    return row;
  }));
}
onClick('activate-store', async () => {
  if (!$('accept-terms').checked) { $('accept-terms').focus(); throw Error('Accept the Store terms first.'); }
  let result;
  try { result = await api('store/activate', {accepted: true, terms_version: terms.version}); }
  catch (e) { await loadStore(); throw e; }
  const ticket = result.ticket || result.auth_key;
  if (!/^dc_repo_[A-Za-z0-9_-]{43}$/.test(ticket)) throw Error('DroidCore sent an unexpected reply. Try again.');
  ticketUrl = 'https://droidcore:' + ticket + '@' + REPO.slice(8) + '/?fingerprint=' + REPO_PRINT;
  $('repo-key').textContent = ticketUrl;
  $('new-key-panel').hidden = false;
  $('accept-terms').checked = false;
  await loadStore();
  notice('Store activated. Copy the address now.');
});
onClick('copy-url', async () => { if (ticketUrl) await copy(ticketUrl, 'Address copied. Paste it into F-Droid.'); });
$('hide-key').addEventListener('click', hideTicket);
$('revoke-all').addEventListener('click', () => ask({title: 'Revoke all tickets?', text: 'Every F-Droid app using your private catalog loses access. Installed apps stay.', confirm: 'Revoke tickets', danger: true,
  run: async () => { await api('store/keys/revoke', {all: true}); await loadStore(); notice('All tickets revoked.'); }}));
$('base-url').textContent = BASE_REPO;
$('base-print').textContent = BASE_PRINT.match(/../g).join(' ');
onClick('copy-base', () => copy(BASE_REPO + '?fingerprint=' + BASE_PRINT, 'Address copied. Paste it into F-Droid.'));

// --- Privacy -------------------------------------------------------------

onClick('export', async () => {
  const data = await api('account/export');
  const link = el('a');
  link.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], {type: 'application/json'}));
  link.download = 'droidcore-account.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 10000);
  notice('Your data was downloaded.');
});
$('delete-account').addEventListener('click', () => ask({title: 'Delete your account?', text: 'Your profile, Store access, Corefind phones and activity are deleted now. Nobody can bring them back, and the username can’t be used again.', confirm: 'Delete account', danger: true, fields: ['username', 'password'],
  run: async ({username, password}) => { await api('account/delete', {username, password}); signOutLocally(); notice('Your account was deleted.'); }}));

start();

"""Drive the real account website in Chromium with synthetic accounts.

Needs `pip install playwright` and a system Chromium (CHROMIUM overrides its path).
SCREENSHOT_DIR saves pictures. AXE_JS adds an axe-core accessibility scan.
"""
import json
import os
import shutil
import tempfile
import threading
from pathlib import Path

from PIL import Image
from playwright.sync_api import expect, sync_playwright
from werkzeug.middleware.dispatcher import DispatcherMiddleware
from werkzeug.serving import WSGIRequestHandler, make_server
from werkzeug.wrappers import Response

from app import create_app

PASSWORD = 'disposable-test-password'
NEW_PASSWORD = 'new-disposable-password'
SHOTS = os.environ.get('SCREENSHOT_DIR')
AXE = os.environ.get('AXE_JS')
TABS = ['Overview', 'Personal information', 'Security', 'Devices', 'Store', 'Privacy', 'About']


class Quiet(WSGIRequestHandler):
    def log(self, *args, **kwargs):
        pass


def seed(root):
    """A small private catalog, one phone session with a ticket, one Corefind phone."""
    repo = root / 'views/standard/repo'
    repo.mkdir(parents=True)
    (repo / 'entry.jar').write_bytes(b'entry')
    (repo.parent / 'public-files.json').write_text(json.dumps(['entry.jar']))
    app = create_app(root / 'db')
    app.config.update(STORE_REPO_ROOT=str(root / 'views'), STORE_DEFAULT_VIEW='standard')
    phone = app.test_client()
    token = phone.post('/v1/register', json={'username': 'web_preview', 'password': PASSWORD, 'device_label': 'Fixture phone'}).json['token']
    auth = {'Authorization': 'Bearer ' + token}
    assert phone.post('/v1/store/activate', headers=auth, json={'accepted': True, 'terms_version': 'preview-1'}).status_code == 200
    web = app.test_client()
    browser = {'X-DroidCore-Browser': '1'}
    web.post('/v1/login', headers=browser, json={'username': 'web_preview', 'password': PASSWORD})
    web.set_cookie('__Secure-DroidCoreBrowser', web.get_cookie('__Secure-DroidCoreBrowser', path='/droidcore-account/v1/').value, path='/v1/')
    ticket = web.post('/v1/corefind/activation', headers=browser, json={'password': PASSWORD}).json['activation_ticket']
    enrolled = phone.post('/v1/corefind/enroll', headers=auth, json={
        'model': 'Fixture phone', 'product_name': 'fixture_product', 'product_id': 'fixture_device', 'manufacturer': 'Acme', 'sdk': 34,
        'admin': True, 'password': PASSWORD, 'activation_ticket': ticket, 'consent': True})
    assert enrolled.status_code == 200
    web.post('/v1/logout', headers=browser, json={})
    return app


def run(page, url, root, app):
    errors = []
    page.on('pageerror', lambda e: errors.append(str(e)))
    page.on('console', lambda m: errors.append(m.text) if m.type == 'error' else None)
    dialog, notice = page.locator('dialog'), page.locator('#notice')

    def shot(name):
        if SHOTS:
            page.screenshot(path=str(Path(SHOTS) / (name + '.png')), full_page=True)

    def audit(name):
        assert page.evaluate('document.documentElement.scrollWidth <= innerWidth + 1'), name + ' overflows sideways'
        if not AXE:
            return
        page.evaluate(Path(AXE).read_text())
        found = page.evaluate('axe.run(document, {runOnly: ["wcag2a", "wcag2aa", "wcag21aa", "wcag22aa"]})')['violations']
        assert not found, (name, [(v['id'], [n['target'] for n in v['nodes']]) for v in found])

    def tab(name):
        page.get_by_role('navigation').get_by_role('link', name=name, exact=True).click()
        expect(page.get_by_role('navigation').locator('[aria-current=page]')).to_have_text(name)

    def confirm(password=PASSWORD):
        page.fill('#dialog-password', password)
        page.click('#dialog-confirm')

    # Rejected, then successful sign-in.
    page.goto(url)
    expect(page.get_by_role('heading', name='Sign in')).to_be_visible()
    shot('signin')
    audit('sign-in')
    page.click('#toggle-register')
    audit('register')
    page.click('#toggle-register')
    page.fill('#login-user', 'web_preview')
    page.fill('#login-password', 'definitely wrong')
    page.click('#login-button')
    expect(page.locator('#login-form .error')).to_contain_text('Invalid username or password')
    expect(page.locator('#login-password')).to_be_focused()
    page.fill('#login-password', PASSWORD)
    page.keyboard.press('Enter')
    expect(page.locator('#overview-rows')).to_contain_text('1 phone, 1 online')
    expect(page.locator('#overview-rows')).to_contain_text('Private catalog active')
    cookie = next(c for c in page.context.cookies() if c['name'] == '__Secure-DroidCoreBrowser')
    assert cookie['httpOnly'] and cookie['secure'] and cookie['sameSite'] == 'Strict' and cookie['expires'] > 0
    assert page.evaluate('document.cookie + JSON.stringify(localStorage) + JSON.stringify(sessionStorage)') == '{}{}'

    # Behind an origin proxy that lacks the newer routes, the rest of the page still works.
    newer = lambda link: link.endswith(('/v1/sessions', '/v1/account/activity'))
    page.route(newer, lambda route: route.fulfill(status=404, json={'error': 'Not found.'}))
    page.reload()
    expect(page.locator('#overview-rows')).to_contain_text('1 phone, 1 online')
    tab('Security')
    expect(page.locator('#sessions-list')).to_contain_text('Not available')
    expect(page.locator('#activity-list')).to_contain_text('Not available')
    expect(notice).to_be_hidden()
    page.unroute(newer)
    tab('Overview')
    errors[:] = [e for e in errors if '404' not in e]

    # Every tab is a real address: reload, back and old links work.
    for width, height, size in ((1280, 900, 'desktop'), (390, 844, 'mobile')):
        page.set_viewport_size({'width': width, 'height': height})
        for name in TABS:
            tab(name)
            expect(page.locator('#content > section:visible')).to_have_count(1)
            expect(page.locator('#content section:visible .muted', has_text='Loading…')).to_have_count(0)
            audit(name + ' ' + size)
            shot(size + '-' + name.split()[0].lower())
    page.set_viewport_size({'width': 1280, 'height': 900})
    tab('Security')
    page.reload()
    expect(page.get_by_role('heading', name='Security', exact=True)).to_be_visible()
    tab('Store')
    page.go_back()
    expect(page.get_by_role('heading', name='Security', exact=True)).to_be_visible()
    page.goto(url + '#corefind')
    expect(page.get_by_role('heading', name='Devices', exact=True)).to_be_visible()

    # Personal information.
    tab('Personal information')
    page.fill('#display-name', '<b>Web</b> test')
    page.get_by_role('button', name='Save name').click()
    expect(notice).to_have_text('Name saved.')
    expect(page.locator('#welcome')).to_have_text('<b>Web</b> test')
    page.set_input_files('#photo-file', str(root / 'avatar.jpg'))
    expect(page.locator('#personal-panel .avatar img')).to_be_visible()
    page.set_input_files('#photo-file', str(root / 'broken.png'))
    expect(notice).to_contain_text('isn’t a picture')
    page.fill('#new-username', 'web_renamed')
    page.fill('#rename-password', 'definitely wrong')
    page.get_by_role('button', name='Change username').click()
    expect(page.locator('#rename-form .error')).to_contain_text('incorrect')
    page.fill('#rename-password', PASSWORD)
    page.get_by_role('button', name='Change username').click()
    expect(page.locator('#handle')).to_have_text('@web_renamed')

    # Store: the ticket made on the phone is shown, revoked and replaced.
    tab('Store')
    expect(page.locator('#keys-list')).to_contain_text('Ticket from another device')
    expect(page.locator('#activate-panel')).to_be_hidden()
    page.get_by_role('button', name='Revoke ticket').click()
    shot('dialog')
    audit('dialog')
    page.keyboard.press('Escape')
    expect(page.locator('#keys-list .item')).to_have_count(1)
    page.get_by_role('button', name='Revoke ticket').click()
    page.click('#dialog-confirm')
    expect(page.locator('#keys-list .item')).to_have_count(0)
    page.click('#activate-store')
    expect(notice).to_contain_text('Accept the Store terms')
    page.check('#accept-terms')
    page.click('#activate-store')
    expect(page.locator('#repo-key')).to_contain_text('dc_repo_')
    page.click('#copy-url')
    expect(notice).to_contain_text('Address copied')
    assert page.evaluate('navigator.clipboard.readText()').startswith('https://droidcore:dc_repo_')
    page.reload()
    expect(page.locator('#keys-list')).to_contain_text('Ticket from this browser')
    expect(page.locator('#new-key-panel')).to_be_hidden()

    # Corefind: codes, wrong password, ring, removal code, and forgetting codes.
    tab('Devices')
    page.fill('#activation-password', PASSWORD)
    page.get_by_role('button', name='Create activation code').click()
    expect(page.locator('#activation-code')).to_contain_text('dc_activate_')
    audit('activation code')
    page.click('#clear-activation')
    expect(page.locator('#activation-code')).to_have_text('')
    page.get_by_role('button', name='Ring, Acme Fixture phone').click()
    confirm('definitely wrong')
    expect(dialog.locator('.error')).to_contain_text('incorrect')
    confirm()
    expect(dialog).to_be_hidden()
    expect(page.locator('#devices-list')).to_contain_text('Ring: waiting for the phone')
    expect(page.get_by_role('button', name='Lock, Acme Fixture phone')).to_be_disabled()
    page.get_by_role('button', name='Removal code').click()
    confirm()
    expect(page.locator('#unlock-code')).to_contain_text('dc_unlock_')
    tab('Security')
    expect(page.locator('#unlock-code')).to_have_text('')

    # Sessions and password.
    expect(page.locator('#sessions-list .item')).to_have_count(2)
    expect(page.locator('#activity-list')).to_contain_text('Ring requested')
    page.get_by_role('button', name='Sign out Fixture phone').click()
    page.click('#dialog-confirm')
    expect(page.locator('#sessions-list .item')).to_have_count(1)
    for field, value in (('current', PASSWORD), ('new', NEW_PASSWORD), ('confirm', NEW_PASSWORD + 'x')):
        page.fill('#%s-password' % field, value)
    page.get_by_role('button', name='Change password').click()
    expect(page.locator('#password-form .error')).to_contain_text('don’t match')
    for field, value in (('current', PASSWORD), ('new', NEW_PASSWORD), ('confirm', NEW_PASSWORD)):
        page.fill('#%s-password' % field, value)
    page.get_by_role('button', name='Change password').click()
    expect(notice).to_contain_text('Password changed')

    # Offline keeps the page usable and says what happened.
    seen = len(errors)
    page.context.set_offline(True)
    tab('Personal information')
    page.get_by_role('button', name='Save name').click()
    expect(page.locator('#display-form .error')).to_contain_text('Check your connection')
    page.context.set_offline(False)
    del errors[seen:]

    # Export, then sign-out with a ticket, an ended session, and deletion.
    tab('Privacy')
    with page.expect_download() as download:
        page.click('#export')
    assert json.loads(Path(download.value.path()).read_text())['account']['username'] == 'web_renamed'
    page.click('#logout')
    expect(dialog).to_contain_text('Sign out?')
    page.click('#dialog-confirm')
    expect(page.get_by_role('heading', name='Sign in')).to_be_visible()
    page.reload()
    expect(page.get_by_role('heading', name='Sign in')).to_be_visible()
    page.fill('#login-user', 'web_renamed')
    page.fill('#login-password', NEW_PASSWORD)
    page.click('#login-button')
    expect(page.locator('#privacy-panel')).to_be_visible()
    remote = app.test_client()
    token = remote.post('/v1/login', json={'username': 'web_renamed', 'password': NEW_PASSWORD}).json['token']
    remote.post('/v1/sessions/revoke', headers={'Authorization': 'Bearer ' + token}, json={'others': True})
    page.click('#export')
    expect(page.get_by_role('heading', name='Sign in')).to_be_visible()
    expect(notice).to_contain_text('session ended')
    page.fill('#login-user', 'web_renamed')
    page.fill('#login-password', NEW_PASSWORD)
    page.click('#login-button')
    page.click('#delete-account')
    page.fill('#dialog-username', 'web_renamed')
    confirm(NEW_PASSWORD)
    expect(notice).to_contain_text('deleted')
    expect(page.get_by_role('heading', name='Sign in')).to_be_visible()
    # Chromium logs every rejected request; only the ones provoked above are expected.
    unexpected = [e for e in errors if not any(code in e for code in ('401', '403'))]
    assert not unexpected, unexpected


with tempfile.TemporaryDirectory(prefix='droidcore-web-test-') as td:
    root = Path(td)
    application = seed(root)
    Image.new('RGB', (180, 180), (45, 160, 103)).save(root / 'avatar.jpg')
    (root / 'broken.png').write_bytes(b'not a picture')
    server = make_server('127.0.0.1', 0, DispatcherMiddleware(Response('not found', status=404), {'/droidcore-account': application}), request_handler=Quiet, threaded=True)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        with sync_playwright() as p:
            chrome = p.chromium.launch(executable_path=os.environ.get('CHROMIUM') or shutil.which('chromium') or shutil.which('google-chrome'))
            context = chrome.new_context(viewport={'width': 1280, 'height': 900}, color_scheme=os.environ.get('COLOR_SCHEME', 'light'),
                                         bypass_csp=bool(AXE), permissions=['clipboard-read', 'clipboard-write'])
            context.set_default_timeout(8000)
            run(context.new_page(), 'http://127.0.0.1:%d/droidcore-account/account' % server.server_port, root, application)
            chrome.close()
    finally:
        server.shutdown()
print('PASS: sign-in, all seven tabs, profile, Store, Corefind, sessions, export, offline and deletion in a real browser')

import json,tempfile
from pathlib import Path
from app import create_app
with tempfile.TemporaryDirectory() as td:
    root=Path(td)
    app=create_app(root/'tests.sqlite3')
    app.config.update(STORE_REPO_ROOT=str(root/'views'),STORE_DEFAULT_VIEW='standard')
    client=app.test_client()
    base=root/'views/_public_base/repo';base.mkdir(parents=True)
    (base/'entry.jar').write_bytes(b'dcs public index')
    (base/'online.bindb.droidcore.dcs_17.apk').write_bytes(b'public DCS')
    (base/'private.apk').write_bytes(b'never serve')
    (base/'icons').mkdir()
    (base/'icons/icon.png').write_bytes(b'icon')
    (base/'icons/escape.png').symlink_to(base/'private.apk')
    (base.parent/'public-files.json').write_text(json.dumps(['entry.jar','online.bindb.droidcore.dcs_17.apk','private.apk','icons/icon.png','icons/escape.png']))
    assert client.get('/repo/base/repo/entry.jar').data==b'dcs public index'
    assert client.get('/repo/base/repo/online.bindb.droidcore.dcs_17.apk').data==b'public DCS'
    assert client.head('/repo/base/repo/online.bindb.droidcore.dcs_17.apk').status_code==200
    assert client.get('/repo/base/repo/icons/icon.png').status_code==200
    assert client.get('/repo/base/repo/private.apk').status_code==404
    assert client.get('/repo/base/repo/icons/escape.png').status_code==404
    assert client.get('/repo/base/repo/entry.jar?x=y').status_code==404
    assert client.get('/repo/base/repo/../entry.jar').status_code==404
    assert client.get('/repo/entry.jar').status_code==401
    assert client.get('/repo/online.bindb.droidcore.dcs_17.apk').status_code==401
    print('10 public mirror isolation checks passed')

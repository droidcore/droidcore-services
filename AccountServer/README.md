# DroidCore Account Server

A separately hosted Flask / SQLite API with static account dashboard, scoped browser cookies and native bearer sessions, signed Store catalog access and Corefind. It does not expose database credentials or private keys to clients.

## Development
Python 3 with the listed dependencies:

    python -m venv .venv
    . .venv/bin/activate
    pip install -r requirements.txt
    python app.py

Default development service: loopback 127.0.0.1:8766. The public deployment requires HTTPS and the correctly scoped origin_proxy.py bridge (or equivalent audited proxy). The official dashboard and Android client use https://bindb.online/droidcore-account. A standalone local development instance is not a production deployment.

SQLite data is private. The default repository has no assigned catalog; grants are a server-maintainer operation using store_admin.py. The catalog export tool validates signed catalog views. Do not copy production data or keys into this repository.

Corefind requires explicit device enrollment, separately hashed device tokens, current-password authorization for ring/lock and protection release, per-account authorization, ten-minute command and release-token expiration, and a standard removable Android administrator for screen lock. Device product/model/codename and online status are shared only with the enrolled account. Enrollment requires a short-lived single-use activation ticket with optional QR scanning. New Lost Mode notices can carry an owner-provided contact string and use account verification for release; older notice policies are retained. The separate one-time DCS protection-release token may be scanned or manually entered. The release state does not bypass Android keyguard. Corefind cannot change Android PINs, wipe, track location or override factory reset protection.

## Local tests

    pip install playwright && playwright install chromium   # browser suite only
    for test in tests*.py; do python "$test" || exit 1; done

`tests_dashboard_browser.py` drives the real website. Optional variables: `SCREENSHOT_DIR`, `COLOR_SCHEME=dark`, `CHROMIUM` for an installed browser, and `AXE_JS` for a copy of axe-core.

All data is invented. Never use production accounts or tokens. Settings are listed in [.env.example](../.env.example), the routes in [API.md](../API.md) and deployment in [RELEASE.md](../RELEASE.md).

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

    for test in tests.py tests_store.py tests_origin_store.py tests_dashboard.py tests_ticket_races.py tests_browser_cookie.py tests_corefind.py tests_lost_mode.py tests_activation.py tests_lost_contact.py tests_qr_roundtrip.py tests_selfdestruct.py; do
      python "$test" || exit 1
    done
    # Optional real Chromium UI test (requires chromium, Node.js and Linux nice/ionice)
    python tests_dashboard_browser.py

All test fixtures are synthetic. Do not use production account passwords or device tokens in tests. No production service configuration, databases, grants, or credentials are included.

# Working on DroidCore

Read [ARCHITECTURE.md](ARCHITECTURE.md) first, and [DESIGN.md](DESIGN.md) before changing any screen.

## Rules

- Never commit keys, `dev.txt`, databases, tickets, tokens or real device IDs. Never log them.
- Keep application IDs, signing identities, storage names and Keystore aliases. Installed phones depend on them.
- Ask the owner before you push, publish, deploy or flash. Never touch a connected phone without permission: name the target with `adb -s`.
- Show only real state. No placeholder controls, invented data or claims about untested devices.
- Corefind must stay visible and removable. The lost page is a normal activity over the lock screen that Back closes. No overlays, hidden persistence, root, location tracking or reset protection.
- Tests use invented accounts on a local server, never production.

## Conventions

- Android: Java 17, minSdk 24, platform views, no AndroidX in the app. New screens extend `SettingsPage`, or `AccountPage` when they need a session. All text goes in `strings.xml`. Network and Keystore work runs through `run()`.
- Server: Flask and SQLite. Parameterized SQL, `BEGIN IMMEDIATE` for one-time actions, and a fresh session check inside the transaction. Database changes are new additive steps in `schema.py`.
- A new API route also needs an entry in `ROUTES` in `origin_proxy.py`, a line in `API.md` and tests for another account's access.
- Website: no external requests. The whole page must stay under 64 KiB.

## Checks

    (cd AccountServer && for t in tests*.py; do python "$t" || exit 1; done)
    (cd DCS && ./gradlew :app:testDebugUnitTest :app:lintDebug)
    (cd DCS && ./gradlew :app:connectedDebugAndroidTest)   # unlocked emulator only
    (cd QuikMenu && ./gradlew :app:testDebugUnitTest)  # retired in 0.3.0
    python GenericAddon/tests/test_installer.py

To use a local server from the emulator, add `-PstagingApi=http://10.0.2.2:PORT/droidcore-account` to a debug build. Look at the result in light, dark, large text and landscape, and update `TEST_MATRIX.md` with what you really ran.

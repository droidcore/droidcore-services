# Architecture

```text
Phone                                    Server
┌──────────────────────────┐             ┌───────────────────────────────┐
│ Android Settings         │             │ Caddy, or BinDB origin proxy  │
│  └ DroidCore Settings    │   HTTPS     │  └ Account service (Flask)    │
│     Account, Store ──────┼────────────►│     SQLite, private database  │
│     Corefind service ────┼── poll ────►│     Signed Store catalogs     │
│ F-Droid ─────────────────┼── ticket ──►│                               │
│ QuikMenu ── provider ─┐  │             │ Browser: account website      │
│                       └► │             └───────────────────────────────┘
└──────────────────────────┘
```

## Android app (`DCS`)

Plain Java with platform views and one library, ZXing core. The app appears in Settings through the `IA_SETTINGS` category, which Android honors only for system apps.

| Part | Classes |
| --- | --- |
| Screen framework | `SettingsPage`: rows, forms, banners, insets, background work, state kept across rotation |
| Signed-in screens | `AccountPage` closes a screen whose session has ended |
| Account | `AccountApi` (HTTPS), `AccountStore` (session encrypted with an Android Keystore key) |
| Corefind | `CorefindService` (foreground service), `CorefindStore`, `PollSchedule`, `CorefindAdmin` (screen lock only) |
| Updates | `UpdateClient`, `UpdateTrust` (embedded public key), `UpdateJob` |
| Companion data | `CoreProvider`, readable only by apps signed with the same key |

Corefind asks the server for commands every 20 seconds while a network is available. After failures it waits longer, up to 5 minutes. Without a network it does nothing until Android reports one. There is no push service.

## Account service (`AccountServer`)

| File | Role |
| --- | --- |
| `app.py` | Registration, sign-in, sessions, rate limits |
| `account_web.py`, `dashboard/` | Profile and the website, sent as one page with a hash-based content policy |
| `store_access.py` | Terms, tickets, private and public repositories |
| `corefind.py` | Enrollment, commands, lost mode, removal codes |
| `privacy.py` | Signed-in devices, activity, export, deletion |
| `schema.py` | Versioned database changes |
| `clients.py` | Client address for rate limits, same-origin check |
| `origin_proxy.py` | Narrow route from the BinDB web server to this service |

The service listens on loopback only and keeps its own database. DroidCore and BinDB accounts are unrelated. The service does not call the BinDB API and holds no BinDB credentials, and neither does the app.

### Data

`accounts` owns everything else: `sessions` with `session_details`, `security_events` (90 days), `profile_photos`, `reserved_usernames`, `store_keys`, `store_terms`, and `corefind_*`. Deleting an account removes all of it. `retired_usernames` keeps only a digest of each old name, so nobody can take it over.

Tokens, tickets and codes are stored as SHA-256 digests. Passwords use scrypt.

### Schema changes

`schema.py` runs numbered steps in one transaction at startup and records the version in `PRAGMA user_version`. Steps only add tables, so the previous release still runs on a migrated database.

## Trust boundaries

| Credential | Lifetime | Can do |
| --- | --- | --- |
| Password | Until changed | Sign in and confirm sensitive actions |
| Session | 7 days, revocable | Use the account. Sensitive actions also need the password |
| Store ticket | Ends with its session | Read one private repository |
| Activation code | 10 minutes, once | Enroll one phone |
| Device token | Until removed | Poll and answer for one phone |
| Removal code | 10 minutes, once, one phone | Turn off DroidCore protection |

## Lost mode page

`CorefindService` learns about lost mode from the server and calls `LostScreen.show()` in the `:corefind` module. The module posts a visible full-screen notification, and Android opens `LostScreenActivity` over the lock screen. The page returns after someone unlocks and locks the phone again, and after a restart (`LOCKED_BOOT_COMPLETED`). It ends when the server or the owner ends lost mode. On Android 14 and later people can refuse full-screen notifications. The message is then an ordinary notification, and Corefind says so.

## LineageOS Setup Wizard

LineageOS opens `org.lineageos.settings.device.SUW_SETTINGS` as its device setup step. `LineageSetup` enables an activity alias for it during the first boot, unless another app on the phone already answers it, and disables it once the phone is set up. A phone's own build has priority, and nothing in the wizard is modified.

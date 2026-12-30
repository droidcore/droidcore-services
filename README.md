<div align="center">

<img src="Branding/repo-header.svg" alt="DroidCore Services" width="100%">

[![Version](https://img.shields.io/badge/DroidCore-0.3.0-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=13251d)](CHANGELOG.md)
[![LineageOS target](https://img.shields.io/badge/LineageOS-17.1--24-167c52?style=for-the-badge&logo=lineageos&logoColor=white&labelColor=13251d)](TEST_MATRIX.md)
[![Status](https://img.shields.io/badge/status-private%20beta-e4a853?style=for-the-badge&labelColor=13251d)](TEST_MATRIX.md)
[![License](https://img.shields.io/badge/license-Apache--2.0-3DDC84?style=for-the-badge&labelColor=13251d)](LICENSE)

An independent account, app catalog and lost-phone tools inside Android Settings.

[Account website](https://bindb.online/droidcore-account/account) · [Architecture](ARCHITECTURE.md) · [API](API.md) · [Security](SECURITY.md) · [What is tested](TEST_MATRIX.md)

</div>

DroidCore is an add-on for LineageOS phones. It is not a ROM and does not replace Google Play Services. It adds one entry to Android Settings, has no launcher icon, and every part of it is optional.

| Android 16 | Dark | Corefind | Android 11 |
| --- | --- | --- | --- |
| <img src="Branding/screenshots/settings-light.png" alt="DroidCore Settings on Android 16" width="200"> | <img src="Branding/screenshots/settings-dark.png" alt="DroidCore Settings in dark theme" width="200"> | <img src="Branding/screenshots/lost-screen.png" alt="Lost mode over the lock screen" width="200"> | <img src="Branding/screenshots/settings-android11.png" alt="DroidCore Settings on Android 11" width="200"> |

## What it does

- **DroidCore Account.** Sign in with a username and password. No email or phone number. See and sign out other devices, review recent activity, download your data or delete the account.
- **Store.** A public F-Droid repository with DroidCore itself, no account needed. Accounts with an assigned catalog can also create one revocable ticket for a private repository. F-Droid does the installing.
- **Corefind.** Ring or lock your own phone from the website and show a message on its lock screen. Turning it on needs a one-time code and your password, and a notification stays visible while it is on.
- **Updates.** Checks for signed releases when you ask, or daily if you allow it. Android always asks before installing.
- **Get your apps.** Setup can download F-Droid, [Messages](https://github.com/droidcore/messagecore) and Video. It checks their signatures, and Android asks before installing each one.

Corefind does not track location, collect serial numbers, wipe the phone, change the screen lock or resist a factory reset. It works only while the phone is on, connected and allowed to run in the background.

## Components

| Folder | Contents |
| --- | --- |
| [DCS](DCS/) | The Android app: Settings pages, account, Store, Corefind, updates |
| [AccountServer](AccountServer/) | The account API and website |
| [QuikMenu](QuikMenu/) | Retired companion app, no longer installed |
| [GenericAddon](GenericAddon/) | Recovery, Magisk and ROM packages for the public channel |
| [LineageAddon](LineageAddon/) | Private beta installer, limited to listed devices |

## Install

Get packages from [GitHub Releases](https://github.com/droidcore/droidcore-services/releases). Read [GenericAddon/README.md](GenericAddon/README.md) first, and always run the preflight package before the installer. The preflight only reads and reports.

To receive DroidCore updates in F-Droid, add `https://bindb.online/droidcore-account/repo/base/repo` and compare the fingerprint in [GenericAddon/README.md](GenericAddon/README.md).

## Build

JDK 17 and Android SDK 35:

    (cd DCS && ./gradlew :app:testDebugUnitTest :app:assembleDebug)
    (cd QuikMenu && ./gradlew :app:testDebugUnitTest :app:assembleDebug)

The server needs Python 3. See [AccountServer/README.md](AccountServer/README.md). Signed packages are described in [RELEASE.md](RELEASE.md).

## Contributing

Read [DESIGN.md](DESIGN.md) before changing a screen and [AGENTS.md](AGENTS.md) for the working rules. Remove passwords, tickets, codes and serial numbers from logs before you share them.

Source code is licensed under [Apache-2.0](LICENSE). See [NOTICE](NOTICE) for the Android robot attribution. DroidCore is not affiliated with Google, LineageOS, F-Droid or Magisk.

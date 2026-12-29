<div align="center">

<img src="Branding/repo-header.svg" alt="DroidCore Services" width="100%">

[![DCS version](https://img.shields.io/badge/DCS-0.1.1-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=13251d)](DCS/)
[![LineageOS target](https://img.shields.io/badge/LineageOS-18--24-167c52?style=for-the-badge&logo=lineageos&logoColor=white&labelColor=13251d)](GenericAddon/)
[![Status](https://img.shields.io/badge/status-release%20candidate-e4a853?style=for-the-badge&labelColor=13251d)](#status)
[![License](https://img.shields.io/badge/license-Apache--2.0-3DDC84?style=for-the-badge&labelColor=13251d)](LICENSE)

**A Google-independent account and device-services layer for Android.**

[Account dashboard](https://bindb.online/droidcore-account/account) · [Build guide](#build) · [Security](SECURITY.md) · [Release targets](#distribution)

</div>

---

## What is DroidCore?

DroidCore Services (DCS) brings together an independent account, a signed app repository, lost-device tools and a native Android Settings entry. The project is designed for de-Googled LineageOS installations without pretending to implement the entire Google Play Services API surface.

### Modules

| Component | Purpose |
| --- | --- |
| [**DroidCore Services**](DCS/) | Hidden system service app, account identity, Store tickets, local companion API and Corefind |
| [**Account Server**](AccountServer/) | Independent HTTPS account API, flat account dashboard, revocable sessions and device command queue |
| [**Corefind**](DCS/) | One-time activation ticket/QR enrollment, product name and codename, online status, ring, screen lock and one-time DCS protection-release authorization |
| [**QuikMenu**](QuikMenu/) | Native companion for optional-package planning and Android tools |
| [**Generic Add-on**](GenericAddon/) | Device-independent release candidates for supported recovery layouts, plus systemless and ROM-integration variants |
| [**PDB Installer**](LineageAddon/) | Device-ID-restricted private development installer; explicit release builds are separate |

### Account & Store

- Register or sign in with a DroidCore Account, independent of Google and BinDB accounts.
- Edit profile / username / password on the web dashboard. Persistent browser sessions use Secure, HttpOnly, SameSite cookies.
- Generate one active Store ticket per account, copy the authenticated F-Droid URL, or revoke access across sessions. Catalogs remain signed and account-scoped.
- Password changes revoke other account sessions and their Store tickets. Explicitly enrolled Corefind device credentials remain scoped to those devices.

### Corefind

Enable Corefind on your own device in **Settings → DroidCore Settings → Corefind**, with a visible foreground notification. The account dashboard generates a short-lived, single-use enrollment ticket that can be scanned with the phone camera or typed. Device model, Android product name and codename are shared with your account only after enrollment.

- **Ring:** bounded 30-second alarm, using the device's existing audio settings.
- **Lock:** uses a removable Android Device Administrator and the existing Android screen lock. A branded DroidCore Lost Mode notice shows the optional owner-provided contact text. Release it via the account dashboard or the appropriate one-time token flow; Android screen locking and local recovery stay intact.
- **Unlock DCS:** the account dashboard issues a short-lived, single-use, device-specific token after current-password verification and risk acceptance. On the enrolled phone, scan the QR or enter the token and password to authorize removing DroidCore-related protection. Local device-admin deactivation and normal Android recovery remain available.

Corefind does not request root, collect hardware serial numbers or location, bypass a screen lock, wipe devices, or override factory reset protection. Remote commands depend on the enrolled device being online and allowed to run.

### AutoUpdate & Selfdestruct

- **AutoUpdate:** optional daily checks for signed public updates; only the correct package, newer version, matching app signer and exact verified SHA-256 are eligible. The Android installer requires confirmation. No background APK installation or system partition changes.
- **Selfdestruct:** locally confirm with the phone credential and type `REMOVE DROIDCORE`. Revoke this phone’s enrollment and native account session, remove its Corefind administrator, erase its local DCS credentials and profile, and stop updates. Other devices, your online account, Android credentials and personal files remain intact. Remove an ordinary app using Android App Info; direct system installations use a separate signed recovery removal package restricted to matching approved DCS and QuikMenu APKs. The app itself never performs privileged deletion.

## Distribution

**v0.1.1** adds AutoUpdate and Selfdestruct to the public development preview. Download the signed generic preflight, installer and optional removal package from [GitHub Releases](https://github.com/droidcore/droidcore-services/releases/tag/v0.1.1).

| Channel | Scope |
| --- | --- |
| **PDB** | Private Debug Beta; allowlisted device IDs, never published |
| **Generic Release** | Signed, serial-unrestricted candidates; use platform-specific compatibility preflight |
| **Generic Systemless** | Optional module for existing Magisk installs; does not install root |
| **ROM Integration** | Android build-tree prebuilts for maintainers; no firmware image included |

The direct-recovery candidate targets already-writable ext4 system partitions, including supported A/B and recovery-mapped dynamic ext4 layouts. It refuses incompatible or ambiguous layouts instead of changing AVB, super metadata or slot state. EROFS requires a compatible existing-root module or a ROM rebuilt by the maintainer.

> **Development preview:** Generic candidates are not universal, hardware-certified releases. Run the preflight on the exact device and ROM before considering installation. Existing PDB and generic release APKs use distinct signing identities; switching editions is not an ordinary upgrade.

## Build

Requirements: JDK 17, Android SDK 35, Gradle wrapper 8.12.1, and appropriate AOSP/Lineage signapk host tools for recovery ZIPs.

    export ANDROID_HOME="$HOME/Android/Sdk"
    export ANDROID_HOST_OUT="/path/to/android/out/host/linux-x86"

    # Native release APKs (unsigned until signed by the authorized maintainer)
    (cd DCS && ./gradlew :app:packageRelease)
    (cd QuikMenu && ./gradlew :app:packageRelease)

    # Generic release (requires dedicated, locally held release signing materials)
    (cd GenericAddon && ./build.sh --release)

See [GenericAddon/README.md](GenericAddon/README.md) for key initialization, verification, installation variants and limitations. The [private beta builder](LineageAddon/README.md) uses local dev.txt and preview signing materials; it must never be published with those inputs.

For the account API, follow [AccountServer/README.md](AccountServer/README.md). Never commit signing keys, passwords, real device IDs, server databases, or raw PDB APKs.

## Status

- Account & Store — live HTTPS, browser refresh and cross-session ticket tests passed.
- Corefind — Local lifecycle, activation-ticket replay, QR decoding, contact-message and release-policy tests cover simulated accounts and devices. Actual device ring/lock, native credential confirmation, boot recovery, and battery behavior still need testing.
- Generic recovery — 40 simulated installer and removal checks; signed APKs, ZIPs and checksum manifest verified. Actual generic hardware installs not yet verified.
- LineageOS 18–24 is a compatibility **target**. Private development installation was verified on LineageOS 24 onclite only.
- PDCR and full custom ROM builds are future work.

## Contributing

Open an issue or pull request with your device model/codename, ROM version and a **sanitized** log. Never include a password, Store ticket, unlock token, Android serial or private signing material.

DroidCore source is licensed under [Apache-2.0](LICENSE). See [NOTICE](NOTICE) for Android robot artwork attribution and third-party notices. DroidCore is an independent project, not affiliated with Google, LineageOS, F-Droid, or Magisk.

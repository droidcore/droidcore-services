# DroidCore Services 0.1.1

Native system-app Settings entry (no replacement Settings.apk). Account, profile, Store tickets, Corefind and local companion provider. Settings placement depends on ROM. Supports Android SDK 24+ for core settings; Corefind is restricted to SDK 30–37 (LineageOS 18–24 target).

Build with JDK 17 and Android SDK 35:

    ./gradlew :app:packageRelease

For local PDB development only, assembleDebug builds a debug-signed APK; never publish raw PDB artifacts.

Corefind Lost Mode uses the existing Android keyguard and shows optional contact text. It offers account-verified notice release and one-time DCS protection-release tokens (QR scan or manual entry); it never bypasses Android keyguard. Enrollment requires a short-lived activation ticket and explicit consent. Corefind uses opt-in enrollment, per-device encrypted credentials, a visible foreground service, a standard removable screen-lock-only administrator, and the phone's existing screen lock. No root, location, hardware serial, factory reset lock or background command execution without explicit enrollment. Websites can authorize releasing DCS protection using a ten-minute single-use token plus account password. Direct removal of system packages must use a compatible recovery/ROM maintenance procedure.

Companion API: same-signer APKs with online.bindb.droidcore.dcs.permission.READ_CORE may query content://online.bindb.droidcore.dcs.core/status and /profile. No primary session credential is exposed.

See [account server](../AccountServer/) and [generic builds](../GenericAddon/). Corefind native behavior has compiled but still needs hardware testing.

## AutoUpdate

Public release builds can check for updates in **DroidCore Settings → DroidCore updates**. Automatic daily checks are opt-in and notify the owner; they never install in the background. The client lists public GitHub releases without credentials, validates a release-key-signed `dcs-update.json`, rejects rollback and mismatched tags, checks the exact APK SHA-256, package identity, version code and installed release signer, and hands only that verified APK to Android's confirmation UI. The system partition is never rewritten by this updater. Private/debug signers cannot receive public updates. The currently published v0.1.0 requires a one-time compatible update before it gains this feature. Android installation and notification behavior need physical validation.

Tests: `./gradlew :app:testDebugUnitTest` runs the unit tests. `./gradlew :app:connectedDebugAndroidTest` runs the on-device tests; use an unlocked emulator, because they clear the DroidCore sign-in and Corefind enrollment on the target.

## Selfdestruct

Use **DroidCore Settings → Selfdestruct** and enter `REMOVE DROIDCORE`. The phone's existing screen credential confirms authorization. Server revocation of this Corefind enrollment and the phone's session must succeed (or be confirmed invalid/expired); otherwise retry. Local DCS profile and credentials are cleared and its Device Administrator and update checks stopped. Your online account, other sessions, other devices and personal files remain unchanged. After revocation, use normal Android App Info for ordinary APK removal. For direct generic system installs, uninstall any APK update in Android first, then use the matching signed removal recovery ZIP. Systemless and ROM-integrated installs must be removed through their original supported method. No automatic root or remote wipe.

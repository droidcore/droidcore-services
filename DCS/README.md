# DroidCore Services 0.1.0

Native system-app Settings entry (no replacement Settings.apk). Account, profile, Store tickets, Corefind and local companion provider. Settings placement depends on ROM. Supports Android SDK 24+ for core settings; Corefind is restricted to SDK 30–37 (LineageOS 18–24 target).

Build with JDK 17 and Android SDK 35:

    ./gradlew :app:packageRelease

For local PDB development only, assembleDebug builds a debug-signed APK; never publish raw PDB artifacts.

Corefind Lost Mode uses the existing Android keyguard and shows optional contact text. It offers account-verified notice release and one-time DCS protection-release tokens (QR scan or manual entry); it never bypasses Android keyguard. Enrollment requires a short-lived activation ticket and explicit consent. Corefind uses opt-in enrollment, per-device encrypted credentials, a visible foreground service, a standard removable screen-lock-only administrator, and the phone's existing screen lock. No root, location, hardware serial, factory reset lock or background command execution without explicit enrollment. Websites can authorize releasing DCS protection using a ten-minute single-use token plus account password. Direct removal of system packages must use a compatible recovery/ROM maintenance procedure.

Companion API: same-signer APKs with online.bindb.droidcore.dcs.permission.READ_CORE may query content://online.bindb.droidcore.dcs.core/status and /profile. No primary session credential is exposed.

See [account server](../AccountServer/) and [generic builds](../GenericAddon/). Corefind native behavior has compiled but still needs hardware testing.

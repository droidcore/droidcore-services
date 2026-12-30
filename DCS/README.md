# DroidCore Services 0.2.1

The Android app behind DroidCore Settings. It has no launcher icon. The entry in Android Settings appears only when the app is installed as a system app, and its position depends on the ROM.

Runs on Android 7 (SDK 24) and later. Corefind needs Android 10 to 17 (SDK 29 to 37). See [what is tested](../TEST_MATRIX.md).

## Build and test

JDK 17 and Android SDK 35:

    ./gradlew :app:assembleDebug            # local development
    ./gradlew :app:packageRelease           # unsigned, for the release script
    ./gradlew :app:testDebugUnitTest :app:lintDebug
    ./gradlew :app:connectedDebugAndroidTest

Run the on-device tests on an unlocked emulator only. They clear the DroidCore sign-in and Corefind enrollment on the target.

Debug builds use the production server. For a local server, add `-PstagingApi=http://10.0.2.2:PORT/droidcore-account`. Never publish a debug build.

## Corefind

Turning it on takes an activation code from the website, the account password and permission to show notifications. Remote lock is a separate choice that uses Android's Device Admin for the screen lock only. While Corefind is on, a notification stays visible. The owner can turn it off on the phone without a connection.

Lost mode locks the phone with its own screen lock. The `:corefind` module (`com.droidcore.corefind.lockedscreen`) shows the owner's message over it. It never replaces or bypasses the lock screen: Back leads to the normal lock screen, emergency calls work and the PIN opens the phone.

## Updates

Release builds look for a newer version on GitHub when asked, or daily if allowed. The app checks the signed `dcs-update.json`, the package, signer, version code and SHA-256, and then hands the APK to Android, which asks before installing. An update does not change the copy in the system image. Debug and private builds cannot install public updates.

## Remove DroidCore

DroidCore Services → Remove DroidCore signs the phone out, turns Corefind off and erases DroidCore data on it, after the server confirms each step. It then explains how to uninstall. The app cannot delete itself from a system image: use the matching removal package, remove the Magisk module, or install a ROM without it. The online account and other devices are not affected.

## For companion apps

Apps signed with the same key can hold `online.bindb.droidcore.dcs.permission.READ_CORE` and read `content://online.bindb.droidcore.dcs.core/status` and `/profile`. Credentials are never exposed.

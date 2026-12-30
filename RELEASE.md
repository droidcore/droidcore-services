# Releases

Nothing here publishes or flashes anything. Both need the owner's approval.

## Channels

| Channel | Built with | Signing | Who gets it |
| --- | --- | --- | --- |
| Main | `GenericAddon/build.sh --release` | Release app key and release recovery key | Public |

PDB was retired on 2026-12-30. `LineageAddon/build.sh` without an option builds the main generic release. The scripts reject PDB options, debug-signed apps and preview keys in a public package.

## Build the public packages

1. Raise `versionCode` and `versionName` in `DCS/app/build.gradle`. Update `CHANGELOG.md` and `TEST_MATRIX.md`.
2. Run the server, unit and on-device tests, Android lint and `GenericAddon/tests/test_installer.py`.
3. Build:

       (cd DCS && ./gradlew :app:packageRelease)
       (cd QuikMenu && ./gradlew :app:packageRelease)
       cd GenericAddon
       export RELEASE_KEYS=/private/path/to/keys
       export ANDROID_HOST_OUT=/path/to/android/out/host/linux-x86
       PREVIOUS_GENERIC_ZIPS=/path/to/older-install.zip:/path/to/newer-install.zip ./build.sh --release

`PREVIOUS_GENERIC_ZIPS` lists every **published** installer, separated by colons. The recovery package upgrades only from the exact APKs inside them.

To repackage apps that are already published, set `SIGNED_APKS` to a folder with `DroidCoreServices.apk` and `DroidCoreQuikMenu.apk`. They are used byte for byte.

## Verify

    cd GenericAddon/dist
    sha256sum -c SHA256SUMS
    openssl x509 -in DroidCore-Generic-OTA-public.x509.pem -pubkey -noout > /tmp/ota.pub
    openssl dgst -sha256 -verify /tmp/ota.pub -signature SHA256SUMS.sig SHA256SUMS
    apksigner verify --print-certs DroidCoreServices-vX.Y.Z.apk

The app signer must be `d3de2bef394be249c6ec67a48976adf2d937a8412953e4ade6de0638972d2b98`.

## Publish

After approval, create the GitHub release `vX.Y.Z` with the packages, `DroidCoreServices-vX.Y.Z.apk`, `dcs-update.json`, `dcs-update.sig`, `SHA256SUMS` and `SHA256SUMS.sig`. The app finds updates through those files. Then update the public F-Droid repository with the same APK.

## Deploy the server

1. Back up the code folder, and the database with `sqlite3 accounts.sqlite3 ".backup backup.sqlite3"`.
2. Install the new files next to the old ones, switch over and restart `droidcore-account.service`.
3. Check `/v1/health`, sign-in, and one unrelated BinDB page.
4. Install the new `origin_proxy.py` where BinDB loads it. This step needs administrator rights. Until then, clients that arrive through the proxy share one rate limit and cannot use the new session, export and deletion routes.

**Roll back** by restoring the previous code and restarting. The database does not need to be restored, because schema changes only add tables. Deploy the server before publishing the app.

## Migrate from a retired PDB installation

Private and public builds have different signers, so Android will not update one into the other. In DroidCore, choose DroidCore Services → Remove DroidCore → Disconnect this phone. Then remove the old build with its own removal package, or uninstall it if it is an ordinary app, and install the main release. The online account is kept. Sign in and turn on Corefind again.

## Roll back the app

Android refuses a lower version over a higher one. Uninstall the update from App info to return to the version in the system image, or disconnect and remove DroidCore before installing an older package.

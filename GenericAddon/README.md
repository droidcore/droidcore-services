# DroidCore recovery and ROM packages

For LineageOS 17.1 to 24 (Android 10 to 17). They contain DroidCore Services and a repository list for F-Droid, and no device-specific code. Installing removes the QuikMenu that packages up to 0.2.2 added.

These are **preview packages**. They were tested with the real programs of TWRP, OrangeFox and Lineage Recovery on copies of real LineageOS 17.1 and 24 system images, but not flashed on a phone. Keep a backup and a way to reinstall your ROM.

## Choose a package

| Package | For |
| --- | --- |
| `preflight` | Checks your phone and changes nothing. Flash it first |
| `install` | Adds or updates DroidCore on a writable ext4 system |
| `remove` | Removes exactly what `install` added |
| `magisk-module` | A phone that already has Magisk. Install it in the Magisk app, not in recovery |
| `rom-builders-only` | ROM builders. Recovery can’t install it |

## Flash in recovery

- **TWRP and OrangeFox:** *Install*, then choose the ZIP. The system may be mounted or not.
- **Lineage Recovery:** *Apply update* → *Apply from ADB*, then `adb sideload FILE.zip`. It warns that the signature is unknown, because the ZIP is signed by DroidCore and not by your ROM. First compare the file with `SHA256SUMS`, then continue only if they match.

A LineageOS update replaces the system partition, so flash `install` again after one.

## When it stops

It changes nothing when it stops, and says why:

| Message | Meaning |
| --- | --- |
| EROFS, or shared blocks | Your system can't be written. Use `magisk-module` or `rom-builders-only` |
| System hashtree verification, or dm-verity | Your ROM checks its system partition, and a change would stop it from starting. DroidCore never turns this off |
| A system update may still be pending | Start Android once, let the update finish, then try again |
| Different build already exists | The installed DroidCore isn't one of the published versions |
| Cannot confirm an unlocked bootloader | Unlock the bootloader with the maker's own method first |

The installer never writes to boot, vbmeta, vendor, recovery or data. On phones with logical partitions it makes the system mapping writable while it runs and then sets it back.

## Remove

1. Open DroidCore Services → Remove DroidCore → Disconnect this phone.
2. Uninstall DroidCore updates in Android's App info.
3. Flash `remove` from the same release. In Magisk, remove the module instead.

## LineageOS 17.1

Corefind and the update check need DroidCore Services 0.2.2 or newer. The 17.1 setup wizard has no place for extra steps, so open DroidCore from Settings after setup.

## Build

Package the release APKs with Gradle, then run `./build.sh --release` with your private keys. [RELEASE.md](../RELEASE.md) has the steps. Never put keys, `dev.txt`, databases or passwords in a package.

    python tests/test_installer.py

The packages, `dcs-update.json` and `SHA256SUMS` are signed with the recovery key. The apps use a separate key. Keep both offline and backed up: later versions need the same ones.

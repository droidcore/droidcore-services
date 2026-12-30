# Changelog

## 0.2.2

### Added
- **LineageOS 17.1 (Android 10).** Corefind, lost mode and the update check now work there.
- Account server: an encrypted mailbox for DroidCore Messages. It passes sealed messages and photos between accounts and can't read them.

### Fixed
- **The recovery packages work in TWRP, OrangeFox and Lineage Recovery.** They stopped with "Recovery missing blkid" in all three. They also stopped when recovery had already mounted the system, and on A/B phones whose recovery has no `bootctl`.
- The recovery packages of 0.2.1 and 0.2.2 were replaced later on 2026-12-30. The first ones stopped with "error 1" in TWRP and Lineage Recovery. The apps are unchanged.
- The installer upgrades from every published version, not only the last one.
- On Android 10 the lost mode page now turns the display on, and closes when lost mode ends.

## 0.2.1

**The recovery packages of this release were replaced on 2026-12-30** with working ones for LineageOS 17.1 to 24. The app is unchanged.

### Added
- **Lost mode page.** The owner's message now covers the lock screen by itself, also after a restart and before the first unlock. Emergency calls and the phone's own PIN keep working.
- **LineageOS setup.** DroidCore appears as an optional step while a new phone is being set up. It stays out if the phone's own build uses that step.

### Changed
- DroidCore Settings uses the Material 3 Expressive style on every Android version.
- The website keeps working behind an older origin proxy.

## 0.2.0

### Added
- Signed-in devices, recent activity, data download and account deletion, on the phone and the website.
- A five-step optional setup that can be skipped and reopened.
- Privacy & permissions, DroidCore Services and Open-source licenses screens.
- The owner's message appears on the lock screen in lost mode.
- Unit tests, on-device tests and browser tests with accessibility checks.

### Changed
- DroidCore Settings follows the Settings app on each Android version, with light, dark and wallpaper colors, large text and tablets.
- The website has seven separate tabs and works on phones.
- QuikMenu 0.3.0 uses Android's own preference screens.
- Corefind rests without a network, waits longer after failures and retries unsent results.
- Remote ring uses full alarm volume and then restores the previous level.

### Fixed
- One client could use up the sign-in limit for everybody, or lock a single account.
- Update checks and installation crashed on Android 7.
- Rotating the phone lost typed text and one-time Store tickets.

### Security
- Stronger password hashing, upgraded at sign-in. Same-origin checks on every route. Credentials are excluded from phone-to-phone transfer. Details in [SECURITY.md](SECURITY.md).

## 0.1.2 (public F-Droid repository only)
- Optional first-run setup and the public base repository.

## 0.1.1
- Signed updates and owner-controlled removal.

## 0.1.0
- First public preview.

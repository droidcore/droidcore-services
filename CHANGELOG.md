# Changelog

## 0.2.0 (not published)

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

# Test matrix

Version 0.2.1, last updated 2026-12-30. "Not tested" means exactly that.

## Android

Emulators run AOSP system images, not LineageOS.

| Check | Android 11 | Android 16 |
| --- | --- | --- |
| On-device tests (11) | Pass | Pass |
| Sign in, enroll, ring | Pass | Pass |
| Disconnect and remove | Pass | Pass, with a PIN |
| Entry in Android Settings | Not tested | Pass |
| Store ticket, rotation, revoke | Not tested | Pass |
| Remote lock, lock-screen message, end lost mode | Not tested | Pass |
| Offline, ended session, export, deletion | Not tested | Pass |
| Upgrade from 0.1.2 with a session and Corefind on | Pass | Not tested |
| Signed release upgrade; downgrade and other signer refused | Pass | Not tested |
| 200% bold text, tablet size (on-device tests) | Not tested | Pass |
| Dark theme | QuikMenu only | Pass |

The on-device tests open every screen, recreate it, and check target sizes, control names and clipped text.

**Lost mode page (0.2.1), Android 11 and 16, against a local server:** appears by itself over a PIN lock. On Android 11 it also returned after unlock and relock, opened the emergency dialer, asked for the PIN and ended from the phone. On Android 16 it showed after a restart, before the first unlock.

**Setup Wizard step (0.2.1), Android 11 and 16:** offered only during setup, can be skipped, returns the results the wizard expects. The source of the LineageOS wizard was read (20, 22.2, 23), but the real wizard was not run.

**Signed upgrade 0.2.0 to 0.2.1:** pass on Android 11 and 16, downgrade refused.

**Not tested:** Android 7–10, 12–15 and 17; any physical phone; any LineageOS build; TalkBack with a person using it; right-to-left layout; QR scanning with a real camera; battery use over a day; downloading and installing a published update (finding and verifying 0.2.1 from 0.2.0 works on Android 11).

## Server and website

| Suite | Result |
| --- | --- |
| 14 API suites: sessions, isolation, passwords, tickets, activation races, device ownership, expiry, uploads, migration | Pass |
| Website in Chromium at 1280 and 390 px, with the content policy enforced | Pass |
| axe-core WCAG 2 A and AA, light and dark, all tabs | No violations |
| 0.1.1 server on a migrated database, then upgrade again | Pass |
| 0.1.2 app against the 0.2.0 server | Pass: sign-in and enrollment |

Firefox and Safari were not tested.

## Packages

40 simulated recovery cases pass, including refusal of unknown layouts, foreign files and failed writes. The 0.2.1 packages have not been flashed to any device.

## Measurements

Debug build on an x86 emulator, server on a desktop PC. Useful for comparing versions, not for predicting a phone or the Raspberry Pi.

| Measure | Result |
| --- | --- |
| Cold start, DroidCore Settings | 618 ms median of 5 |
| Cold start, QuikMenu | 504 ms median of 5 |
| Scrolling | 1 of 136 frames janky |
| Memory | 40 MB PSS |
| Signed APK | 358 KB |
| API reads | about 1 ms |
| Sign-in, including scrypt | 189 ms |
| Website | 50 KB in one response |

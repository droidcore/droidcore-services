# Test matrix

Version 0.3.0, last updated 2026-12-30. "Not tested" means exactly that.

## Android

Emulators run AOSP system images, not LineageOS.

| Check | Android 11 | Android 16 |
| --- | --- | --- |
| On-device tests (23 in 0.3.0) | Pass | Pass |
| Setup downloads and installs F-Droid and Messages from their real addresses (0.3.0) | Pass | Pass |
| Private catalog handed to F-Droid with its key, against a local server (0.3.0) | Not tested | Opens F-Droid. A real catalog wasn't loaded |
| F-Droid 2.0.3 reads the preset repository list on first start (0.3.0) | Not tested | Pass |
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

**Recovery packages (0.3.0), in a VM with the real recovery programs:** upgrade from 0.2.2, second install and removal in TWRP on 17.1, OrangeFox on 21 and Lineage Recovery on 24. The `magisk-module` and `rom-builders-only` packages explain themselves and change nothing in TWRP. No real phone yet, and the module wasn't tested with Magisk.

The on-device tests open every screen, recreate it, and check target sizes, control names and clipped text.

**Android 10 (0.3.0):** all 23 on-device tests.

**Signed upgrade 0.2.2 to 0.3.0:** pass on Android 16. The published update was also found, downloaded and installed from the app's own update page, and setup installed the published F-Droid, Messages and Video.

**Android 10 (0.2.2), LineageOS 17.1's version:** all 18 on-device tests, sign-in, enrollment, remote lock, the lost mode page over a PIN lock and again after a restart, before the first unlock. Signed upgrade from 0.2.1, downgrade refused.

**Lost mode page (0.2.1), Android 11 and 16, against a local server:** appears by itself over a PIN lock. On Android 11 it also returned after unlock and relock, opened the emergency dialer, asked for the PIN and ended from the phone. On Android 16 it showed after a restart, before the first unlock.

**Setup Wizard step (0.2.1), Android 11 and 16:** offered only during setup, can be skipped, returns the results the wizard expects. The source of the LineageOS wizard was read (20, 22.2, 23), but the real wizard was not run.

**Signed upgrade 0.2.0 to 0.2.1:** pass on Android 11 and 16, downgrade refused.

**Not tested:** Android 7–9, 12–15 and 17; any physical phone; DroidCore running inside any LineageOS build; TalkBack with a person using it; right-to-left layout; QR scanning with a real camera; battery use over a day; downloading and installing a published update (finding and verifying 0.2.1 from 0.2.0 works on Android 11).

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

**Real recovery programs.** The signed or identical packages ran in a virtual machine, started the way recovery starts them, with each recovery's own shell and tools and with real mounts. The system partitions were copies of the official LineageOS 17.1 image and an unofficial 24.0 image for the Redmi 7.

| Recovery | LineageOS 17.1 | LineageOS 24 |
| --- | --- | --- |
| TWRP 3.7.1 | Pass | Pass |
| OrangeFox R11.1_3 beta | Pass | Pass |
| Lineage Recovery 24 | Pass | Pass |
| TWRP 3.4.0 | Pass | Not tested |
| TWRP 3.7.0, 32-bit, phone without vbmeta | Pass | Not tested |
| Lineage Recovery 22.2, logical partitions | Not tested | Pass |
| Lineage Recovery 24 of an A/B phone without `bootctl` | Not tested | Pass |

Checked: preflight, install, install again, upgrade from 0.1.1 and 0.2.1, remove, wrong removal package, system already mounted read-only or writable, state of mounts afterwards, file labels and a filesystem check. A pending system update, enabled verification (new and old kind) and a locked bootloader were refused without changes. Logical partitions were simulated with a read-only disk.

**Correction, 2026-12-30:** the first 0.2.2 packages failed on a real Redmi 7 with "error 1" in TWRP 3.7.1. Recovery handed over message channel 26, and the virtual machine had only used one-digit numbers. The packages were fixed and replaced. With channel 26 they pass preflight, install, install again and remove in TWRP 3.7.1, OrangeFox R11.1_3 and Lineage Recovery 24 on LineageOS 17.1 and 21, and in TWRP or Lineage Recovery on 18.1, 19.1, 20 and 24. The other results in the table were not repeated with channel 26.

**On a phone:** Redmi 7 (onclite), TWRP 3.7.1, LineageOS 21.0: preflight and install of 0.2.2 pass, the installed files match the release and have the right owner, mode and label, and Android starts. The app itself has not been tested on the phone yet.

**Simulated:** 57 cases pass, including unknown layouts, foreign files and failed writes with rollback.

**Not tested:** other phones, removal and upgrades on a phone, the signature prompt of Lineage Recovery, and the Magisk module and ROM package.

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

# Security

DroidCore is a private beta. It is not a certified anti-theft or device-management product.

## Report a problem

Use private vulnerability reporting on GitHub if it is available, and never post working credentials or account data in public. Test only your own accounts, your own devices or a local server with invented data.

## Protections

**Account**
- Passwords use scrypt (N=32768, r=8, p=3). Older hashes are upgraded at the next sign-in.
- Session tokens, tickets and codes are random 256-bit values. Only their SHA-256 digests are stored.
- The website keeps its session in an HttpOnly, Secure, SameSite=Strict cookie. State-changing requests from other sites are refused, and the content policy allows only the page's own script and style.
- Changing the password ends every other session and its Store ticket. Corefind stays enrolled so that a lost phone can still be found.
- Every request checks that the item belongs to the account. Someone else's item answers "not found".

**Phone**
- The session and the Corefind credential are encrypted with Android Keystore keys and excluded from backup and phone-to-phone transfer.
- HTTPS only. Debug builds allow plain HTTP only when built with `-PstagingApi`, and only to the emulator host.
- The owner's lost mode message is stored so that it can be read before the first unlock after a restart. It is meant for strangers to see, so nothing else is kept there.
- The Setup Wizard step is switched on only while Android reports that the phone is not set up yet, and it holds no privileges.
- Turning protection off, ending lost mode and disconnecting the phone ask for the phone's own screen lock when one is set.
- Corefind uses Device Admin only to lock the screen. The owner can switch it off in Android at any time.

**Updates**
- The app accepts a release only with a valid signature from the embedded public key, the right package and signer, a higher version code and a matching SHA-256.
- Android asks before installing. Recovery packages stop without writing when they do not recognize the device layout. Do not disable signature checks or verified boot to force one.

## Review for 0.2.0

A manual code review plus automated tests against a local server with invented accounts. No external penetration test has been done, and the Strix scan was not run.

| Finding | Severity | Status |
| --- | --- | --- |
| Sign-in and registration limits were shared by all users, because the proxy did not pass on the client address. Anyone could block sign-in for everyone. | High | Fixed in source. The service and the origin proxy must both be deployed |
| A stranger could lock an account's owner out by failing sign-in repeatedly | Medium | Fixed: limits now count per client, with a wider limit per account |
| The same-origin check ran only in one of the two routes to the service | Medium | Fixed: the service checks too. The SameSite cookie already limited this |
| Lower password hashing cost than recommended | Low | Fixed |
| No way to see or end other sessions, export data or delete an account | Low | Fixed |
| Update checks and installation crashed on Android 7 | Low | Fixed; confirmed by lint, not yet on a device |
| Corefind lost a command's result if the network dropped before the reply | Low | Fixed: it retries until the command expires |

`pip-audit` reports CVE-2026-137940 in Pillow, with no fixed version yet. It affects `ImageMath` on 32-bit integer images. The service does not use `ImageMath` and decodes only JPEG pictures up to 256×256, so it is not affected. Update Pillow when a fix is available.

## Known limits

- Corefind depends on power, a network and Android allowing background work. A thief can switch the phone off or reset it.
- The optional message on the lock screen can be read by anyone holding the phone.
- Someone with root on the phone can read what DroidCore can read.
- Client addresses are trusted from the two local proxies. If the BinDB web server can be reached without Cloudflare, a client could send a false address to get around the per-client limits. The per-account limit still applies.
- DroidCore cannot recover a forgotten password.

## Keys and private files

Keep app, recovery and repository signing keys offline with a backup, and use different keys for the private and public channels. Never commit `dev.txt`, databases, tickets, `.env` or keys. `.gitignore` covers these names, but check anyway.

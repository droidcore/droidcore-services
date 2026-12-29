# Security

DroidCore is a development preview, not a certified anti-theft or enterprise-management platform.

- Only enroll devices you own or explicitly administer. Corefind uses an independent per-device credential; it cannot access other accounts, collect location, change screen credentials or wipe a phone.
- Device Administrator is optional and removable through Android. Enrollment and DCS protection-release tokens expire after 10 minutes and are single-use; they authorize only scoped DroidCore operations. QR codes contain only the corresponding opaque ticket, not account credentials. They do not unlock an Android screen or override factory reset protection.
- Do not disable AVB or recovery signature verification. Unknown layouts must fail closed; an unsupported direct installer is not a reason to force a mount.
- Keep application/OTA/repository private keys offline and backed up; use different keys for PDB and generic release. Never commit actual dev.txt, account database, tickets or credentials.
- Report suspected vulnerabilities privately through repository security reporting if available; avoid public posts containing actionable secrets or account data.

The actual Corefind phone behavior, recovery compatibility across all targeted devices, and production threat model require further testing.

# Private Debug Beta recovery installer (legacy onclite/onc)

PDB is always device-ID-restricted. Copy dev.txt.example to local dev.txt, provide one exact recovery ID per line, and keep it outside version control. The signed installer checks the allowlist before mounting anything. Raw debug APKs are not hardware-bound and must not be published.

Build DCS and QuikMenu with the local preview signing identity. Set ROM_ZIP to the compatible legitimate Lineage ROM recovery ZIP, ANDROID_HOST_OUT to the matching AOSP/Lineage host tools directory, and supply local preview key/certificate and exact approved prior APK as needed. Run ./build.sh --pdb. The generic release choice is separate and uses release keys.

The legacy installer is intended for Redmi 7/Y3 onclite/onc with compatible unlocked legacy ext4 layout and already-disabled hashtree verification. LineageOS 24 onclite PDB was tested; other versions remain a target, not a guarantee. Never force flashing on incompatible hardware or disable security checks. The installer does not change boot, vendor, data, recovery, vbmeta or super metadata. Read-only preflight first.

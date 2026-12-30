# Main-only recovery builds

Private Debug Beta (PDB) was retired on 2026-12-30. The default build is now the main generic release (`./build.sh --generic-release` or `./build.sh`); the explicit onclite release builder remains `./build.sh --release`. `--pdb` and `--private` are rejected. No developer device IDs are included in new release packages. Keep historical preview keys and existing signed removal packages securely for legacy migrations only. The main APK and OTA keys retain their original identities. Do not bypass recovery signature checks or verified boot.

Historical notes below describe retired builds and are not current build instructions.

---

# Private Debug Beta recovery installer (legacy onclite/onc)

PDB is always device-ID-restricted. Copy dev.txt.example to local dev.txt, provide one exact recovery ID per line, and keep it outside version control. The signed installer checks the allowlist before mounting anything. Raw debug APKs are not hardware-bound and must not be published.

Build DCS and QuikMenu with the local preview signing identity. Set ROM_ZIP to the compatible legitimate Lineage ROM recovery ZIP, ANDROID_HOST_OUT to the matching AOSP/Lineage host tools directory, and supply local preview key/certificate and exact approved prior APK as needed. Run ./build.sh --pdb. The generic release choice is separate and uses release keys.

The legacy installer is intended for Redmi 7/Y3 onclite/onc with compatible unlocked legacy ext4 layout and already-disabled hashtree verification. LineageOS 24 onclite PDB was tested; other versions remain a target, not a guarantee. Never force flashing on incompatible hardware or disable security checks. The installer does not change boot, vendor, data, recovery, vbmeta or super metadata. Read-only preflight first.

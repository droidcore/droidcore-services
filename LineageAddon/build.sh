#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
version="${VERSION:-0.1.1}"
revision="${BUILD_REVISION:-r1}"
# PDB was retired on 2026-12-30. Do not generate new preview packages.
channel=release
case "${1:-}" in
 --pdb|--private) echo 'Private Debug Beta has been retired. Use the main release build.' >&2; exit 1;;
 --release) [[ "$#" = 1 ]] || { echo 'Usage: ./build.sh --release'; exit 1; };;
 --generic-release|'') [[ "$#" -le 1 ]] || exit 1; exec ../GenericAddon/build.sh --release;;
 *) echo 'Usage: ./build.sh [--release | --generic-release]' >&2; exit 1;;
esac
 # Genuine release packages must not accidentally contain public/debug signing credentials.
 : "${DCS_APK:?Release requires the signed release DCS APK}" "${QUIK_APK:?Release requires the signed release QuikMenu APK}" "${OTA_CERT:?Release requires a release OTA certificate}" "${OTA_KEY:?Release requires the release OTA key}"
 dcs="$DCS_APK";quik="$QUIK_APK";cert="$OTA_CERT";key="$OTA_KEY";flags=(); previous="${UPGRADE_FROM_APK:-}"
 [[ "$(realpath "$cert")" != "$(realpath keys/preview-ota.x509.pem)" && "$(realpath "$key")" != "$(realpath keys/preview-ota.pk8)" ]] || { echo 'Release requires non-preview OTA signing materials';exit 1; }
 if [[ -f keys/preview-ota.x509.pem ]] && [[ "$(openssl x509 -in "$cert" -noout -fingerprint -sha256)" == "$(openssl x509 -in keys/preview-ota.x509.pem -noout -fingerprint -sha256)" ]]; then echo 'Release cannot use the preview OTA certificate';exit 1;fi
rom="${ROM_ZIP:?Set ROM_ZIP to a compatible LineageOS recovery OTA ZIP}"
host="${ANDROID_HOST_OUT:?Set ANDROID_HOST_OUT to AOSP/Lineage host tools directory}"
java="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}/bin/java"
jar="${SIGNAPK_JAR:-$host/framework/signapk.jar}";libs="${SIGNAPK_LIB_DIR:-$host/lib64}"
signer="${APKSIGNER:-$HOME/Android/Sdk/build-tools/36.0.0/apksigner}"
for f in "$rom" "$dcs" "$quik" "$cert" "$key" "$java" "$jar" "$signer"; do [[ -r "$f" ]] || { echo "Missing required input: $f"; exit 1; };done
certtext1=$("$signer" verify --print-certs "$dcs" 2>/dev/null); certtext2=$("$signer" verify --print-certs "$quik" 2>/dev/null)
sig1=$(printf '%s\n' "$certtext1" | grep 'certificate SHA-256 digest:' | head -1);sig2=$(printf '%s\n' "$certtext2" | grep 'certificate SHA-256 digest:' | head -1)
[[ -n "$sig1" && "$sig1" == "$sig2" ]] || { echo 'DCS and QuikMenu signing certificates must match';exit 1; }
if [[ "$channel" == release && "$certtext1" == *'CN=Android Debug'* ]];then echo 'Release refuses debug-signed APKs';exit 1;fi
if [[ -n "$previous" ]]; then
 [[ -r "$previous" ]] || { echo 'Approved previous APK not found';exit 1; }
 prev_sig=$("$signer" verify --print-certs "$previous" 2>/dev/null | grep 'certificate SHA-256 digest:' | head -1)
 [[ "$prev_sig" == "$sig1" ]] || { echo 'Previous APK was not signed by matching developer key';exit 1; }
 flags+=(--upgrade-from "$previous")
fi
python3 build_recovery_compat.py --channel "$channel" "${flags[@]}" --rom "$rom" --dcs "$dcs" --quik "$quik" --version "$version" --revision "$revision"
for mode in preflight install;do
 prefix="dist/DroidCore-Lineage18-24-onclite-$mode-$version-$channel-$revision"
 "$java" -Djava.library.path="$libs" -jar "$jar" -w "$cert" "$key" "$prefix-unsigned.zip" "$prefix-signed.zip"
 sha256sum "$prefix-signed.zip"
done
printf '%s build completed. Main-only release; no device allowlist.\n' "$channel"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
[[ "${1:-}" == --release && "$#" == 1 ]] || { echo 'Generic builds require explicit --release. Use ../LineageAddon/build.sh --pdb for serial-locked testing.'; exit 1; }
version=0.1.1
keys="${RELEASE_KEYS:-$PWD/keys}"
for f in app.pk8 app.x509.pem ota.pk8 ota.x509.pem; do [[ -r "$keys/$f" ]] || { echo "Missing release signing input: $f (initialize via initialize-release-keys.sh)"; exit 1; }; done
java="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk}/bin/java"
buildtools="${ANDROID_BUILD_TOOLS:-$HOME/Android/Sdk/build-tools/36.0.0}"
host="${ANDROID_HOST_OUT:?Set ANDROID_HOST_OUT to AOSP/Lineage host tools directory}"
mkdir -p dist
tmp=$(mktemp -d "$PWD/.build.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
for spec in 'DCS:DroidCoreServices' 'QuikMenu:DroidCoreQuikMenu'; do
  project="${spec%:*}"; name="${spec#*:}"
  unsigned="../$project/app/build/outputs/apk/release/app-release-unsigned.apk"
  [[ -f "$unsigned" ]] || { echo "Build $project :app:packageRelease first"; exit 1; }
  "$buildtools/zipalign" -f -p 4 "$unsigned" "$tmp/$name-aligned.apk"
  "$buildtools/apksigner" sign --key "$keys/app.pk8" --cert "$keys/app.x509.pem" --out "$tmp/$name.apk" "$tmp/$name-aligned.apk"
  "$buildtools/apksigner" verify --verbose --print-certs "$tmp/$name.apk" > "$tmp/$name.cert"
  if grep -q 'CN=Android Debug' "$tmp/$name.cert"; then echo 'Debug key refused';exit 1;fi
  "$buildtools/zipalign" -c -p 4 "$tmp/$name.apk"
done
test "$(grep 'certificate SHA-256 digest:' "$tmp/DroidCoreServices.cert" | head -1)" = "$(grep 'certificate SHA-256 digest:' "$tmp/DroidCoreQuikMenu.cert" | head -1)"
if [[ -f ../LineageAddon/keys/preview-ota.x509.pem ]]; then
 [[ "$(openssl x509 -in "$keys/ota.x509.pem" -noout -fingerprint -sha256)" != "$(openssl x509 -in ../LineageAddon/keys/preview-ota.x509.pem -noout -fingerprint -sha256)" ]] || { echo 'Preview OTA key refused';exit 1; }
fi
previous="${PREVIOUS_GENERIC_ZIP:-}"
previous_args=()
if [[ -n "$previous" ]]; then
 [[ -f "$previous" ]] || { echo "Previous generic ZIP does not exist"; exit 1; }
 unzip -p "$previous" payload/DroidCoreServices.apk > "$tmp/previous.apk"
 previous_sig=$("$buildtools/apksigner" verify --print-certs "$tmp/previous.apk" 2>/dev/null | grep 'certificate SHA-256 digest:' | head -1)
 [[ "$previous_sig" == "$(grep 'certificate SHA-256 digest:' "$tmp/DroidCoreServices.cert" | head -1)" ]] || { echo 'Previous generic signer mismatch';exit 1; }
 unzip -p "$previous" payload/DroidCoreQuikMenu.apk > "$tmp/previous-quik.apk"
 previous_quik_sig=$("$buildtools/apksigner" verify --print-certs "$tmp/previous-quik.apk" 2>/dev/null | grep 'certificate SHA-256 digest:' | head -1)
 [[ "$previous_quik_sig" == "$(grep 'certificate SHA-256 digest:' "$tmp/DroidCoreQuikMenu.cert" | head -1)" ]] || { echo 'Previous generic QuikMenu signer mismatch';exit 1; }
 previous_args=(--previous "$tmp/previous.apk" --previous-quik "$tmp/previous-quik.apk")
fi
python build.py --version "$version" --dcs "$tmp/DroidCoreServices.apk" --quik "$tmp/DroidCoreQuikMenu.apk" --out "$tmp" "${previous_args[@]}"
for mode in preflight install remove; do
  name="DroidCore-Lineage18-24-generic-${mode}-v$version"
  "$java" -Djava.library.path="$host/lib64" -jar "$host/framework/signapk.jar" -w "$keys/ota.x509.pem" "$keys/ota.pk8" "$tmp/$name-unsigned.zip" "$tmp/$name-signed.zip"
done
for f in "$tmp/"*-signed.zip "$tmp/"*-systemless.zip "$tmp/"*-rom-integration.zip; do install -m600 "$f" dist/; done
install -m600 "$keys/ota.x509.pem" dist/DroidCore-Generic-OTA-public.x509.pem
install -m600 "$keys/app.x509.pem" dist/DroidCore-Generic-App-public.x509.pem
# The updater trusts only this dedicated public RSA key and app signer.
install -m600 "$tmp/DroidCoreServices.apk" "dist/DroidCoreServices-v$version.apk"
python make-update-manifest.py --apk "dist/DroidCoreServices-v$version.apk" --version "$version" --aapt "$buildtools/aapt" --apksigner "$buildtools/apksigner" --out dist
openssl dgst -sha256 -sign "$keys/ota.pk8" -keyform DER -out dist/dcs-update.sig dist/dcs-update.json
openssl dgst -sha256 -verify <(openssl x509 -in "$keys/ota.x509.pem" -pubkey -noout) -signature dist/dcs-update.sig dist/dcs-update.json
(cd dist; sha256sum *-v"$version"-signed.zip *-v"$version"-systemless.zip *-v"$version"-rom-integration.zip "DroidCoreServices-v$version.apk" dcs-update.json dcs-update.sig > SHA256SUMS; openssl dgst -sha256 -sign "$keys/ota.pk8" -keyform DER -out SHA256SUMS.sig SHA256SUMS)
echo 'Generic release candidates created; no files published or flashed.'

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
umask 077
[[ "${1:-}" == --release && "$#" == 1 ]] || { echo 'Explicit --release required'; exit 1; }
keys="${RELEASE_KEYS:-$PWD/keys}"
mkdir -p "$keys"; chmod 700 "$keys"
for f in app.pk8 app.x509.pem ota.pk8 ota.x509.pem; do [[ ! -e "$keys/$f" ]] || { echo 'Existing release keys detected; refusing overwrite';exit 1; }; done
tmp=$(mktemp -d "$keys/.init.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
for kind in app ota; do
 openssl req -new -newkey rsa:3072 -nodes -x509 -days 10000 -subj "/CN=DroidCore Generic ${kind} Release/O=DroidCore Project" -keyout "$tmp/$kind.pem" -out "$tmp/$kind.x509.pem" >/dev/null 2>&1
 openssl pkcs8 -topk8 -nocrypt -in "$tmp/$kind.pem" -outform DER -out "$tmp/$kind.pk8"
done
for kind in app ota; do install -m600 "$tmp/$kind.pk8" "$keys/$kind.pk8"; install -m600 "$tmp/$kind.x509.pem" "$keys/$kind.x509.pem"; done
echo 'Separate generic application and recovery signing keys initialized locally.'

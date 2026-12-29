# Invoked by the static recovery updater. User-data and boot partitions are never written.
set -eu
OUT="$1"; WORK="$2"; MODE="$3"
ui() { printf 'ui_print %s\nui_print\n' "$*" > "/proc/self/fd/$OUT" 2>/dev/null || echo "$*"; }
fail() { ui "ERROR: $*"; exit 1; }
OWN=0; MOUNT=''; A=''; ST1=''; ST2=''; BAK1=''; REPLACED1=0; NEW1=0; NEW2=0; SUCCESS=0
cleanup() {
 code=$?; trap - 0
 if [ "$SUCCESS" = 0 ] && [ -n "$A" ]; then
  [ "$NEW1" = 0 ] || rm -f "$A/DroidCoreServices/DroidCoreServices.apk"; [ "$NEW1" = 0 ] || rmdir "$A/DroidCoreServices" 2>/dev/null || :
  [ "$NEW2" = 0 ] || rm -f "$A/DroidCoreQuikMenu/DroidCoreQuikMenu.apk"; [ "$NEW2" = 0 ] || rmdir "$A/DroidCoreQuikMenu" 2>/dev/null || :
 fi
 if [ "$SUCCESS" = 0 ] && [ "$REPLACED1" = 1 ]; then
  if mv -f "$BAK1/DroidCoreServices.apk" "$A/DroidCoreServices/DroidCoreServices.apk"; then REPLACED1=0; else ui 'Rollback failed; original APK retained in backup. Do not remove it.'; code=1; fi
 fi
 if [ -n "$BAK1" ] && { [ "$SUCCESS" = 1 ] || [ "$REPLACED1" = 0 ]; }; then rm -f "$BAK1/DroidCoreServices.apk"; rmdir "$BAK1" 2>/dev/null || :; fi
 if [ -n "$ST1" ]; then rm -f "$ST1/DroidCoreServices.apk"; rmdir "$ST1" 2>/dev/null || :; fi
 if [ -n "$ST2" ]; then rm -f "$ST2/DroidCoreQuikMenu.apk"; rmdir "$ST2" 2>/dev/null || :; fi
 if [ "$OWN" = 1 ]; then sync; umount "$MOUNT" || { ui 'Warning: recovery could not unmount system; reboot only after checking recovery log.'; code=1; }; fi
 exit "$code"
}
trap cleanup 0
ui "DroidCore Lineage add-on @VERSION@ ($MODE)"
case "$MODE" in preflight|install) ;; *) fail 'Invalid updater mode';; esac
for cmd in getprop dd od readlink grep tail cut mount umount sha256sum df mktemp cp chmod chown chcon mv sync; do command -v "$cmd" >/dev/null 2>&1 || fail "Recovery missing $cmd"; done
# The builder injects only a digest for private packages. An empty digest is reserved for explicit release builds.
BUILD_CHANNEL='@BUILD_CHANNEL@'
EXPECTED_DEVICE_HASHES='@DEVICE_HASHES@'
APPROVED_PREVIOUS_DCS='@PREVIOUS_DCS_HASH@'
case "$BUILD_CHANNEL" in
 pdb)
  [ -n "$EXPECTED_DEVICE_HASHES" ] || fail 'Invalid PDB build authorization'
  SERIAL="$(getprop ro.boot.serialno)"; [ -n "$SERIAL" ] || SERIAL="$(getprop ro.serialno)"
  [ -n "$SERIAL" ] || fail 'Cannot determine device ID'
  ACTUAL_HASH="$(printf '%s' "$SERIAL" | sha256sum | cut -d' ' -f1)"
  MATCH=0; for allowed in $EXPECTED_DEVICE_HASHES; do [ "${#allowed}" = 64 ] || fail 'Invalid PDB allowlist'; [ "$ACTUAL_HASH" != "$allowed" ] || MATCH=1; done
  [ "$MATCH" = 1 ] || fail 'ERROR: deviceId did not match requiredId. {Errno.2}'
  ui 'PDB device authorization passed.' ;;
 release)
  [ -z "$EXPECTED_DEVICE_HASHES" ] || fail 'Invalid release build metadata'
  ui 'Release build: device ID not restricted.' ;;
 *) fail 'Unrecognized build channel';;
esac
DEVICE="$(getprop ro.product.device)"; BUILDDEVICE="$(getprop ro.build.product)"
case "$DEVICE:$BUILDDEVICE" in onclite:*|onc:*|*:onclite|*:onc) ;; *) fail "This preview targets Redmi 7/Y3 onclite/onc only; detected $DEVICE";; esac
[ "$(getprop ro.boot.dynamic_partitions)" != true ] || fail 'Dynamic partition layouts are not supported by this preview'
[ -z "$(getprop ro.boot.slot_suffix)" ] || fail 'A/B layouts are not supported by this preview'
if [ "$(getprop ro.boot.flash.locked)" != 0 ] && [ "$(getprop ro.boot.verifiedbootstate)" != orange ]; then fail 'Cannot confirm an unlocked bootloader'; fi
# Use only the named device partitions and read vbmeta, never write it.
SYS=''; VBM=''
for p in /dev/block/by-name/system /dev/block/bootdevice/by-name/system; do if [ -b "$p" ]; then SYS="$(readlink -f "$p")"; break; fi; done
for p in /dev/block/by-name/vbmeta /dev/block/bootdevice/by-name/vbmeta; do if [ -b "$p" ]; then VBM="$(readlink -f "$p")"; break; fi; done
[ -n "$SYS" ] && [ -b "$SYS" ] || fail 'System block device not found'
[ -n "$VBM" ] && [ -b "$VBM" ] || fail 'Cannot verify vbmeta safety'
[ "$(dd if="$VBM" bs=4 count=1 2>/dev/null)" = AVB0 ] || fail 'Unrecognized vbmeta header'
# AVB header flags, offset 120; bit 0 is HASHTREE_DISABLED. Never alter AVB.
set -- $(od -An -tu1 -j120 -N4 "$VBM")
[ "$#" = 4 ] && [ "$1" = 0 ] && [ "$2" = 0 ] && [ "$3" = 0 ] || fail 'Invalid vbmeta flags'
case "$4" in 1|3) ;; *) fail 'System hashtree verification is not already disabled; will not modify system';; esac
# Verify embedded APK payloads before any mount operation.
(cd "$WORK" && sha256sum -c SHA256SUMS >/dev/null) || fail 'Payload integrity check failed'
# Reuse an existing ext4 system mount, but never remount a recovery-owned mount.
OPTS=''; COUNT=0
while read -r dev target fs opts ignored; do
 [ -b "$dev" ] || continue
 [ "$(readlink -f "$dev")" = "$SYS" ] || continue
 COUNT=$((COUNT+1)); MOUNT="$target"; OPTS="$opts"; [ "$fs" = ext4 ] || fail 'System filesystem is not ext4'
done < /proc/mounts
[ "$COUNT" -le 1 ] || fail 'Ambiguous system mount'
if [ "$COUNT" = 0 ]; then
 MOUNT="$WORK/system"; mkdir -p "$MOUNT"; mount -t ext4 -o ro,noload "$SYS" "$MOUNT" || fail 'Could not mount system read-only'; OWN=1; OPTS=ro
fi
select_system() {
 SYSTEM=''
 for candidate in "$MOUNT/system" "$MOUNT"; do if [ -d "$candidate/app" ] && [ ! -L "$candidate/app" ]; then SYSTEM="$candidate"; break; fi; done
 [ -n "$SYSTEM" ] || fail 'Could not identify installed system app directory'
 A="$SYSTEM/app"
 VERSION=''
 for f in "$SYSTEM/build.prop" "$SYSTEM/product/etc/build.prop" "$SYSTEM/product/build.prop" "$SYSTEM/system_ext/etc/build.prop"; do
  if [ -f "$f" ]; then v=$(grep '^ro.lineage.version=' "$f" | head -n1 | cut -d= -f2- || :); [ -z "$v" ] || { VERSION="$v"; break; }; fi
 done
 case "$VERSION" in 18|18.*|18-*|19|19.*|19-*|20|20.*|20-*|21|21.*|21-*|22|22.*|22-*|23|23.*|23-*|24|24.*|24-*) ;; *) fail "Installed LineageOS 18–24 not confirmed: $VERSION";; esac
}
select_system; ui "Detected LineageOS $VERSION on $DEVICE; legacy ext4 partition."
validate_dest() {
 dir="$A/$1"; apk="$dir/$1.apk"; expected="$2"; prior="${3:-}"
 [ ! -L "$dir" ] || fail "Existing $1 path is a symlink"
 if [ -e "$dir" ]; then
  [ -d "$dir" ] && [ -f "$apk" ] && [ ! -L "$apk" ] || fail "Unknown existing $1 directory"
  actual="$(sha256sum "$apk" | cut -d' ' -f1)"; { [ "$actual" = "$expected" ] || { [ -n "$prior" ] && [ "$actual" = "$prior" ]; }; } || fail "Different $1 build already exists; refusing to overwrite"
 fi
}
H1=$(sha256sum "$WORK/DroidCoreServices.apk" | cut -d' ' -f1); H2=$(sha256sum "$WORK/DroidCoreQuikMenu.apk" | cut -d' ' -f1)
validate_dest DroidCoreServices "$H1" "$APPROVED_PREVIOUS_DCS"; validate_dest DroidCoreQuikMenu "$H2"
set -- $(df -k "$A" | tail -n 1); [ "$#" -ge 5 ] || fail 'Cannot parse free space'; FREE="$4"; case "$FREE" in ''|*[!0-9]*) fail 'Cannot determine free space';; esac
[ "$FREE" -ge 2048 ] || fail 'System partition lacks safe free space'
ui "System free space: ${FREE} KiB; package hashes verified."
if [ "$MODE" = preflight ]; then
 if [ "$OWN" = 0 ]; then case ",$OPTS," in *,rw,*) ;; *) fail 'Existing system mount is read-only. Install would stop.';; esac; fi
 ui 'Preflight passed. No system files changed.'; SUCCESS=1; exit 0
fi
if [ "$OWN" = 1 ]; then
 umount "$MOUNT" || fail 'Could not release read-only test mount'; OWN=0
 mount -t ext4 -o rw "$SYS" "$MOUNT" || fail 'Could not mount ext4 system writable'; OWN=1
 select_system; validate_dest DroidCoreServices "$H1" "$APPROVED_PREVIOUS_DCS"; validate_dest DroidCoreQuikMenu "$H2"
else
 case ",$OPTS," in *,rw,*) ;; *) fail 'Existing system mount is read-only; refusing remount';; esac
fi
# Stage on the same filesystem; only the exact approved prior DCS build can be atomically replaced.
stage() { name="$1"; temp="$2"; expected="$3"; cp "$WORK/$name.apk" "$temp/$name.apk" || return 1; chown 0:0 "$temp" "$temp/$name.apk" || return 1; chmod 755 "$temp" || return 1; chmod 644 "$temp/$name.apk" || return 1; chcon u:object_r:system_file:s0 "$temp" "$temp/$name.apk" || return 1; [ "$(sha256sum "$temp/$name.apk" | cut -d' ' -f1)" = "$expected" ]; }
if [ ! -e "$A/DroidCoreServices" ]; then ST1=$(mktemp -d "$A/.dcs-stage.XXXXXX"); stage DroidCoreServices "$ST1" "$H1" || fail 'DCS staging failed (no existing app changed)'; elif [ "$(sha256sum "$A/DroidCoreServices/DroidCoreServices.apk" | cut -d' ' -f1)" != "$H1" ]; then
 validate_dest DroidCoreServices "$H1" "$APPROVED_PREVIOUS_DCS"
 [ -n "$APPROVED_PREVIOUS_DCS" ] || fail 'No approved previous build'
 ST1=$(mktemp -d "$A/.dcs-stage.XXXXXX"); stage DroidCoreServices "$ST1" "$H1" || fail 'DCS update staging failed'
 BAK1=$(mktemp -d "$A/.dcs-backup.XXXXXX"); cp "$A/DroidCoreServices/DroidCoreServices.apk" "$BAK1/DroidCoreServices.apk" || fail 'DCS backup failed'; chmod 644 "$BAK1/DroidCoreServices.apk"; chown 0:0 "$BAK1/DroidCoreServices.apk"; chcon u:object_r:system_file:s0 "$BAK1/DroidCoreServices.apk" || fail 'DCS backup label failed'; [ "$(sha256sum "$BAK1/DroidCoreServices.apk" | cut -d' ' -f1)" = "$APPROVED_PREVIOUS_DCS" ] || fail 'DCS backup integrity mismatch'
 REPLACED1=1; mv -f "$ST1/DroidCoreServices.apk" "$A/DroidCoreServices/DroidCoreServices.apk" || fail 'DCS atomic update failed'; rmdir "$ST1" || :; ST1=''; ui 'DCS upgraded from the approved previous signed build.'
fi
if [ ! -e "$A/DroidCoreQuikMenu" ]; then ST2=$(mktemp -d "$A/.quik-stage.XXXXXX"); stage DroidCoreQuikMenu "$ST2" "$H2" || fail 'QuikMenu staging failed (no existing app changed)'; fi
if [ -n "$ST1" ]; then [ ! -e "$A/DroidCoreServices" ] || fail 'Unexpected existing DCS destination'; mv "$ST1" "$A/DroidCoreServices" || fail 'DCS move failed'; NEW1=1; ST1=''; fi
if [ -n "$ST2" ]; then [ ! -e "$A/DroidCoreQuikMenu" ] || fail 'Unexpected existing QuikMenu destination'; mv "$ST2" "$A/DroidCoreQuikMenu" || fail 'QuikMenu move failed'; NEW2=1; ST2=''; fi
validate_dest DroidCoreServices "$H1"; validate_dest DroidCoreQuikMenu "$H2"; sync; SUCCESS=1
ui 'DroidCore Services installed as a hidden system app; its native Settings tile is registered. QuikMenu is installed. No boot, vbmeta, vendor, recovery, or data writes. Reboot to Android and test.'

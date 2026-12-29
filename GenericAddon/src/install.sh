# Invoked by the static recovery updater. User-data and boot partitions are never written.
set -eu
OUT="$1"; WORK="$2"; MODE="$3"
ui() { printf 'ui_print %s\nui_print\n' "$*" >&"$OUT" 2>/dev/null || echo "$*"; }
fail() { ui "ERROR: $*"; exit 1; }
OWN=0; MOUNT=''; A=''; ST1=''; ST2=''; BAK1=''; REPLACED1=0; NEW1=0; NEW2=0; SUCCESS=0; RM1=''; RM2=''
cleanup() {
 code=$?; trap - 0
 # Removal moves only validated package directories. If either move fails, restore both.
 for package in DroidCoreServices DroidCoreQuikMenu; do
  case "$package" in DroidCoreServices) removed="$RM1";; DroidCoreQuikMenu) removed="$RM2";; esac
  [ -n "$removed" ] || continue
  if [ -d "$removed/$package" ]; then
   if [ "$SUCCESS" = 1 ]; then
    rm -f "$removed/$package/$package.apk" && rmdir "$removed/$package" || { ui "Warning: original package retained in $removed"; code=1; }
   else
    mv "$removed/$package" "$A/$package" || { ui "Rollback failed; original $package retained in $removed. Do not remove it."; code=1; }
   fi
  fi
  rmdir "$removed" 2>/dev/null || :
 done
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
ui "DroidCore Generic Lineage add-on @VERSION@ ($MODE)"
case "$MODE" in preflight|install|remove) ;; *) fail 'Invalid updater mode';; esac
for cmd in getprop dd od readlink grep tail cut mount umount sha256sum df mktemp cp chmod chown chcon mv sync; do command -v "$cmd" >/dev/null 2>&1 || fail "Recovery missing $cmd"; done
# Generic release only. This package never changes bootloader/AVB flags, logical
# partition metadata, snapshot state, encryption, or slot selection.
[ '@BUILD_CHANNEL@' = release ] || fail 'Generic package is not a Release Build'
APPROVED_PREVIOUS_DCS=''
APPROVED_PREVIOUS_QUIK=''
for cmd in blkid blockdev uname; do command -v "$cmd" >/dev/null 2>&1 || fail "Recovery missing $cmd"; done
[ "$(id -u)" = 0 ] || fail 'Run this only in recovery'
case "$(uname -m)" in aarch64|armv7l|armv8l|x86_64|i686|i386|riscv64) ;; *) fail 'Unrecognized recovery ABI';; esac
DEVICE="$(getprop ro.product.device)"; [ -n "$DEVICE" ] || DEVICE="$(getprop ro.build.product)"
[ -n "$DEVICE" ] || fail 'Cannot identify device'
LOCK="$(getprop ro.boot.flash.locked)"; VERIFIED="$(getprop ro.boot.verifiedbootstate)"
case "$LOCK:$VERIFIED" in 0:*|:orange) ;; *) fail 'Cannot confirm an unlocked bootloader';; esac
SLOT="$(getprop ro.boot.slot_suffix)"; SHORT="$(getprop ro.boot.slot)"
case "$SHORT" in ''|a|b) ;; *) fail 'Invalid boot slot';; esac
case "$SLOT" in ''|_a|_b) ;; *) fail 'Invalid boot slot suffix';; esac
if [ -z "$SLOT" ] && [ -n "$SHORT" ]; then SLOT="_$SHORT"; fi
if [ -n "$SHORT" ] && [ "$SLOT" != "_$SHORT" ]; then fail 'Conflicting slot properties'; fi
if [ -z "$SLOT" ] && [ "$(getprop ro.build.ab_update)" = true ]; then fail 'A/B device without confirmed active slot'; fi
if [ -n "$SLOT" ] && command -v bootctl >/dev/null 2>&1; then
 if CURRENT="$(bootctl get-current-slot 2>/dev/null)"; then
  case "$SLOT:$CURRENT" in _a:0|_b:1) ;; *) fail 'Recovery slot does not match boot control';; esac
 fi
fi
# Resolve only exact current-slot names, never fall back to another slot.
resolve_block() {
 FOUND=''
 for p in "$@"; do
  [ -b "$p" ] || continue
  v="$(readlink -f "$p")"; [ -b "$v" ] || fail 'Invalid partition mapping'
  [ -z "$FOUND" ] || [ "$FOUND" = "$v" ] || fail 'Ambiguous partition mapping'
  FOUND="$v"
 done
}
resolve_block "/dev/block/mapper/system$SLOT"; SYS="$FOUND"; LAYOUT=static
if [ -n "$SYS" ]; then LAYOUT=dynamic; fi
if [ "$(getprop ro.boot.dynamic_partitions)" = true ] || [ -b /dev/block/by-name/super ] || [ -b /dev/block/bootdevice/by-name/super ]; then
 [ "$LAYOUT" = dynamic ] || fail 'Dynamic system is not mapped by recovery; no partition writes'
fi
if [ -z "$SYS" ]; then
 resolve_block "/dev/block/by-name/system$SLOT" "/dev/block/bootdevice/by-name/system$SLOT"
 SYS="$FOUND"
fi
[ -n "$SYS" ] || fail 'No exact system partition for current slot'
if [ "$LAYOUT" = dynamic ] && [ -n "$SLOT" ] || [ "$(getprop ro.virtual_ab.enabled)" = true ]; then
 command -v bootctl >/dev/null 2>&1 || fail 'Cannot verify snapshot merge state'
 MERGE="$(bootctl get-snapshot-merge-status 2>/dev/null)" || fail 'Cannot verify snapshot merge state'
 case "$MERGE" in none|NONE) ;; *) fail "Snapshot state not idle ($MERGE); finish OTA and boot first";; esac
fi
ui "Device $DEVICE, layout $LAYOUT, slot ${SLOT:-single}, system $SYS"
TYPE="$(blkid "$SYS" 2>/dev/null)" || fail 'Cannot identify system filesystem'
case "$TYPE" in *'TYPE="erofs"'*) fail 'EROFS is read-only. Use existing-Magisk module or ROM integration.';; *'TYPE="ext4"'*) ;; *) fail 'System is not ext4';; esac
[ "$(blockdev --getro "$SYS" 2>/dev/null)" = 0 ] || fail 'System block mapping is read-only. No block flags changed; use module or ROM integration.'
resolve_block "/dev/block/by-name/vbmeta$SLOT" "/dev/block/bootdevice/by-name/vbmeta$SLOT"; VBM="$FOUND"
[ -n "$VBM" ] || fail 'Cannot verify vbmeta safety; use module or ROM integration'
[ "$(dd if="$VBM" bs=4 count=1 2>/dev/null)" = AVB0 ] || fail 'Unrecognized vbmeta header'
set -- $(od -An -tu1 -j120 -N4 "$VBM")
[ "$#" = 4 ] && [ "$1" = 0 ] && [ "$2" = 0 ] && [ "$3" = 0 ] || fail 'Invalid vbmeta flags'
case "$4" in 1|3) ;; *) fail 'System hashtree verification is enabled; no AVB modifications performed';; esac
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
 for candidate in "$MOUNT/system" "$MOUNT"; do if [ -d "$candidate/app" ] && [ ! -L "$candidate" ] && [ ! -L "$candidate/app" ]; then SYSTEM="$candidate"; break; fi; done
 [ -n "$SYSTEM" ] || fail 'Could not identify installed system app directory'
 A="$SYSTEM/app"
 VERSION=''
 for f in "$SYSTEM/build.prop" "$SYSTEM/product/etc/build.prop" "$SYSTEM/product/build.prop" "$SYSTEM/system_ext/etc/build.prop"; do
  if [ -f "$f" ]; then v=$(grep '^ro.lineage.version=' "$f" | head -n1 | cut -d= -f2- || :); [ -z "$v" ] || { VERSION="$v"; break; }; fi
 done
 case "$VERSION" in 18|18.*|18-*|19|19.*|19-*|20|20.*|20-*|21|21.*|21-*|22|22.*|22-*|23|23.*|23-*|24|24.*|24-*) ;; *) fail "Installed LineageOS 18–24 not confirmed: $VERSION";; esac
 SDK=''
 for f in "$SYSTEM/build.prop" "$SYSTEM/etc/build.prop"; do
  if [ -f "$f" ]; then SDK="$(grep '^ro.build.version.sdk=' "$f" | head -n1 | cut -d= -f2- || :)"; [ -z "$SDK" ] || break; fi
 done
 case "$SDK" in 30|31|32|33|34|35|36|37) ;; *) fail "Unsupported or unknown Android SDK: $SDK";; esac
}
select_system; ui "Detected LineageOS $VERSION on $DEVICE; verified ext4 partition."
validate_dest() {
 dir="$A/$1"; apk="$dir/$1.apk"; expected="$2"; prior="${3:-}"
 [ ! -L "$dir" ] || fail "Existing $1 path is a symlink"
 if [ -e "$dir" ]; then
  [ -d "$dir" ] && [ -f "$apk" ] && [ ! -L "$apk" ] || fail "Unknown existing $1 directory"
  actual="$(sha256sum "$apk" | cut -d' ' -f1)"; { [ "$actual" = "$expected" ] || { [ -n "$prior" ] && [ "$actual" = "$prior" ]; }; } || fail "Different $1 build already exists; refusing to overwrite"
 fi
}
H1=$(sha256sum "$WORK/DroidCoreServices.apk" | cut -d' ' -f1); H2=$(sha256sum "$WORK/DroidCoreQuikMenu.apk" | cut -d' ' -f1)
validate_remove() {
 name="$1"; validate_dest "$name" "$2" "${3:-}"; dir="$A/$name"
 [ -d "$dir" ] || return 0
 # Unknown files, hidden entries and symlinks are never removed.
 for f in "$dir"/* "$dir"/.[!.]* "$dir"/..?*; do
  [ -e "$f" ] || [ -L "$f" ] || continue
  [ "$f" = "$dir/$name.apk" ] && [ -f "$f" ] && [ ! -L "$f" ] || fail "Unrecognized files in $name; refusing removal"
 done
}
check_apps() {
 if [ "$MODE" = remove ]; then
  validate_remove DroidCoreServices "$H1" "$APPROVED_PREVIOUS_DCS"; validate_remove DroidCoreQuikMenu "$H2" "$APPROVED_PREVIOUS_QUIK"
 else
  validate_dest DroidCoreServices "$H1" "$APPROVED_PREVIOUS_DCS"; validate_dest DroidCoreQuikMenu "$H2"
 fi
}
check_apps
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
 select_system; check_apps
else
 case ",$OPTS," in *,rw,*) ;; *) fail 'Existing system mount is read-only; refusing remount';; esac
fi
# Owner manually flashes this separate signed removal package after DCS revocation.
if [ "$MODE" = remove ]; then
 check_apps
 if [ -d "$A/DroidCoreServices" ]; then
  RM1=$(mktemp -d "$A/.dcs-remove.XXXXXX"); mv "$A/DroidCoreServices" "$RM1/DroidCoreServices" || fail 'DCS removal move failed'
 fi
 if [ -d "$A/DroidCoreQuikMenu" ]; then
  RM2=$(mktemp -d "$A/.quik-remove.XXXXXX"); mv "$A/DroidCoreQuikMenu" "$RM2/DroidCoreQuikMenu" || fail 'QuikMenu removal move failed'
 fi
 [ ! -e "$A/DroidCoreServices" ] && [ ! -e "$A/DroidCoreQuikMenu" ] || fail 'Removal verification failed'
 sync; SUCCESS=1; ui 'Matching DroidCore system APKs removed. Android credentials, boot, recovery, vendor and user data were not modified.'; exit 0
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

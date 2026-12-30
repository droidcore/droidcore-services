# Invoked by the static recovery updater. User-data and boot partitions are never written.
set -eu
OUT="$1"; WORK="$2"; MODE="$3"
# TWRP hands over numbers such as 26, and Android's shell only accepts one digit after >&.
ui() { printf 'ui_print %s\nui_print\n' "$*" 2>/dev/null >> "/proc/self/fd/$OUT" || echo "$*"; }
fail() { ui "ERROR: $*"; exit 1; }
SELF=0; MOUNT=''; A=''; RW=0; SETRW=0; STAGE=''; BACK=''; NEW=''; REPOS=''; NEWREPOS=0; NEWDIR=0; SUCCESS=0
# QuikMenu came with releases up to 0.2.2. Installing now removes it.
NAMES='DroidCoreServices DroidCoreQuikMenu'
# Deletes only the two known paths below a private work directory.
discard() {
 for name in $NAMES; do rm -f "$1/$name/$name.apk"; rmdir "$1/$name" 2>/dev/null || :; done
 rmdir "$1" 2>/dev/null
}
cleanup() {
 code=$?; trap - 0
 if [ "$SUCCESS" = 0 ]; then
  if [ "$NEWREPOS" = 1 ]; then rm -f "$REPOS"; fi
  if [ "$NEWDIR" = 1 ]; then rmdir "${REPOS%/*}" 2>/dev/null || :; fi
  for name in $NEW; do rm -f "$A/$name/$name.apk"; rmdir "$A/$name" 2>/dev/null || :; done
  [ -z "$BACK" ] || for name in $NAMES; do
   [ -d "$BACK/$name" ] || continue
   mv "$BACK/$name" "$A/$name" || { ui "Rollback failed; original $name kept in $BACK. Do not remove it."; code=1; }
  done
  [ -z "$BACK" ] || rmdir "$BACK" 2>/dev/null || :
 elif [ -n "$BACK" ]; then discard "$BACK" || { ui "Warning: old files kept in $BACK"; code=1; }
 fi
 [ -z "$STAGE" ] || discard "$STAGE" || :
 if [ "$SELF" = 1 ]; then
  sync
  # Leave the system as recovery had it.
  if [ "$RW" = 1 ]; then mount -t ext4 -o remount,ro "$SYS" "$MOUNT" 2>/dev/null || :; fi
  umount "$MOUNT" || { ui 'Warning: could not unmount system. Reboot recovery before flashing anything else.'; code=1; }
  [ "$SETRW" = 0 ] || blockdev --setro "$SYS" || :
 fi
 exit "$code"
}
trap cleanup 0
ui "DroidCore Generic Lineage add-on @VERSION@ ($MODE)"
case "$MODE" in preflight|install|remove) ;; *) fail 'Invalid updater mode';; esac
for cmd in getprop dd od readlink grep tail head cut cat mount umount sha256sum df mktemp cp chmod chown chcon mv sync id uname blockdev; do command -v "$cmd" >/dev/null 2>&1 || fail "Recovery missing $cmd"; done
# Generic release only. This package never changes bootloader/AVB flags, logical
# partition metadata, snapshot state, encryption, or slot selection.
[ '@BUILD_CHANNEL@' = release ] || fail 'Generic package is not a Release Build'
APPROVED_PREVIOUS_DCS=''
APPROVED_PREVIOUS_QUIK=''
[ "$(id -u)" = 0 ] || fail 'Run this only in recovery'
case "$(uname -m)" in aarch64|armv7l|armv8l|x86_64|i686|i386|riscv64) ;; *) fail 'Unrecognized recovery ABI';; esac
DEVICE="$(getprop ro.product.device)"; [ -n "$DEVICE" ] || DEVICE="$(getprop ro.build.product)"
[ -n "$DEVICE" ] || fail 'Cannot identify device'
# Some recoveries rewrite these properties, so what the bootloader told the kernel comes first.
boot_value() {
 value=''
 for word in $(cat /proc/cmdline 2>/dev/null); do case "$word" in "androidboot.$1="*) value="${word#*=}";; esac; done
 if [ -z "$value" ] && [ -r /proc/bootconfig ]; then value="$(grep "^androidboot.$1 = " /proc/bootconfig | head -n1 | cut -d'"' -f2)" || :; fi
 [ -n "$value" ] || value="$(getprop "ro.boot.$1")"
 printf '%s' "$value"
}
LOCK="$(boot_value flash.locked)"; VERIFIED="$(boot_value verifiedbootstate)"
# Phones from before verified boot report neither value. They are checked again below.
case "$LOCK:$VERIFIED" in 0:*|:orange) OLD=0;; :) OLD=1;; *) fail 'Cannot confirm an unlocked bootloader';; esac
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
# Prints bytes of a file or partition in octal, such as "123 357". Every recovery's od knows -b.
bytes() { dd if="$1" bs=1 skip="$2" count="$3" 2>/dev/null | od -b | { read -r position values; echo $values; }; }
number() { digits="$1"; low="${digits#??}"; high="${digits%??}"; middle="${digits#?}"; middle="${middle%?}"; echo $((high * 64 + middle * 8 + low)); }
# The name is a fixed word plus the slot. Older phones only have the platform paths.
resolve_name() { resolve_block "/dev/block/by-name/$1" "/dev/block/bootdevice/by-name/$1" /dev/block/platform/*/by-name/"$1" /dev/block/platform/*/*/by-name/"$1"; }
resolve_block "/dev/block/mapper/system$SLOT"; SYS="$FOUND"; LAYOUT=static
if [ -n "$SYS" ]; then LAYOUT=dynamic; fi
if [ "$(getprop ro.boot.dynamic_partitions)" = true ] || [ -b /dev/block/by-name/super ] || [ -b /dev/block/bootdevice/by-name/super ]; then
 [ "$LAYOUT" = dynamic ] || fail 'Dynamic system is not mapped by recovery; no partition writes'
fi
if [ -z "$SYS" ]; then
 resolve_name "system$SLOT"
 SYS="$FOUND"
fi
[ -n "$SYS" ] || fail 'No exact system partition for current slot'
# The update engine keeps its state in the metadata partition. Field 1 is written only while an update is pending.
metadata_idle() {
 for node in /dev/block/mapper/*-cow /dev/block/mapper/*-cow-img /dev/block/mapper/*-base /dev/block/mapper/*-src; do [ ! -e "$node" ] || return 1; done
 dir=''; own=0
 while read -r dev target rest; do [ "$target" != /metadata ] || dir=/metadata; done < /proc/mounts
 if [ -z "$dir" ]; then
  resolve_name metadata
  [ -n "$FOUND" ] || return 1
  dir="$WORK/metadata"; mkdir -p "$dir"
  mount -t ext4 -o ro "$FOUND" "$dir" 2>/dev/null || mount -t f2fs -o ro "$FOUND" "$dir" 2>/dev/null || { rmdir "$dir"; return 1; }
  own=1
 fi
 idle=0
 if [ -s "$dir/ota/state" ]; then case "$(bytes "$dir/ota/state" 0 1)" in 010) idle=1;; esac; fi
 if [ "$own" = 1 ]; then umount "$dir" && rmdir "$dir" || return 1; fi
 return "$idle"
}
if [ "$LAYOUT" = dynamic ] && [ -n "$SLOT" ] || [ "$(getprop ro.virtual_ab.enabled)" = true ]; then
 MERGE=''
 if command -v bootctl >/dev/null 2>&1; then MERGE="$(bootctl get-snapshot-merge-status 2>/dev/null)" || MERGE=''; fi
 case "$MERGE" in
  none|NONE) ;;
  '') metadata_idle || fail 'A system update may still be pending. Start Android once, then try again';;
  *) fail "Snapshot state not idle ($MERGE); finish OTA and boot first";;
 esac
fi
ui "Device $DEVICE, layout $LAYOUT, slot ${SLOT:-single}, system $SYS"
# Recoveries rarely ship blkid, so the superblock is read directly.
if [ "$(bytes "$SYS" 1024 4)" = '342 341 365 340' ]; then fail 'EROFS is read-only. Use the Magisk module, if this phone has Magisk.'; fi
[ "$(bytes "$SYS" 1080 2)" = '123 357' ] || fail 'System is not ext4'
# Shared blocks (read-only compatible flag 0x4000) cannot be written.
case "$(bytes "$SYS" 1125 1)" in 1??|3??) fail 'System uses shared blocks and cannot be written. Use the Magisk module, if this phone has Magisk.';; esac
READONLY="$(blockdev --getro "$SYS" 2>/dev/null)" || fail 'Cannot read system block state'
[ "$READONLY" = 0 ] || [ "$LAYOUT" = dynamic ] || fail 'System partition is read-only'
resolve_name "vbmeta$SLOT"; VBM="$FOUND"
if [ -n "$VBM" ]; then
 [ "$OLD" = 0 ] || fail 'Cannot confirm an unlocked bootloader'
 [ "$(bytes "$VBM" 0 4)" = '101 126 102 060' ] || fail 'Unrecognized vbmeta header'
 case "$(bytes "$VBM" 120 4)" in '000 000 000 001'|'000 000 000 002'|'000 000 000 003') ;; *) fail 'System hashtree verification is enabled; no AVB modifications performed';; esac
else
 # Older phones have no vbmeta. Their verity data, if any, directly follows the filesystem.
 [ "$LAYOUT" = static ] && [ -z "$(getprop ro.boot.vbmeta.digest)" ] || fail 'Cannot verify vbmeta safety; use the Magisk module, if this phone has Magisk'
 set -- $(bytes "$SYS" 1028 4) $(bytes "$SYS" 1048 1)
 [ "$#" = 5 ] || fail 'Cannot read system size'
 KIB=$((($(number "$1") + $(number "$2") * 256 + $(number "$3") * 65536 + $(number "$4") * 16777216) << $(number "$5")))
 case "$(dd if="$SYS" bs=1024 skip="$KIB" count=1 2>/dev/null | od -b | { read -r position values; echo $values; })" in '001 260 001 260'*) false;; esac || fail 'System verification (dm-verity) is enabled; nothing was changed'
fi
# Verify embedded APK payloads before any mount operation.
(cd "$WORK" && sha256sum -c SHA256SUMS >/dev/null) || fail 'Payload integrity check failed'
# Work in a private mount, whatever recovery has mounted already. Same options as an existing mount, or Linux refuses.
WAS_RW=0
while read -r dev target fs opts rest; do
 [ -b "$dev" ] && [ "$(readlink -f "$dev")" = "$SYS" ] || continue
 case ",$opts," in *,rw,*) WAS_RW=1;; esac
done < /proc/mounts
MOUNT="$WORK/system"; mkdir -p "$MOUNT"
if [ "$WAS_RW" = 1 ]; then mount -t ext4 "$SYS" "$MOUNT" || fail 'Could not open the mounted system'
elif [ "$MODE" = preflight ] && mount -t ext4 -o ro,noload "$SYS" "$MOUNT" 2>/dev/null; then :
else mount -t ext4 -o ro "$SYS" "$MOUNT" || fail 'Could not mount system read-only'; fi
SELF=1
select_system() {
 SYSTEM=''
 for candidate in "$MOUNT/system" "$MOUNT"; do if [ -d "$candidate/app" ] && [ ! -L "$candidate" ] && [ ! -L "$candidate/app" ]; then SYSTEM="$candidate"; break; fi; done
 [ -n "$SYSTEM" ] || fail 'Could not identify installed system app directory'
 A="$SYSTEM/app"
 VERSION=''
 for f in "$SYSTEM/build.prop" "$SYSTEM/product/etc/build.prop" "$SYSTEM/product/build.prop" "$SYSTEM/system_ext/etc/build.prop" "$SYSTEM/etc/prop.default"; do
  if [ -f "$f" ]; then v=$(grep '^ro.lineage.version=' "$f" | head -n1 | cut -d= -f2- || :); [ -z "$v" ] || { VERSION="$v"; break; }; fi
 done
 case "$VERSION" in 17.1|17.1-*|18|18.*|18-*|19|19.*|19-*|20|20.*|20-*|21|21.*|21-*|22|22.*|22-*|23|23.*|23-*|24|24.*|24-*) ;; *) fail "Installed LineageOS 17.1–24 not confirmed: $VERSION";; esac
 SDK=''
 for f in "$SYSTEM/build.prop" "$SYSTEM/etc/build.prop"; do
  if [ -f "$f" ]; then SDK="$(grep '^ro.build.version.sdk=' "$f" | head -n1 | cut -d= -f2- || :)"; [ -z "$SDK" ] || break; fi
 done
 case "$SDK" in 29|30|31|32|33|34|35|36|37) ;; *) fail "Unsupported or unknown Android SDK: $SDK";; esac
}
select_system; ui "Detected LineageOS $VERSION on $DEVICE; verified ext4 partition."
H1=$(sha256sum "$WORK/DroidCoreServices.apk" | cut -d' ' -f1)
hash_of() { sha256sum "$1" | cut -d' ' -f1; }
# F-Droid reads this list when it starts for the first time. A list from the phone's own build stays as it is.
REPOS="$SYSTEM/etc/fdroid/additional_repos.json"; REPOSTATE=absent
if [ -L "$SYSTEM/etc" ] || [ -L "${REPOS%/*}" ] || [ -L "$REPOS" ]; then REPOSTATE=other
elif [ -e "$REPOS" ]; then if [ -f "$REPOS" ] && [ "$(hash_of "$REPOS")" = "$(hash_of "$WORK/additional_repos.json")" ]; then REPOSTATE=same; else REPOSTATE=other; fi; fi
[ "$REPOSTATE" != other ] || ui 'This phone already has its own F-Droid repository list. It stays as it is.'
# Sets STATE to absent, same or earlier. Anything DroidCore did not install stops here.
inspect() {
 name="$1"; dir="$A/$name"; STATE=absent
 case "$name" in DroidCoreServices) want="$H1"; earlier="$APPROVED_PREVIOUS_DCS";; *) want=none; earlier="$APPROVED_PREVIOUS_QUIK";; esac
 [ ! -L "$dir" ] || fail "Existing $name path is a symlink"
 [ -e "$dir" ] || return 0
 [ -d "$dir" ] && [ -f "$dir/$name.apk" ] && [ ! -L "$dir/$name.apk" ] || fail "Unknown existing $name directory"
 for f in "$dir"/* "$dir"/.[!.]* "$dir"/..?*; do
  [ -e "$f" ] || [ -L "$f" ] || continue
  [ "$f" = "$dir/$name.apk" ] || fail "Unrecognized files in $name; nothing was changed"
 done
 actual="$(hash_of "$dir/$name.apk")"
 [ "$actual" != "$want" ] || { STATE=same; return 0; }
 for known in $earlier; do [ "$actual" != "$known" ] || { STATE=earlier; return 0; }; done
 fail "Different $name build already exists; refusing to overwrite"
}
for name in $NAMES; do inspect "$name"; done
FREE=''; previous=''
for field in $(df -k "$A" | tail -n 1); do case "$field" in *%) FREE="$previous"; break;; esac; previous="$field"; done
case "$FREE" in ''|*[!0-9]*) fail 'Cannot determine free space';; esac
[ "$MODE" = remove ] || [ "$FREE" -ge 2048 ] || fail 'System partition lacks safe free space'
ui "System free space: ${FREE} KiB; package hashes verified."
if [ "$MODE" = preflight ]; then ui 'Preflight passed. No system files changed.'; SUCCESS=1; exit 0; fi
if [ "$WAS_RW" = 0 ]; then
 # Recovery maps logical partitions read-only. This lasts until cleanup and changes no metadata.
 if [ "$READONLY" != 0 ]; then blockdev --setrw "$SYS" 2>/dev/null || fail 'System block mapping is read-only; use the Magisk module, if this phone has Magisk'; SETRW=1; fi
 RW=1
 mount -t ext4 -o remount,rw "$SYS" "$MOUNT" || fail 'Could not make system writable. Nothing was changed'
fi
label() { chcon u:object_r:system_file:s0 "$@"; }
if [ "$MODE" = install ]; then
 STAGE=$(mktemp -d "$A/.dc-stage.XXXXXX") || fail 'System is not writable. Nothing was changed'
 for name in DroidCoreServices; do
  inspect "$name"; [ "$STATE" != same ] || continue
  new="$STAGE/$name"; mkdir "$new" && cp "$WORK/$name.apk" "$new/$name.apk" || fail "Could not copy $name"
  chown 0:0 "$new" "$new/$name.apk" && chmod 755 "$new" && chmod 644 "$new/$name.apk" && label "$new" "$new/$name.apk" || fail "Could not prepare $name"
  [ "$(hash_of "$new/$name.apk")" = "$H1" ] || fail "$name was not copied correctly"
 done
fi
BACK=$(mktemp -d "$A/.dc-old.XXXXXX") || fail 'System is not writable. Nothing was changed'
for name in $NAMES; do
 inspect "$name"
 if [ "$MODE" = install ] && [ "$STATE" = same ]; then continue; fi
 if [ "$STATE" != absent ]; then mv "$A/$name" "$BACK/$name" || fail "Could not move the old $name"; fi
 if [ "$MODE:$name" = install:DroidCoreServices ]; then NEW="$NEW $name"; mv "$STAGE/$name" "$A/$name" || fail "Could not install $name"; fi
done
case "$MODE:$REPOSTATE" in
 install:absent)
  if [ ! -d "${REPOS%/*}" ]; then NEWDIR=1; mkdir "${REPOS%/*}" && chown 0:0 "${REPOS%/*}" && chmod 755 "${REPOS%/*}" && label "${REPOS%/*}" || fail 'Could not add the F-Droid repository folder'; fi
  NEWREPOS=1
  cp "$WORK/additional_repos.json" "$REPOS" && chown 0:0 "$REPOS" && chmod 644 "$REPOS" && label "$REPOS" && [ "$(hash_of "$REPOS")" = "$(hash_of "$WORK/additional_repos.json")" ] || fail 'Could not add the F-Droid repository';;
 remove:same) rm -f "$REPOS" || fail 'Could not remove the F-Droid repository'; rmdir "${REPOS%/*}" 2>/dev/null || :;;
esac
sync
for name in $NAMES; do
 inspect "$name"
 case "$MODE:$name:$STATE" in install:DroidCoreServices:same|install:DroidCoreQuikMenu:absent|remove:*:absent) ;; *) fail 'Final check failed';; esac
done
SUCCESS=1
if [ "$MODE" = remove ]; then ui 'DroidCore was removed from the system. Your data, boot, recovery and vendor were not changed.'
else ui 'DroidCore Services is installed. Boot, vbmeta, vendor, recovery and data were not changed. Restart, and DroidCore helps you set up the rest.'; fi

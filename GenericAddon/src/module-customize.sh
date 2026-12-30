# Sourced by the existing Magisk module installer.
[ "$BOOTMODE" = true ] || abort 'Install this module in the Magisk app while Android is booted.'
[ "$(getprop ro.boot.verifiedbootstate)" = orange ] || abort 'Unlocked bootloader not confirmed.'
V="$(getprop ro.lineage.version)"
case "$V" in 17.1|17.1-*|18|18.*|18-*|19|19.*|19-*|20|20.*|20-*|21|21.*|21-*|22|22.*|22-*|23|23.*|23-*|24|24.*|24-*) ;; *) abort 'LineageOS 17.1–24 not confirmed.';; esac
case "$API" in 29|30|31|32|33|34|35|36|37) ;; *) abort 'Android SDK not supported.';; esac
for package in online.bindb.droidcore.dcs online.bindb.droidcore.quikmenu; do
 if pm path "$package" 2>/dev/null | grep -q '^package:'; then abort 'Existing DroidCore package detected. Release signing differs from PDB; remove or migrate deliberately before a fresh module installation.'; fi
done
(cd "$MODPATH" && sha256sum -c SHA256SUMS) || abort 'Payload checksum failed.'
set_perm_recursive "$MODPATH/system" 0 0 0755 0644
if [ -e /system/etc/fdroid/additional_repos.json ]; then rm -rf "$MODPATH/system/etc"; ui_print 'This phone already has its own F-Droid repository list. It stays as it is.'; fi
ui_print 'DroidCore systemless module installed. Reboot to test native Settings. No boot image or super partition modified by this module.'

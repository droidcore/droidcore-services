package online.bindb.droidcore.dcs;

import android.Manifest;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import com.droidcore.corefind.lockedscreen.LostScreen;
import android.net.Uri;
import android.provider.Settings;

/** Find-my-phone status and controls for this phone. */
public final class CorefindActivity extends SettingsPage {
    @Override protected void onStart() {
        super.onStart();
        CorefindService.start(this);
    }
    @Override protected void build() {
        CorefindStore device = new CorefindStore(this);
        boolean on = device.active(), signedIn = new AccountStore(this).active();
        paragraph(R.string.corefind_intro);
        if (!CorefindStore.supported()) {
            banner(getString(R.string.corefind_unsupported), false);
            return;
        }
        if (device.lost() != null) row(R.string.corefind_lost_on, getString(R.string.corefind_lost_summary), () -> open(LostModeActivity.class));
        category(R.string.corefind_enrollment);
        if (!on) {
            if (signedIn) row(R.string.corefind_turn_on, getString(R.string.corefind_turn_on_summary), () -> open(CorefindEnrollActivity.class));
            else row(R.string.sign_in, getString(R.string.corefind_needs_account), () -> open(AccountActivity.class));
        } else {
            info(R.string.status, getString(CorefindStore.notifications(this) ? R.string.corefind_on : R.string.corefind_paused));
        }
        category(R.string.corefind_protection);
        if (CorefindStore.notifications(this)) info(R.string.corefind_ring, getString(on ? R.string.corefind_ring_ready : R.string.corefind_ring_off));
        else row(R.string.corefind_ring, getString(R.string.corefind_ring_blocked), this::notifications);
        int lock = !CorefindStore.admin(this) ? R.string.corefind_lock_off : CorefindStore.secure(this) ? R.string.corefind_lock_on : R.string.corefind_lock_no_pin;
        row(R.string.corefind_lock, getString(lock), this::changeLock);
        if (!LostScreen.allowed(this)) row(R.string.corefind_screen_off, getString(R.string.corefind_screen_off_summary),
            () -> open(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + getPackageName()))));
        category(R.string.corefind_device);
        info(CorefindStore.phoneName(), getString(R.string.android_version, Build.VERSION.RELEASE));
        paragraph(R.string.corefind_device_hint);
        if (!on) return;
        category(R.string.corefind_remove);
        row(R.string.removal_title, getString(R.string.removal_summary), () -> open(RemovalCodeActivity.class));
        row(R.string.corefind_turn_off, getString(R.string.corefind_turn_off_summary), () -> confirm(R.string.corefind_turn_off_question, getString(R.string.corefind_turn_off_message), R.string.corefind_turn_off_action, () -> confirmOwner(R.string.owner_corefind, "off")));
    }
    private void notifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !CorefindStore.askedNotifications(this)) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 430);
        else PrivacyActivity.notificationSettings(this);
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        render();
        CorefindService.start(this);
    }
    private void changeLock() {
        if (CorefindStore.admin(this)) {
            confirm(R.string.lock_off_question, getString(R.string.lock_off_message), R.string.turn_off, () -> confirmOwner(R.string.owner_lock, "lock_off"));
            return;
        }
        openForResult(new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, CorefindStore.adminComponent(this))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.corefind_admin_description)), 439);
    }
    @Override protected void onOwnerConfirmed(String tag) {
        if (tag.equals("lock_off")) {
            CorefindStore.removeAdmin(this);
            render();
            // Android updates the administrator list a moment later.
            getWindow().getDecorView().postDelayed(this::render, 500);
            return;
        }
        run(tag, () -> {
            CorefindStore.stopAndUnenroll(this);
            return null;
        });
    }
    @Override protected void onDone(String tag, boolean ok) { if (ok) toast(R.string.corefind_turned_off); }
}

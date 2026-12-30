package online.bindb.droidcore.dcs;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.provider.Settings;
import java.io.File;
import org.json.JSONObject;

/** Remove DroidCore: sign this phone out, erase local data, then guide the uninstall. Never remote. */
public final class SelfDestructActivity extends SettingsPage {
    @Override protected void build() {
        CorefindStore device = new CorefindStore(this);
        AccountStore account = new AccountStore(this);
        paragraph(R.string.remove_text);
        if (device.hasCredentials() || account.hasCredentials() || CorefindStore.admin(this) || new CoreProfile(this).exists()) {
            category(R.string.remove_step_one);
            info(R.string.account_title, account.hasCredentials() ? "@" + account.username() : getString(R.string.not_signed_in));
            info(R.string.corefind_title, getString(device.hasCredentials() ? R.string.on : R.string.off));
            destructive(R.string.remove_disconnect, () -> confirm(R.string.remove_question, getString(R.string.remove_message), R.string.remove_disconnect, () -> confirmOwner(R.string.owner_remove, "disconnect")));
            return;
        }
        banner(getString(R.string.remove_disconnected), false);
        category(R.string.remove_step_two);
        boolean system = (getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        paragraph(system ? R.string.remove_system : R.string.remove_user);
        if (system) row(R.string.remove_packages, getString(R.string.remove_packages_summary), () -> browse(ServicesActivity.PROJECT + "/releases"));
        row(R.string.remove_app_info, getString(system ? R.string.remove_app_info_system : R.string.remove_app_info_user), () -> appInfo(getPackageName()));
        if (Suite.installed(this, "online.bindb.droidcore.quikmenu")) row(R.string.remove_quikmenu, getString(R.string.remove_quikmenu_summary), () -> appInfo("online.bindb.droidcore.quikmenu"));
    }
    private void appInfo(String name) { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + name))); }

    private static void revoke(String path, String token) throws Exception {
        // An already invalid credential needs no revocation.
        try { AccountApi.request(path, new JSONObject(), token); }
        catch (AccountApi.ApiError e) { if (e.status != 401) throw e; }
    }
    @Override protected void onOwnerConfirmed(String tag) {
        // Each part is erased only after the server confirmed it, so a failure can be retried.
        run(tag, () -> {
            CorefindStore device = new CorefindStore(this);
            if (device.hasCredentials()) revoke("/v1/corefind/unenroll", device.token());
            CorefindStore.localStop(this);
            device.eraseRevokedCredentials();
            AccountStore account = new AccountStore(this);
            if (account.hasCredentials()) revoke("/v1/logout", account.tokenForRevocation());
            account.eraseRevokedCredentials();
            new CoreProfile(this).clear();
            UpdateJob.set(this, false);
            revokeUriPermission(UpdateFileProvider.URI, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            new File(new File(getCacheDir(), "verified-update"), UpdateClient.APK).delete();
            CoreProvider.changed(this);
            return null;
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        // Android updates the administrator list a moment later.
        if (ok) getWindow().getDecorView().postDelayed(this::render, 500);
    }
}

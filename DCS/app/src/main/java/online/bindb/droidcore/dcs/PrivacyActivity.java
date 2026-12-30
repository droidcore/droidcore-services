package online.bindb.droidcore.dcs;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** What DroidCore may do on this phone, what it sends, and control over account data. */
public final class PrivacyActivity extends SettingsPage {
    private static final int SAVE = 620;
    private static final class Model { String export; }

    @Override protected void build() {
        category(R.string.privacy_permissions);
        row(R.string.permission_notifications, getString(CorefindStore.notifications(this) ? R.string.allowed_notifications : R.string.denied_notifications), () -> notificationSettings(this));
        row(R.string.permission_camera, getString(checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED ? R.string.allowed_camera : R.string.denied_camera), this::appInfo);
        row(R.string.permission_lock, getString(CorefindStore.admin(this) ? R.string.allowed_lock : R.string.denied_lock), () -> open(CorefindActivity.class));
        if (Build.VERSION.SDK_INT >= 26) row(R.string.permission_install, getString(getPackageManager().canRequestPackageInstalls() ? R.string.allowed_install : R.string.denied_install),
            () -> open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))));
        category(R.string.privacy_data);
        info(R.string.data_account, getString(R.string.data_account_text));
        info(R.string.data_corefind, getString(R.string.data_corefind_text));
        info(R.string.data_updates, getString(R.string.data_updates_text));
        paragraph(R.string.data_none);
        category(R.string.privacy_manage);
        if (new AccountStore(this).active()) {
            row(R.string.export_title, getString(R.string.export_summary), this::export);
            row(R.string.delete_title, getString(R.string.delete_summary), () -> open(DeleteAccountActivity.class));
        } else {
            paragraph(R.string.privacy_signed_out);
        }
    }
    static void notificationSettings(SettingsPage page) {
        page.open(Build.VERSION.SDK_INT >= 26 ? new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, page.getPackageName()) : details(page));
    }
    private static Intent details(SettingsPage page) { return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + page.getPackageName())); }
    private void appInfo() { open(details(this)); }

    private void export() {
        Model m = model(Model::new);
        String missing = getString(R.string.not_on_server);
        run("export", () -> {
            String text;
            try { text = new AccountStore(this).call("/v1/account/export", null).toString(2); }
            catch (AccountApi.ApiError e) { throw e.status == 404 ? new IllegalArgumentException(missing) : e; }
            return () -> m.export = text;
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!ok) return;
        if (tag.equals("save")) toast(R.string.export_saved);
        else openForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "droidcore-account.json"), SAVE);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SAVE) return;
        Model m = model(Model::new);
        String text = m.export;
        m.export = null;
        if (result != RESULT_OK || data == null || data.getData() == null || text == null) return;
        Uri target = data.getData();
        String failed = getString(R.string.export_failed);
        run("save", () -> {
            try (OutputStream out = getContentResolver().openOutputStream(target)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
            catch (Exception e) { throw new IllegalArgumentException(failed); }
            return null;
        });
    }
}

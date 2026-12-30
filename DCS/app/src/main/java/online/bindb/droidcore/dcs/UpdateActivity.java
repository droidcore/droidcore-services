package online.bindb.droidcore.dcs;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/** Finds a signed public release, verifies it, and hands it to Android's installer. */
public final class UpdateActivity extends SettingsPage {
    private static final class Model { boolean checked; UpdateClient.Candidate found; }
    private Model m() { return model(Model::new); }

    @Override protected void build() {
        info(R.string.services_version, BuildConfig.VERSION_NAME);
        if (Build.VERSION.SDK_INT < 30 || !UpdateClient.releaseSigned(this)) {
            banner(getString(R.string.updates_other_channel), false);
            return;
        }
        Model m = m();
        if (m.found != null) {
            info(R.string.updates_available, getString(R.string.version, m.found.version));
            paragraph(R.string.updates_install_hint);
            primary(R.string.updates_install, this::install);
        } else {
            if (m.checked && !failed()) banner(getString(R.string.updates_none), false);
            primary(R.string.updates_check, () -> run("check", () -> {
                UpdateClient.Candidate found = UpdateClient.check(this);
                return () -> {
                    m.found = found;
                    m.checked = true;
                };
            }));
        }
        category(R.string.updates_automatic);
        toggle(R.string.updates_daily, R.string.updates_daily_summary, UpdateJob.enabled(this), on -> {
            if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 441);
            else UpdateJob.set(this, on);
        });
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) UpdateJob.set(this, true);
        else showError(getString(R.string.updates_need_notifications));
        render();
    }
    private void install() {
        // Before Android 8 this is one system-wide setting, and the installer itself asks for it.
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            confirm(R.string.updates_permission, getString(R.string.updates_permission_text), R.string.open_settings, () -> open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))));
            return;
        }
        UpdateClient.Candidate found = m().found;
        run("download", () -> {
            UpdateClient.download(this, found);
            return null;
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (ok && tag.equals("download")) open(new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateFileProvider.URI, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
}

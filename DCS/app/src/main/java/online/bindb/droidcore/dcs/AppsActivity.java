package online.bindb.droidcore.dcs;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Downloads the rest of DroidCore and installs it, one Android question per app. */
public final class AppsActivity extends SettingsPage {
    static final class Model {
        final ArrayDeque<Suite.App> queue = new ArrayDeque<>();
        Suite.App current;
        boolean installing;
        /** Said at the end, so one app never holds up the others. */
        String problem;
    }
    private Model m() { return model(Model::new); }

    private final BroadcastReceiver answers = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { answer(intent); }
    };
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        IntentFilter filter = new IntentFilter(Suite.INSTALLED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(answers, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(answers, filter, getPackageName() + ".permission.READ_CORE", null);
    }
    @Override protected void onDestroy() {
        unregisterReceiver(answers);
        super.onDestroy();
    }

    /** Apps this phone can run and doesn't have. */
    static List<Suite.App> missing(Context c) {
        List<Suite.App> out = new ArrayList<>();
        for (Suite.App app : Suite.App.values()) if (Suite.fits(app) && !Suite.installed(c, app.id)) out.add(app);
        return out;
    }

    @Override protected void build() {
        paragraph(R.string.apps_text);
        Model m = m();
        for (Suite.App app : Suite.App.values()) {
            int state = Suite.installed(this, app.id) ? R.string.apps_installed
                : !Suite.fits(app) ? R.string.apps_too_old
                : app == m.current ? m.installing ? R.string.apps_installing : R.string.apps_downloading
                : app.summary;
            info(app.name, getString(state));
        }
        if (missing(this).isEmpty()) {
            banner(getString(R.string.apps_done), false);
            primary(R.string.apps_continue, () -> {
                setResult(RESULT_OK);
                finish();
            });
        } else if (m.current == null) {
            primary(R.string.apps_get, this::begin);
            paragraph(R.string.apps_hint);
        }
    }
    private void begin() {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            confirm(R.string.updates_permission, getString(R.string.updates_permission_text), R.string.open_settings, () -> open(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))));
            return;
        }
        Model m = m();
        m.queue.clear();
        m.problem = null;
        m.queue.addAll(missing(this));
        next();
    }
    private void next() {
        Model m = m();
        m.installing = false;
        m.current = m.queue.poll();
        Suite.App app = m.current;
        if (app != null) run("app", () -> {
            try {
                Suite.install(getApplicationContext(), app, Suite.download(getApplicationContext(), app));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(getString(app.name) + ": " + e.getMessage());
            }
            return () -> m.installing = true;
        });
        render();
        if (app == null && m.problem != null) showError(m.problem);
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (ok || m().current == null) return;
        // Without a connection the other apps fail too. Anything else concerns only this one.
        if (error().equals(getString(R.string.error_unreachable))) stop();
        else skip(error());
    }
    private void skip(String problem) {
        m().problem = problem;
        next();
    }
    private void stop() {
        Model m = m();
        m.queue.clear();
        m.current = null;
        m.installing = false;
        render();
    }
    private void answer(Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @SuppressWarnings("deprecation") Intent question = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (question != null) startActivity(question);
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            next();
        } else {
            Suite.App app = m().current;
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED || app == null) stop();
            else skip(getString(app.name) + ": " + getString(status == PackageInstaller.STATUS_FAILURE_STORAGE ? R.string.apps_no_space : R.string.apps_failed));
        }
    }
}

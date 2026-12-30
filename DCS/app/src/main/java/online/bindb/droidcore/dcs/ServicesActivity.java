package online.bindb.droidcore.dcs;

import android.os.Build;

/** Version, release channel, updates, licences and removal. */
public final class ServicesActivity extends SettingsPage {
    static final String PROJECT = "https://github.com/droidcore/droidcore-services";

    @Override protected void build() {
        info(R.string.services_version, getString(R.string.version_code, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        info(R.string.services_channel, getString(channel()));
        row(R.string.updates_title, getString(R.string.updates_summary), () -> open(UpdateActivity.class));
        category(R.string.services_about);
        row(R.string.licenses_title, getString(R.string.licenses_summary), () -> open(LicensesActivity.class));
        row(R.string.project_title, getString(R.string.project_summary), () -> browse(PROJECT));
        row(R.string.setup_title, getString(R.string.setup_again), () -> open(SetupActivity.class));
        category(R.string.corefind_remove);
        row(R.string.remove_title, getString(R.string.remove_summary), () -> open(SelfDestructActivity.class));
    }
    private int channel() {
        if (Build.VERSION.SDK_INT >= 28 && UpdateClient.releaseSigned(this)) return R.string.channel_main;
        return BuildConfig.VERSION_NAME.endsWith("-pdb") ? R.string.channel_pdb : R.string.channel_development;
    }
}

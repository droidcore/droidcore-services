package online.bindb.droidcore.dcs;

import android.content.Context;

/** Hidden until someone holds "About DroidCore Services" for five seconds. */
public final class DeveloperActivity extends SettingsPage {
    static final String REPO = "https://bindb.online/droidcore-account/repo/dev/repo";
    static final String FINGERPRINT = "D9AE9A7BA2B87D8C4E3B680B32FB1235FAC984357F6AE4CEB696BE2FE077186D";

    static boolean enabled(Context c) { return c.getSharedPreferences("dcs_developer", MODE_PRIVATE).getBoolean("on", false); }
    static void enable(Context c, boolean on) { c.getSharedPreferences("dcs_developer", MODE_PRIVATE).edit().putBoolean("on", on).apply(); }

    @Override protected void build() {
        toggle(R.string.developer_use, R.string.developer_use_summary, enabled(this), on -> {
            enable(this, on);
            if (!on) finish();
        });
        category(R.string.developer_repo);
        paragraph(R.string.developer_repo_text);
        StoreActivity.repository(this, REPO, FINGERPRINT, R.string.developer_repo_summary);
    }
}

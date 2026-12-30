package online.bindb.droidcore.dcs;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * Six optional steps inside DroidCore, or five inside LineageOS's Setup Wizard.
 * It never turns anything on by itself.
 */
public final class SetupActivity extends SettingsPage {
    private static final int LAST = 5;
    private int step;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("dcs_setup", MODE_PRIVATE); }
    static boolean done(Context c) { return prefs(c).getBoolean("completed", false); }
    /** True once, for a new installation without an account. */
    static boolean shouldOffer(Context c) {
        SharedPreferences p = prefs(c);
        if (done(c) || p.getBoolean("offered", false) || new AccountStore(c).hasCredentials()) return false;
        p.edit().putBoolean("offered", true).apply();
        return true;
    }

    /** Part of LineageOS's Setup Wizard. Corefind waits, because the screen lock comes later there. */
    private boolean wizard;

    @Override protected void onCreate(Bundle state) {
        if (state != null) step = state.getInt("step");
        wizard = LineageSetup.ACTION.equals(getIntent().getAction());
        super.onCreate(state);
        name();
        if (wizard && !LineageSetup.running(this)) { setResult(RESULT_OK); finish(); }
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("step", step);
    }
    private void name() {
        setTitle(new int[]{R.string.setup_welcome, R.string.setup_about, R.string.account_title, R.string.setup_apps, R.string.setup_extras, R.string.setup_finished}[step]);
    }
    private void go(int next) {
        step = next;
        name();
        render();
    }
    @Override void goBack() {
        if (step > 0) go(step == LAST && wizard ? 3 : step - 1);
        else finish();
    }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { goBack(); }

    @Override protected void build() {
        AccountStore account = new AccountStore(this);
        CorefindStore device = new CorefindStore(this);
        paragraph(wizard ? getString(R.string.setup_step, step == LAST ? LAST : step + 1, LAST) : getString(R.string.setup_step, step + 1, LAST + 1));
        switch (step) {
            case 0:
                ImageView logo = new ImageView(this);
                logo.setImageResource(R.drawable.ic_dcs);
                logo.setImportantForAccessibility(ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(112), dp(112));
                lp.gravity = Gravity.START;
                lp.setMargins(edge(), dp(8), edge(), dp(16));
                body().addView(logo, lp);
                paragraph(R.string.setup_welcome_text);
                primary(R.string.setup_start, () -> go(1));
                secondary(R.string.setup_skip_all, this::complete);
                break;
            case 1:
                info(R.string.account_title, getString(R.string.setup_account_text));
                info(R.string.store_title, getString(R.string.setup_store_text));
                info(R.string.corefind_title, getString(R.string.setup_corefind_text));
                paragraph(R.string.setup_privacy_text);
                primary(R.string.next, () -> go(2));
                break;
            case 2:
                if (account.active()) {
                    info(account.name(), "@" + account.username());
                    primary(R.string.next, () -> go(3));
                } else {
                    paragraph(R.string.setup_sign_in_text);
                    primary(R.string.setup_sign_in, () -> openForResult(new Intent(this, AccountActivity.class).putExtra(AccountActivity.FROM_SETUP, true), 501));
                    secondary(R.string.setup_skip, () -> go(3));
                }
                break;
            case 3:
                paragraph(R.string.setup_apps_text);
                boolean complete = AppsActivity.missing(this).isEmpty();
                row(R.string.apps_title, getString(complete ? R.string.apps_done : R.string.setup_apps_choice), () -> open(AppsActivity.class));
                if (Suite.genuine(this, Suite.App.FDROID)) {
                    if (account.active()) row(R.string.setup_repository, getString(R.string.setup_repository_text), () -> open(new Intent(this, StoreActivity.class).putExtra(StoreActivity.CONNECT, true)));
                    else info(R.string.setup_repository, getString(R.string.setup_needs_account));
                }
                primary(R.string.next, () -> go(wizard ? LAST : 4));
                break;
            case 4:
                paragraph(R.string.setup_extras_text);
                row(R.string.store_title, getString(account.active() ? R.string.setup_store_choice : R.string.setup_store_public), () -> open(StoreActivity.class));
                row(R.string.corefind_title, getString(device.active() ? R.string.on : account.active() ? R.string.setup_corefind_choice : R.string.setup_needs_account), () -> open(CorefindActivity.class));
                primary(R.string.next, () -> go(LAST));
                break;
            default:
                info(R.string.account_title, account.active() ? "@" + account.username() : getString(R.string.not_signed_in));
                info(R.string.corefind_title, getString(device.active() ? R.string.on : R.string.off));
                paragraph(wizard ? R.string.setup_wizard_finished : R.string.setup_finished_text);
                primary(wizard ? R.string.setup_continue : R.string.setup_open, this::complete);
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 501 && result == RESULT_OK) { step = 3; name(); }
    }
    private void complete() {
        prefs(this).edit().putBoolean("completed", true).apply();
        setResult(RESULT_OK);
        finish();
    }
}

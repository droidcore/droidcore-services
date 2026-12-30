package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** Sign-in form, or the account menu once signed in. */
public final class AccountActivity extends SettingsPage {
    static final String FROM_SETUP = "setup";
    private static final class Model { boolean registering; }

    @Override protected void build() {
        AccountStore account = new AccountStore(this);
        if (account.active()) menu(account);
        else form(model(Model::new));
    }

    private void menu(AccountStore account) {
        info(account.name(), "@" + account.username());
        category(R.string.account_manage);
        row(R.string.profile_title, getString(R.string.profile_summary), () -> open(ProfileActivity.class));
        row(R.string.account_info_title, getString(R.string.account_info_summary), () -> open(AccountInfoActivity.class));
        row(R.string.security_title, getString(R.string.security_summary), () -> open(SecurityActivity.class));
        row(R.string.sessions_title, getString(R.string.sessions_summary), () -> open(SessionsActivity.class));
        row(R.string.sign_out, getString(R.string.sign_out_summary), () -> confirm(R.string.sign_out_question,
            getString(new CorefindStore(this).active() ? R.string.sign_out_corefind : R.string.sign_out_message), R.string.sign_out, () -> {
                if (new CorefindStore(this).active()) confirmOwner(R.string.owner_sign_out, "sign_out");
                else onOwnerConfirmed("sign_out");
            }));
    }
    @Override protected void onOwnerConfirmed(String tag) {
        run(tag, () -> {
            AccountStore account = new AccountStore(this);
            // Stays signed in if DroidCore can't be reached, because the session would stay valid there.
            try { if (account.active()) AccountApi.request("/v1/logout", new JSONObject(), account.token()); }
            catch (AccountApi.ApiError e) { if (e.status != 401) throw e; }
            CorefindStore.stopAndUnenroll(this);
            account.clear();
            CoreProvider.changed(this);
            return null;
        });
    }

    private void form(Model m) {
        paragraph(m.registering ? R.string.register_intro : R.string.sign_in_intro);
        EditText user = field(R.id.username, R.string.username, CODE, View.AUTOFILL_HINT_USERNAME);
        EditText name = m.registering ? field(R.id.display_name, R.string.display_name_optional, TEXT, null) : null;
        EditText password = field(R.id.password, R.string.password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        if (m.registering) paragraph(R.string.password_hint);
        primary(m.registering ? R.string.create_account : R.string.sign_in, () -> submit(m.registering, user, name, password));
        secondary(m.registering ? R.string.sign_in_instead : R.string.create_account, () -> {
            m.registering = !m.registering;
            render();
        });
        if (getIntent().getBooleanExtra(FROM_SETUP, false)) return;
        CoreProfile offline = new CoreProfile(this);
        category(R.string.offline_title);
        row(R.string.offline_name, offline.exists() ? offline.name() : getString(R.string.offline_summary), () -> offlineName(offline));
    }
    private void submit(boolean registering, EditText user, EditText name, EditText password) {
        String username = takeUsername(user);
        if (username == null) return;
        String display = name == null ? "" : name.getText().toString().trim();
        if (display.codePointCount(0, display.length()) > 32) { invalid(name, R.string.error_display_name); return; }
        String secret = takePassword(password);
        if (secret == null) return;
        run("sign_in", () -> {
            JSONObject body = new JSONObject().put("username", username).put("password", secret).put("device_label", CorefindStore.phoneName());
            if (!display.isEmpty()) body.put("display_name", display);
            JSONObject session = AccountApi.request(registering ? "/v1/register" : "/v1/login", body, null);
            new AccountStore(this).save(session);
            CoreProvider.changed(this);
            return null;
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!ok) return;
        if (tag.equals("sign_out")) toast(R.string.signed_out);
        else if (getIntent().getBooleanExtra(FROM_SETUP, false)) {
            setResult(RESULT_OK);
            finish();
        }
    }

    /** A name kept only on this phone, for QuikMenu and people without an account. */
    private void offlineName(CoreProfile profile) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(TEXT);
        input.setText(profile.name());
        input.setContentDescription(getString(R.string.offline_name));
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(R.string.offline_name).setMessage(R.string.offline_message).setView(box)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.save, null);
        if (profile.exists()) builder.setNeutralButton(R.string.remove, (d, w) -> {
            profile.clear();
            CoreProvider.changed(this);
            render();
        });
        AlertDialog dialog = builder.create();
        present(dialog);
        // Replaces the default action, which would close the dialog even when the name is not valid.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                profile.save(input.getText().toString());
                CoreProvider.changed(this);
                dialog.dismiss();
                render();
            } catch (RuntimeException e) {
                input.setError(e.getMessage());
            }
        });
    }
}

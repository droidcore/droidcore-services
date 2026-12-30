package online.bindb.droidcore.dcs;

import android.view.View;
import android.widget.EditText;
import org.json.JSONObject;

/** Permanent account deletion, confirmed with the username and password. */
public final class DeleteAccountActivity extends AccountPage {
    @Override protected void content() {
        paragraph(R.string.delete_text);
        EditText user = field(R.id.username, R.string.delete_username, CODE, null);
        EditText password = field(R.id.password, R.string.current_password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        destructive(R.string.delete_title, () -> {
            String username = user.getText().toString().trim();
            if (!username.equalsIgnoreCase(account.username())) { invalid(user, R.string.error_delete_username); return; }
            String secret = takePassword(password);
            if (secret == null) return;
            String missing = getString(R.string.not_on_server);
            run("delete", () -> {
                try { account.call("/v1/account/delete", new JSONObject().put("username", username).put("password", secret)); }
                catch (AccountApi.ApiError e) { throw e.status == 404 ? new IllegalArgumentException(missing) : e; }
                CorefindStore.localStop(this);
                account.clear();
                CoreProvider.changed(this);
                return null;
            });
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!ok) return;
        toast(R.string.deleted);
        finish();
    }
}

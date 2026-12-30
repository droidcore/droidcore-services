package online.bindb.droidcore.dcs;

import android.text.format.DateUtils;
import android.view.View;
import android.widget.EditText;
import org.json.JSONObject;

/** Username and how long this phone stays signed in. */
public final class AccountInfoActivity extends AccountPage {
    @Override protected void content() {
        info(R.string.username, "@" + account.username());
        info(R.string.signed_in_until, DateUtils.formatDateTime(this, account.expires(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME));
        row(R.string.website, getString(R.string.website_summary), () -> browse(AccountApi.WEBSITE));
        category(R.string.change_username);
        paragraph(R.string.change_username_hint);
        EditText name = field(R.id.new_username, R.string.new_username, CODE, null);
        EditText password = field(R.id.password, R.string.current_password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        primary(R.string.change_username, () -> {
            String username = takeUsername(name);
            String secret = username == null ? null : takePassword(password);
            if (secret == null) return;
            run("rename", () -> {
                JSONObject result = account.call("/v1/account/username", new JSONObject().put("username", username).put("password", secret));
                account.refresh(result.getJSONObject("account"));
                CoreProvider.changed(this);
                return () -> draft(R.id.new_username, "");
            });
        });
    }
    @Override protected void onDone(String tag, boolean ok) { if (ok) toast(R.string.username_changed); }
}

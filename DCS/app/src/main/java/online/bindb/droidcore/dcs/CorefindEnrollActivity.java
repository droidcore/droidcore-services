package online.bindb.droidcore.dcs;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.View;
import android.widget.EditText;
import org.json.JSONObject;

/** Explains Corefind and turns it on with a code from the website and the password. */
public final class CorefindEnrollActivity extends CodePage {
    @Override protected String prefix() { return "dc_activate_"; }
    @Override protected void build() {
        AccountStore account = new AccountStore(this);
        if (!account.active() || new CorefindStore(this).active()) { finish(); return; }
        category(R.string.enroll_what);
        info(R.string.corefind_ring, getString(R.string.enroll_ring));
        info(R.string.corefind_lock, getString(R.string.enroll_lock));
        info(R.string.enroll_shared, getString(R.string.enroll_shared_text));
        info(R.string.enroll_visible, getString(R.string.enroll_visible_text));
        category(R.string.enroll_confirm);
        if (!CorefindStore.notifications(this)) {
            paragraph(R.string.enroll_notifications);
            primary(R.string.allow_notifications, () -> {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !CorefindStore.askedNotifications(this)) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 430);
                else PrivacyActivity.notificationSettings(this);
            });
            return;
        }
        paragraph(R.string.enroll_code_hint);
        row(R.string.website, getString(R.string.enroll_website), () -> browse(AccountApi.WEBSITE + "#devices"));
        EditText code = codeField(R.string.activation_code);
        EditText password = field(R.id.password, R.string.current_password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        primary(R.string.corefind_turn_on, () -> {
            String ticket = takeCode(code);
            String secret = ticket == null ? null : takePassword(password);
            if (secret != null) enroll(account, ticket, secret);
        });
    }
    private void enroll(AccountStore account, String ticket, String password) {
        run("enroll", () -> {
            JSONObject response = account.call("/v1/corefind/enroll", new JSONObject().put("model", Build.MODEL).put("product_name", Build.PRODUCT).put("product_id", Build.DEVICE)
                .put("manufacturer", Build.MANUFACTURER).put("sdk", Build.VERSION.SDK_INT).put("admin", CorefindStore.lockEnabled(this))
                .put("password", password).put("activation_ticket", ticket).put("consent", true));
            try {
                new CorefindStore(this).save(account.id(), response);
            } catch (Exception e) {
                // Don't leave a phone enrolled that can't answer.
                try { AccountApi.request("/v1/corefind/unenroll", new JSONObject(), response.getString("device_token")); } catch (Exception ignored) {}
                throw e;
            }
            // Here, not in onDone: the person may already have left this screen.
            CorefindService.start(this);
            return () -> draft(R.id.code, "");
        });
    }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        render();
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!new CorefindStore(this).active()) return;
        toast(R.string.corefind_turned_on);
        finish();
    }
}

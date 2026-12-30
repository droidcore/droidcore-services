package online.bindb.droidcore.dcs;

import android.view.View;
import android.widget.EditText;
import org.json.JSONArray;
import org.json.JSONObject;

/** Password change and recent account activity. */
public final class SecurityActivity extends AccountPage {
    private static final class Model { boolean loaded; JSONArray events; }
    private Model m() { return model(Model::new); }

    @Override protected boolean loaded() { return m().loaded; }
    @Override protected void load() {
        Model m = m();
        run("load", () -> {
            JSONArray events = ServerList.fetch(account, "/v1/account/activity", "events");
            return () -> {
                m.events = events;
                m.loaded = true;
            };
        });
    }
    @Override protected void content() {
        category(R.string.change_password);
        paragraph(R.string.change_password_hint);
        EditText old = field(R.id.password, R.string.current_password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        EditText next = field(R.id.new_password, R.string.new_password, PASSWORD, "newPassword");
        EditText again = field(R.id.confirm_password, R.string.new_password_again, PASSWORD, "newPassword");
        primary(R.string.change_password, () -> {
            if (!next.getText().toString().equals(again.getText().toString())) { invalid(again, R.string.error_password_match); return; }
            if (next.length() < 12 || next.length() > 128) { invalid(next, R.string.error_password_length); return; }
            String current = takePassword(old);
            if (current == null) return;
            String fresh = takePassword(next);
            draft(R.id.confirm_password, "");
            Model m = m();
            run("password", () -> {
                account.call("/v1/account/password", new JSONObject().put("current_password", current).put("new_password", fresh));
                return () -> m.loaded = false;
            });
        });
        category(R.string.activity_title);
        JSONArray events = m().events;
        if (events == null) { paragraph(R.string.not_on_server); return; }
        if (events.length() == 0) paragraph(R.string.activity_empty);
        for (int n = 0; n < events.length(); n++) {
            JSONObject event = events.optJSONObject(n);
            String detail = ServerList.eventDetail(this, event);
            info(ServerList.eventTitle(this, event.optString("kind")), (detail.isEmpty() ? "" : detail + "\n") + ServerList.when(this, event.optLong("created")));
        }
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!tag.equals("password") || !ok) return;
        toast(R.string.password_changed);
        load();
    }
}

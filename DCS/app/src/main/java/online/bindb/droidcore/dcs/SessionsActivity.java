package online.bindb.droidcore.dcs;

import org.json.JSONArray;
import org.json.JSONObject;

/** Everywhere this account is signed in. */
public final class SessionsActivity extends AccountPage {
    private static final class Model { boolean loaded; JSONArray sessions; }
    private Model m() { return model(Model::new); }

    @Override protected boolean loaded() { return m().loaded; }
    @Override protected void load() { change("load", null); }
    private void change(String tag, JSONObject revoke) {
        Model m = m();
        run(tag, () -> {
            if (revoke != null) account.call("/v1/sessions/revoke", revoke);
            JSONArray sessions = ServerList.fetch(account, "/v1/sessions", "sessions");
            return () -> {
                m.sessions = sessions;
                m.loaded = true;
            };
        });
    }
    private JSONObject body(String key, Object value) {
        try { return new JSONObject().put(key, value); }
        catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }
    @Override protected void content() {
        JSONArray sessions = m().sessions;
        if (sessions == null) { paragraph(R.string.not_on_server); return; }
        for (int n = 0; n < sessions.length(); n++) {
            JSONObject s = sessions.optJSONObject(n);
            String name = ServerList.sessionName(this, s);
            if (s.optBoolean("current")) {
                category(R.string.this_phone);
                info(name, getString(R.string.active_now));
                if (sessions.length() > 1) category(R.string.other_devices);
                continue;
            }
            CharSequence seen = s.isNull("last_seen") ? "" : getString(R.string.last_active, ServerList.when(this, s.optLong("last_seen")));
            row(0, name, seen, () -> confirm(R.string.session_question, getString(R.string.session_message, name), R.string.sign_out, () -> change("one", body("id", s.optString("id")))));
        }
        if (sessions.length() < 2) { paragraph(R.string.sessions_only); return; }
        paragraph(R.string.sessions_hint);
        destructive(R.string.sign_out_others, () -> confirm(R.string.sign_out_others_question, getString(R.string.sign_out_others_message), R.string.sign_out, () -> change("others", body("others", true))));
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (ok && !tag.equals("load")) toast(tag.equals("one") ? R.string.session_signed_out : R.string.others_signed_out);
    }
}

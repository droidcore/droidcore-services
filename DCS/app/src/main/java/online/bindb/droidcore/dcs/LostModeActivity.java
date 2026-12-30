package online.bindb.droidcore.dcs;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;

/** Tells whoever holds the phone that it is lost. A normal screen, not an overlay or a second lock. */
public final class LostModeActivity extends SettingsPage {
    private final Handler main = new Handler(Looper.getMainLooper());
    private String shown = "";
    private String confirming;
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!String.valueOf(new CorefindStore(LostModeActivity.this).lost()).equals(shown)) render();
            main.postDelayed(this, 1500);
        }
    };
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) confirming = state.getString("confirming");
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("confirming", confirming);
    }
    @Override protected void onResume() { super.onResume(); main.post(watch); }
    @Override protected void onPause() { main.removeCallbacks(watch); super.onPause(); }

    @Override protected void build() {
        CorefindStore device = new CorefindStore(this);
        JSONObject lost = device.lost();
        shown = String.valueOf(lost);
        if (lost == null) {
            paragraph(R.string.lost_none);
            secondary(R.string.corefind_title, () -> { open(CorefindActivity.class); finish(); });
            return;
        }
        String contact = lost.optString("contact");
        if (!contact.isEmpty() && contact.length() <= 320) info(R.string.lost_contact, contact);
        paragraph(R.string.lost_text);
        boolean both = lost.optString("mode").equals("both"), phone = lost.optString("mode").equals("phone");
        category(R.string.lost_end);
        if (!phone) {
            if (lost.optInt("web_ok") == 1) info(R.string.lost_account, getString(R.string.verified));
            else row(R.string.lost_account, getString(R.string.lost_account_summary), () -> browse(AccountApi.WEBSITE + "#devices"));
        }
        if (phone || both) {
            if (lost.optInt("phone_ok") == 1) info(R.string.lost_phone, getString(R.string.verified));
            else row(R.string.lost_phone, getString(R.string.lost_phone_summary), () -> {
                if (!CorefindStore.secure(this)) { showError(getString(R.string.lost_no_pin)); return; }
                confirming = lost.optString("command_id");
                confirmOwner(R.string.owner_lost, "lost");
            });
        }
        row(R.string.removal_title, getString(R.string.removal_summary), () -> open(RemovalCodeActivity.class));
    }
    @Override protected void onOwnerConfirmed(String tag) {
        CorefindStore device = new CorefindStore(this);
        JSONObject lost = device.lost();
        String id = confirming;
        confirming = null;
        // The request may have been replaced while the owner was confirming.
        if (id == null || lost == null || !id.equals(lost.optString("command_id"))) return;
        run(tag, () -> {
            JSONObject reply = AccountApi.request("/v1/corefind/ack", new JSONObject().put("lost_id", id).put("phone_confirmed", true), device.token());
            device.updateLost(reply.optJSONObject("lost_mode"));
            return null;
        });
    }
}

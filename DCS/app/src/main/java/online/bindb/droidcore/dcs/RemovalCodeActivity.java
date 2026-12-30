package online.bindb.droidcore.dcs;

import android.view.View;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import org.json.JSONObject;

/** Releases DroidCore protection with a one-time code from the website. Never unlocks the screen. */
public final class RemovalCodeActivity extends CodePage {
    private static final String[] ACTIONS = {"remove_immutables", "remove_security", "remove_entirely"};
    private static final int[] LABELS = {R.string.removal_lock, R.string.removal_corefind, R.string.removal_all};
    private static final class Model { int choice; }

    @Override protected String prefix() { return "dc_unlock_"; }
    @Override protected void build() {
        Model m = model(Model::new);
        CorefindStore device = new CorefindStore(this);
        if (!device.active()) { finish(); return; }
        paragraph(R.string.removal_intro);
        EditText code = codeField(R.string.removal_code);
        EditText password = field(R.id.password, R.string.current_password, PASSWORD, View.AUTOFILL_HINT_PASSWORD);
        category(R.string.removal_choice);
        RadioGroup group = new RadioGroup(this);
        group.setPadding(edge(), 0, edge(), 0);
        for (int n = 0; n < LABELS.length; n++) {
            RadioButton b = new RadioButton(this);
            b.setId(View.generateViewId());
            b.setText(LABELS[n]);
            b.setTextSize(16);
            b.setTextColor(getColor(R.color.dc_text));
            b.setMinHeight(dp(48));
            b.setPadding(dp(12), dp(8), 0, dp(8));
            int choice = n;
            b.setOnClickListener(v -> m.choice = choice);
            group.addView(b, new RadioGroup.LayoutParams(-1, -2));
            if (m.choice == n) group.check(b.getId());
        }
        body().addView(group);
        primary(R.string.removal_use, () -> {
            String token = takeCode(code);
            String secret = token == null ? null : takePassword(password);
            if (secret == null) return;
            int choice = m.choice;
            run(ACTIONS[choice], () -> {
                AccountApi.request("/v1/corefind/consume-unlock", new JSONObject().put("unlock_token", token).put("password", secret).put("action", ACTIONS[choice]), device.token());
                if (choice == 0) CorefindStore.removeAdmin(this);
                else CorefindStore.localStop(this);
                return () -> draft(R.id.code, "");
            });
        });
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (!ok) return;
        toast(R.string.removal_done);
        if (tag.equals("remove_entirely")) open(SelfDestructActivity.class);
        finish();
    }
}

package online.bindb.droidcore.dcs;

import android.os.Bundle;

/** A screen that only makes sense while signed in. It closes when the session ends. */
abstract class AccountPage extends SettingsPage {
    AccountStore account;

    protected abstract void content();
    /** Load what this screen shows. Called once, and again from "Try again". */
    protected void load() {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        account = new AccountStore(this);
    }
    @Override protected void onStart() {
        super.onStart();
        if (account.active() && !busy() && !loaded()) load();
    }
    protected boolean loaded() { return true; }

    @Override protected final void build() {
        if (!account.active()) {
            if (!failed()) paragraph(R.string.session_ended);
            primary(R.string.sign_in, () -> {
                open(AccountActivity.class);
                finish();
            });
        } else if (loaded()) {
            content();
        } else if (failed()) {
            secondary(R.string.try_again, this::load);
        } else {
            paragraph(R.string.loading);
        }
    }
}

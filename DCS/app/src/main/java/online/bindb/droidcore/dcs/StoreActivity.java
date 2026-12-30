package online.bindb.droidcore.dcs;

import android.app.AlertDialog;
import android.content.Intent;
import android.text.format.DateUtils;
import org.json.JSONArray;
import org.json.JSONObject;

/** The public repository for everyone, and the private catalog for signed-in people. */
public final class StoreActivity extends SettingsPage {
    static final String BASE_REPO = "https://bindb.online/droidcore-account/repo/base/repo";
    static final String BASE_FINGERPRINT = "18BB0D66124EDFD3A4A0A3482A87063808090A1C4E47BE121F8BCCECB3DCE408";
    private static final String PRIVATE_REPO = "https://bindb.online/droidcore-account/repo";
    private static final String PRIVATE_FINGERPRINT = "8AEFFF2C0469F773048018FAFA6C649188E29070C7F1FFD864EB584E834745AB";

    /** The new ticket lives only here, in memory, until the screen closes. */
    private static final class Model { JSONObject status, terms; String ticket; }
    private Model m() { return model(Model::new); }

    @Override protected void onStart() {
        super.onStart();
        if (new AccountStore(this).active()) load("load", null);
    }
    /** Set by setup: goes straight to the terms, and then to F-Droid. */
    static final String CONNECT = "connect";
    private boolean connecting() { return getIntent().getBooleanExtra(CONNECT, false); }
    private interface Change { String run(AccountStore account) throws Exception; }
    private void load(String tag, Change change) {
        Model m = m();
        String unexpected = getString(R.string.store_unexpected);
        run(tag, () -> {
            AccountStore account = new AccountStore(this);
            String ticket = change == null ? null : change.run(account);
            JSONObject status = account.call("/v1/store/status", null);
            if (!PRIVATE_REPO.equals(status.optString("repo_url").replaceAll("/$", "")) || !"droidcore".equals(status.optString("repo_username"))) throw new IllegalArgumentException(unexpected);
            JSONObject terms = account.call("/v1/store/terms", null);
            return () -> {
                m.status = status;
                m.terms = terms;
                if (ticket != null) m.ticket = ticket;
                else if (!status.optBoolean("active_current_session")) m.ticket = null;
            };
        });
    }

    @Override protected void build() {
        category(R.string.store_private);
        if (!new AccountStore(this).active()) {
            m().status = null;
            m().ticket = null;
            row(R.string.sign_in, getString(R.string.store_sign_in), () -> open(AccountActivity.class));
        } else if (m().status == null) {
            if (failed()) secondary(R.string.try_again, () -> load("load", null));
            else paragraph(R.string.loading);
        } else {
            privateCatalog(m());
        }
        publicRepository(this);
        category(R.string.store_updates);
        paragraph(R.string.store_updates_hint);
    }

    private void privateCatalog(Model m) {
        JSONArray tickets = m.status.optJSONArray("tickets");
        int count = tickets == null ? 0 : tickets.length();
        boolean available = m.status.optBoolean("available");
        info(R.string.store_status, getString(!available ? R.string.store_unassigned : count > 0 ? R.string.store_active : R.string.store_ready));
        if (available && !m.status.optBoolean("active_current_session")) row(R.string.store_activate, getString(R.string.store_activate_summary), () -> acceptTerms(m));
        if (m.ticket != null) {
            category(R.string.store_connect);
            if (Suite.genuine(this, Suite.App.FDROID)) {
                paragraph(R.string.store_connect_fdroid);
                primary(R.string.store_add_private, () -> connect(m.ticket));
            } else {
                paragraph(R.string.store_connect_hint);
            }
            secondary(R.string.store_copy_address, () -> copy(R.string.store_address, "https://droidcore:" + m.ticket + "@" + PRIVATE_REPO.substring(8) + "/?fingerprint=" + PRIVATE_FINGERPRINT, true));
        }
        if (count == 0) return;
        category(R.string.store_tickets);
        for (int n = 0; n < count; n++) {
            JSONObject t = tickets.optJSONObject(n);
            String id = t.optString("id");
            row(0, getString(t.optBoolean("current_session") ? R.string.ticket_here : R.string.ticket_elsewhere),
                getString(R.string.ticket_expires, DateUtils.formatDateTime(this, t.optLong("expires") * 1000, DateUtils.FORMAT_SHOW_DATE)),
                () -> confirm(R.string.ticket_question, getString(R.string.ticket_message), R.string.ticket_revoke, () -> load("revoked", account -> {
                    account.call("/v1/store/keys/revoke", new JSONObject().put("id", id));
                    return null;
                })));
        }
        paragraph(R.string.store_tickets_hint);
    }
    /** The ticket goes only to the real F-Droid, never to another app that opens the same links. */
    private void connect(String ticket) {
        if (Suite.genuine(this, Suite.App.FDROID)) open(Suite.repository(PRIVATE_REPO, PRIVATE_FINGERPRINT, ticket).setPackage(Suite.App.FDROID.id));
    }
    private void acceptTerms(Model m) {
        String version = m.terms.optString("version"), unexpected = getString(R.string.store_unexpected);
        present(new AlertDialog.Builder(this).setTitle(R.string.store_terms).setMessage(m.terms.optString("text"))
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.store_accept, (d, w) -> load("activated", account -> {
                JSONObject next = account.call("/v1/store/activate", new JSONObject().put("accepted", true).put("terms_version", version));
                String ticket = next.optString("ticket", next.optString("auth_key"));
                if (!ticket.matches("dc_repo_[A-Za-z0-9_-]{43}")) throw new IllegalArgumentException(unexpected);
                return ticket;
            })).create());
    }
    @Override protected void onDone(String tag, boolean ok) {
        if (ok && tag.equals("revoked")) toast(R.string.ticket_revoked);
        if (ok && tag.equals("activated")) {
            toast(R.string.store_activated);
            if (connecting()) connect(m().ticket);
        }
        if (ok && tag.equals("load") && connecting() && m().ticket == null && m().status.optBoolean("available") && !m().status.optBoolean("active_current_session")) acceptTerms(m());
        // Another device may have activated or revoked first, so show what is true now.
        if (!ok && !tag.equals("load") && !new AccountStore(this).active()) render();
    }

    static void publicRepository(SettingsPage page) {
        page.category(R.string.store_public);
        repository(page, BASE_REPO, BASE_FINGERPRINT, R.string.store_add_public_summary);
    }
    /** Two rows that add a public repository to F-Droid or copy its address. */
    static void repository(SettingsPage page, String address, String fingerprint, int summary) {
        Runnable copy = () -> page.copy(R.string.store_address, address + "?fingerprint=" + fingerprint, false);
        page.row(R.string.store_add_public, page.getString(summary), () -> {
            Intent add = Suite.repository(address, fingerprint, null);
            if (add.resolveActivity(page.getPackageManager()) != null) page.open(add);
            else page.confirm(R.string.store_no_client, page.getString(R.string.store_no_client_message), R.string.store_copy_address, copy);
        });
        page.row(R.string.store_copy_address, address, copy);
    }
}

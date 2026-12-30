package online.bindb.droidcore.dcs;

import android.content.Context;
import android.text.format.DateUtils;
import org.json.JSONArray;
import org.json.JSONObject;

/** Lists from the account service, worded for people. */
final class ServerList {
    private ServerList() {}

    /** Null means this server is older than the feature. */
    static JSONArray fetch(AccountStore account, String path, String key) throws Exception {
        try { return account.call(path, null).getJSONArray(key); }
        catch (AccountApi.ApiError e) {
            if (e.status == 404) return null;
            throw e;
        }
    }
    static CharSequence when(Context c, long seconds) {
        return DateUtils.getRelativeDateTimeString(c, seconds * 1000, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0);
    }
    static String eventTitle(Context c, String kind) {
        int text;
        switch (kind) {
            case "account_created": text = R.string.event_account_created; break;
            case "signed_in": text = R.string.event_signed_in; break;
            case "session_revoked": text = R.string.event_session_revoked; break;
            case "other_sessions_revoked": text = R.string.event_other_sessions_revoked; break;
            case "password_changed": text = R.string.event_password_changed; break;
            case "chat_phone_added": text = R.string.event_chat_phone_added; break;
            case "chat_phone_removed": text = R.string.event_chat_phone_removed; break;
            case "username_changed": text = R.string.event_username_changed; break;
            case "store_ticket_created": text = R.string.event_store_ticket_created; break;
            case "store_ticket_revoked": text = R.string.event_store_ticket_revoked; break;
            case "activation_ticket_created": text = R.string.event_activation_ticket_created; break;
            case "device_enrolled": text = R.string.event_device_enrolled; break;
            case "device_removed": text = R.string.event_device_removed; break;
            case "device_ring_requested": text = R.string.event_ring; break;
            case "device_lock_requested": text = R.string.event_lock; break;
            case "device_end_lost_requested": text = R.string.event_end_lost; break;
            case "lost_mode_verified": text = R.string.event_lost_verified; break;
            case "unlock_token_created": text = R.string.event_unlock_created; break;
            case "unlock_token_used": text = R.string.event_unlock_used; break;
            default: text = R.string.event_other;
        }
        return c.getString(text);
    }
    static String eventDetail(Context c, JSONObject event) {
        String detail = event.optString("detail");
        if (detail.equals("web")) return c.getString(R.string.client_web);
        if (detail.equals("android")) return c.getString(R.string.client_android);
        return event.optString("kind").startsWith("other_") ? "" : detail;
    }
    static String sessionName(Context c, JSONObject session) {
        String label = session.optString("label");
        if (!label.isEmpty()) return label;
        String client = session.optString("client");
        return c.getString(client.equals("web") ? R.string.client_web : client.equals("android") ? R.string.client_android : R.string.client_unknown);
    }
}

package online.bindb.droidcore.dcs;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import org.json.JSONObject;

public final class CoreProvider extends ContentProvider {
    public static final String AUTHORITY = "online.bindb.droidcore.dcs.core";
    public static final String READ_PERMISSION = "online.bindb.droidcore.dcs.permission.READ_CORE";
    @Override public boolean onCreate() { return true; }
    private void authorize() { getContext().enforceCallingOrSelfPermission(READ_PERMISSION, "DCS signature permission required"); }
    private String endpoint(Uri uri) {
        if (!"content".equals(uri.getScheme()) || !AUTHORITY.equals(uri.getAuthority()) || uri.getPathSegments().size() != 1)
            throw new IllegalArgumentException("Unknown DCS endpoint");
        return uri.getPathSegments().get(0);
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        authorize();
        if (selection != null || selectionArgs != null || sortOrder != null) throw new IllegalArgumentException("DCS uses fixed endpoints");
        Context context = getContext();
        CoreProfile profile = new CoreProfile(context);
        AccountStore account = new AccountStore(context);
        MatrixCursor out;
        switch (endpoint(uri)) {
            case "status":
                out = new MatrixCursor(new String[]{"api_version", "service_version", "profile_present", "cloud_enabled"});
                out.addRow(new Object[]{1, BuildConfig.VERSION_NAME, account.active() || profile.exists() ? 1 : 0, account.active() ? 1 : 0});
                break;
            case "profile":
                out = new MatrixCursor(new String[]{"profile_id", "display_name"});
                if (account.active()) out.addRow(new Object[]{account.id(), account.name()});
                else if (profile.exists()) out.addRow(new Object[]{profile.id(), profile.name()});
                break;
            default: throw new IllegalArgumentException("Unknown DCS endpoint");
        }
        out.setNotificationUri(context.getContentResolver(), uri);
        return out;
    }
    /**
     * Signs Messages in to chat with this phone's account. Only apps with DroidCore's signature can ask,
     * and they get a chat sign-in for one phone. The account session itself never leaves this app.
     */
    @Override public Bundle call(String method, String arg, Bundle extras) {
        authorize();
        if (!"chat_enroll".equals(method) || extras == null) throw new IllegalArgumentException("Unknown DCS method");
        Bundle out = new Bundle();
        AccountStore account = new AccountStore(getContext());
        try {
            if (!account.active()) throw new AccountApi.ApiError(401, getContext().getString(R.string.session_ended));
            JSONObject reply = account.call("/v1/chat/enroll", new JSONObject().put("device", extras.getString("device", "")).put("label", extras.getString("label", "")));
            out.putString("token", reply.getString("token"));
            out.putString("user", reply.getString("user"));
            out.putString("username", account.username());
        } catch (AccountApi.ApiError e) {
            out.putInt("status", e.status);
            out.putString("error", e.getMessage());
        } catch (Exception e) {
            out.putInt("status", 0);
        }
        return out;
    }
    @Override public String getType(Uri uri) {
        authorize();
        String path = endpoint(uri);
        if (!path.equals("status") && !path.equals("profile")) throw new IllegalArgumentException("Unknown DCS endpoint");
        return "vnd.android.cursor.item/vnd." + AUTHORITY + "." + path;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Read-only API"); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException("Read-only API"); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new UnsupportedOperationException("Read-only API"); }
    static void changed(Context context) {
        context.getContentResolver().notifyChange(Uri.parse("content://" + AUTHORITY + "/status"), null);
        context.getContentResolver().notifyChange(Uri.parse("content://" + AUTHORITY + "/profile"), null);
    }
}

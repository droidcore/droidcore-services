package online.bindb.droidcore.dcs;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.UUID;

final class CoreProfile {
    private final SharedPreferences prefs;
    CoreProfile(Context context) { prefs = context.getSharedPreferences("dcs_profile", Context.MODE_PRIVATE); }
    String name() { return prefs.getString("display_name", ""); }
    String id() { return prefs.getString("profile_id", ""); }
    boolean exists() { return !id().isEmpty(); }
    synchronized void save(String name) {
        String validated = ProfileRules.validate(name);
        String id = id();
        if (id.isEmpty()) id = UUID.randomUUID().toString();
        if (!prefs.edit().putString("display_name", validated).putString("profile_id", id).commit())
            throw new IllegalStateException("Could not save your profile.");
    }
    synchronized void clear() {
        if (!prefs.edit().clear().commit()) throw new IllegalStateException("Could not clear your profile.");
    }
}

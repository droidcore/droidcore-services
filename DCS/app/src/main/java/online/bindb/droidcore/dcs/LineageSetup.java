package online.bindb.droidcore.dcs;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

/**
 * Adds DroidCore to LineageOS's Setup Wizard through its device setup step.
 * The step belongs to the phone's own build first, so DroidCore stays out when that uses it.
 */
final class LineageSetup {
    static final String ACTION = "org.lineageos.settings.device.SUW_SETTINGS";
    private LineageSetup() {}

    static boolean running(Context c) { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 0) == 0; }
    private static ComponentName step(Context c) { return new ComponentName(c, "online.bindb.droidcore.dcs.LineageSetupStep"); }

    /** Runs at each boot. The step is off by default, and off again once the phone is set up. */
    static void prepare(Context c) {
        PackageManager pm = c.getPackageManager();
        boolean offer = running(c);
        if (offer) for (ResolveInfo other : pm.queryIntentActivities(new Intent(ACTION), 0)) if (!c.getPackageName().equals(other.activityInfo.packageName)) offer = false;
        int wanted = offer ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
        if (pm.getComponentEnabledSetting(step(c)) != wanted) pm.setComponentEnabledSetting(step(c), wanted, PackageManager.DONT_KILL_APP);
    }
}

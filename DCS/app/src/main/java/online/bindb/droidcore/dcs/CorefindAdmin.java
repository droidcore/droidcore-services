package online.bindb.droidcore.dcs;
import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
/** Standard removable Android administrator. Only force-lock is requested. */
public final class CorefindAdmin extends DeviceAdminReceiver {
    @Override public CharSequence onDisableRequested(Context context,Intent intent){return "Disabling protection stops Corefind screen locking. You can still remove DroidCore using normal Android or recovery tools.";}
}

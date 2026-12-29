package online.bindb.droidcore.dcs;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public final class CorefindBoot extends BroadcastReceiver{
 @Override public void onReceive(Context c,Intent intent){if(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())&&new CorefindStore(c).active()&&CorefindStore.notifications(c)){try{c.startForegroundService(new Intent(c,CorefindService.class));}catch(RuntimeException ignored){}}}
}

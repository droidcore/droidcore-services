package online.bindb.droidcore.dcs;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public final class CorefindBoot extends BroadcastReceiver{
 @Override public void onReceive(Context c,Intent intent){
  if(!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))return;
  LineageSetup.prepare(c);
  CorefindService.start(c);
 }
}

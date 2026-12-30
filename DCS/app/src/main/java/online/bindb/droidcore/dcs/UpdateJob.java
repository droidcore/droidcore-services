package online.bindb.droidcore.dcs;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.Build;

/** Opt-in checks only; automatic background execution never downloads or installs an APK. */
public final class UpdateJob extends JobService {
    private static final int JOB=19745; private static final String CHANNEL="dc_release_updates";private volatile boolean stopped;
    static boolean enabled(Context c){return c.getSharedPreferences("dc_updates",MODE_PRIVATE).getBoolean("enabled",false);}
    static void set(Context c,boolean on){JobScheduler scheduler=c.getSystemService(JobScheduler.class);if(!on){scheduler.cancel(JOB);NotificationManager n=c.getSystemService(NotificationManager.class);if(n!=null)n.cancel(JOB);c.getSharedPreferences("dc_updates",MODE_PRIVATE).edit().putBoolean("enabled",false).apply();return;}
        JobInfo info=new JobInfo.Builder(JOB,new ComponentName(c,UpdateJob.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(24L*60*60*1000).setPersisted(true).build();boolean scheduled=scheduler.schedule(info)==JobScheduler.RESULT_SUCCESS;c.getSharedPreferences("dc_updates",MODE_PRIVATE).edit().putBoolean("enabled",scheduled).apply();}
    @Override public boolean onStartJob(JobParameters p){stopped=false;if(!enabled(this))return false;new Thread(()->{try{UpdateClient.Candidate c=UpdateClient.check(this);if(c!=null&&!stopped&&enabled(this))notifyUpdate(c.version);}catch(Exception ignored){}finally{if(!stopped)jobFinished(p,false);}}).start();return true;}
    @Override public boolean onStopJob(JobParameters p){stopped=true;return false;}
    private void notifyUpdate(String version){NotificationManager nm=getSystemService(NotificationManager.class);if(!nm.areNotificationsEnabled())return;if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,getString(R.string.updates_title),NotificationManager.IMPORTANCE_DEFAULT));Intent i=new Intent(this,UpdateActivity.class);PendingIntent open=PendingIntent.getActivity(this,JOB,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);nm.notify(JOB,b.setContentTitle(getString(R.string.updates_available)).setContentText(getString(R.string.version,version)).setSmallIcon(R.drawable.ic_settings_droidcore).setContentIntent(open).setAutoCancel(true).build());}
}

package online.bindb.droidcore.dcs;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

public final class CorefindService extends Service {
    private static final String CHANNEL="corefind_device";private static final int ID=4301;
    private static final String STOP="online.bindb.droidcore.dcs.STOP_RING";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable ringTimeout=this::stopRing;
    private ScheduledExecutorService worker;private Ringtone ring;private CorefindStore store;private volatile boolean running;
    @Override public void onCreate(){super.onCreate();store=new CorefindStore(this);}
    @Override public IBinder onBind(Intent intent){return null;}
    private Notification notification(boolean ringing){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26){NotificationChannel channel=new NotificationChannel(CHANNEL,"Corefind",NotificationManager.IMPORTANCE_LOW);channel.setDescription("Shows when lost-device recovery is connected.");nm.createNotificationChannel(channel);}
        JSONObject lost=store.lost();boolean activeLost=lost!=null;String contact=activeLost?lost.optString("contact",""):"";if(contact.length()>320)contact="";
        PendingIntent open=PendingIntent.getActivity(this,activeLost?2:0,new Intent(this,activeLost?LostModeActivity.class:CorefindActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_device).setContentTitle(activeLost?"DroidCore Lock":ringing?"Corefind is ringing":"Corefind enabled").setContentText(activeLost?(contact.isEmpty()?"Your device was locked. Tap to view Lost Mode.":contact):ringing?"Tap to manage this device.":"Your enrolled device can receive ring and lock requests.").setVisibility(activeLost?Notification.VISIBILITY_PUBLIC:Notification.VISIBILITY_PRIVATE).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true);
        if(activeLost&&!contact.isEmpty())b.setStyle(new Notification.BigTextStyle().bigText("Your device was locked. "+contact));
        if(ringing){PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,CorefindService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);b.addAction(new Notification.Action.Builder(R.drawable.ic_device,"Stop ring",stop).build());}
        return b.build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(!store.active()||!CorefindStore.notifications(this)){stopSelf();return START_NOT_STICKY;}
        startForeground(ID,notification(ring!=null));
        if(intent!=null&&STOP.equals(intent.getAction()))stopRing();
        if(worker==null){running=true;worker=Executors.newSingleThreadScheduledExecutor();worker.scheduleWithFixedDelay(this::poll,0,20,TimeUnit.SECONDS);}
        return START_STICKY;
    }
    private void poll(){
        if(!running||!store.active()||!CorefindStore.notifications(this)){main.post(this::stopSelf);return;}
        try{
            JSONObject response=AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/poll",new JSONObject().put("admin",CorefindStore.lockEnabled(this)).put("lost_mode_v1",true),store.token());
            store.updateLost(response.optJSONObject("lost_mode"));main.post(()->{if(running)getSystemService(NotificationManager.class).notify(ID,notification(ring!=null));});
            JSONObject command=response.optJSONObject("command");if(command==null)return;
            String id=command.getString("id"),kind=command.getString("action");
            if(!id.matches("[0-9a-f-]{36}")||command.getLong("expires")<=response.getLong("server_time"))return;
            main.post(()->execute(id,kind));
        }catch(AccountApi.ApiError e){if(e.status==401)main.post(()->{CorefindStore.localStop(this);stopSelf();});}
        catch(Exception ignored){/* no secret or command data in logs; next poll retries */}
    }
    private void execute(String id,String kind){
        if(!running||!store.active())return;boolean success=false;
        try{
            if("lock".equals(kind)&&CorefindStore.lockEnabled(this)){DevicePolicyManager d=getSystemService(DevicePolicyManager.class);d.lockNow();success=true;}
            else if("ring".equals(kind)){stopRing();ring=RingtoneManager.getRingtone(this,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));if(ring!=null){ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());if(Build.VERSION.SDK_INT>=28)ring.setLooping(true);ring.play();success=true;getSystemService(NotificationManager.class).notify(ID,notification(true));main.postDelayed(ringTimeout,30000);}}
        }catch(RuntimeException ignored){}
        final boolean done=success;ScheduledExecutorService w=worker;
        if(w!=null&&!w.isShutdown())try{w.execute(()->{try{JSONObject response=AccountApi.request(AccountApi.BASE_URL,"/v1/corefind/ack",new JSONObject().put("command_id",id).put("success",done),store.token());store.updateLost(response.optJSONObject("lost_mode"));main.post(()->{if(running)getSystemService(NotificationManager.class).notify(ID,notification(ring!=null));});}catch(Exception ignored){}});}catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    private void stopRing(){main.removeCallbacks(ringTimeout);if(ring!=null){try{ring.stop();}catch(RuntimeException ignored){}ring=null;}if(running)getSystemService(NotificationManager.class).notify(ID,notification(false));}
    @Override public void onDestroy(){running=false;if(worker!=null)worker.shutdownNow();worker=null;main.removeCallbacksAndMessages(null);stopRing();stopForeground(true);super.onDestroy();}
}

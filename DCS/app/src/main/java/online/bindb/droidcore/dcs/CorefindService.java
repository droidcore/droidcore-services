package online.bindb.droidcore.dcs;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Asks for ring and lock commands while Corefind is on, always with a visible notification. */
public final class CorefindService extends Service {
    private static final String CHANNEL = "corefind_device";
    private static final int ID = 4301, LOST_ID = 4302;
    private static final String STOP = "online.bindb.droidcore.dcs.STOP_RING";
    private static final int RING_MS = 30000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable ringTimeout = this::stopRing;
    private final PollSchedule schedule = new PollSchedule();
    private CorefindStore store;
    private ScheduledExecutorService worker;
    private ScheduledFuture<?> next;
    private ConnectivityManager.NetworkCallback network;
    private volatile boolean running, online = true;
    /** A result the server hasn't confirmed yet. Used on the worker thread only. */
    private JSONObject unsent;
    private Ringtone ring;
    private int volume = -1;
    private String lostShown;

    /** Start only when the owner turned Corefind on and its notification can be seen. */
    static void start(Context c) {
        if (!new CorefindStore(c).active() || !CorefindStore.notifications(c)) return;
        Intent intent = new Intent(c, CorefindService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent);
            else c.startService(intent);
        } catch (RuntimeException ignored) {
            // Android may refuse from the background. Opening Corefind starts it again.
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new CorefindStore(this);
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(ID, notification());
        if (!store.active() || !CorefindStore.notifications(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && STOP.equals(intent.getAction())) stopRing();
        if (worker == null) {
            running = true;
            worker = Executors.newSingleThreadScheduledExecutor();
            pollIn(0);
            watchNetwork();
        }
        return START_STICKY;
    }
    @Override public void onDestroy() {
        running = false;
        if (network != null) getSystemService(ConnectivityManager.class).unregisterNetworkCallback(network);
        if (worker != null) worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
        stopRing();
        getSystemService(NotificationManager.class).cancel(LOST_ID);
        stopForeground(true);
        super.onDestroy();
    }

    // --- Polling ---------------------------------------------------------

    /** Rest while there is no network, and ask at once when it returns. */
    private void watchNetwork() {
        network = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network n) { online = true; pollIn(1); }
            @Override public void onLost(Network n) { online = false; }
        };
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(network);
    }
    private synchronized void pollIn(int seconds) {
        if (!running) return;
        if (next != null) next.cancel(false);
        try { next = worker.schedule(this::poll, seconds, TimeUnit.SECONDS); }
        catch (RejectedExecutionException ignored) {}
    }
    private void poll() {
        if (!running) return;
        if (!store.active() || !CorefindStore.notifications(this)) { main.post(this::stopSelf); return; }
        boolean success = false;
        try {
            if (unsent != null) sendResult();
            JSONObject reply = AccountApi.request("/v1/corefind/poll", new JSONObject().put("admin", CorefindStore.lockEnabled(this)).put("lost_mode_v1", true), store.token());
            success = true;
            store.updateLost(reply.optJSONObject("lost_mode"));
            main.post(this::refresh);
            JSONObject command = reply.optJSONObject("command");
            if (command != null) {
                String id = command.getString("id"), action = command.getString("action");
                if (id.matches("[0-9a-f-]{36}") && command.getLong("expires") > reply.getLong("server_time")) main.post(() -> execute(id, action));
            }
        } catch (AccountApi.ApiError e) {
            // The phone was removed on the website or used a removal code.
            if (e.status == 401) { main.post(() -> { CorefindStore.localStop(this); stopSelf(); }); return; }
        } catch (Exception ignored) {
            // Never log requests or replies. The next poll tries again.
        }
        int delay = schedule.after(success);
        if (online) pollIn(delay);
    }
    private void sendResult() throws Exception {
        try {
            JSONObject reply = AccountApi.request("/v1/corefind/ack", unsent, store.token());
            store.updateLost(reply.optJSONObject("lost_mode"));
            main.post(this::refresh);
        } catch (AccountApi.ApiError e) {
            // 404 means the command expired, so there is nothing left to report.
            if (e.status != 404) throw e;
        }
        unsent = null;
    }

    // --- Commands --------------------------------------------------------

    private void execute(String id, String action) {
        if (!running || !store.active()) return;
        boolean done = false;
        try {
            if (action.equals("lock")) done = lock();
            else if (action.equals("ring")) done = startRing();
        } catch (RuntimeException ignored) {
            // Reported as failed below.
        }
        boolean success = done;
        try {
            worker.execute(() -> {
                try {
                    unsent = new JSONObject().put("command_id", id).put("success", success);
                    sendResult();
                } catch (Exception ignored) {
                    // Kept in "unsent" for the next poll.
                }
            });
        } catch (RejectedExecutionException ignored) {}
    }
    private boolean lock() {
        if (!CorefindStore.lockEnabled(this)) return false;
        getSystemService(DevicePolicyManager.class).lockNow();
        return true;
    }
    private boolean startRing() {
        stopRing();
        ring = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
        if (ring == null) return false;
        ring.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        if (Build.VERSION.SDK_INT >= 28) ring.setLooping(true);
        AudioManager audio = getSystemService(AudioManager.class);
        try {
            int before = audio.getStreamVolume(AudioManager.STREAM_ALARM);
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            volume = before;
        } catch (SecurityException ignored) {
            // Do Not Disturb can protect the volume. It still rings at the current level.
        }
        ring.play();
        refresh();
        main.postDelayed(ringTimeout, RING_MS);
        return true;
    }
    private void stopRing() {
        main.removeCallbacks(ringTimeout);
        if (ring == null) return;
        ring.stop();
        ring = null;
        if (volume >= 0) try { getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_ALARM, volume, 0); } catch (SecurityException ignored) {}
        volume = -1;
        refresh();
    }

    // --- Notification ----------------------------------------------------

    private void refresh() {
        if (!running) return;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.notify(ID, notification());
        showLost(manager);
    }
    private Notification.Builder builder(String channel, int name, int description, int importance) {
        if (Build.VERSION.SDK_INT < 26) return new Notification.Builder(this).setSmallIcon(R.drawable.ic_device);
        NotificationChannel c = new NotificationChannel(channel, getString(name), importance);
        c.setDescription(getString(description));
        c.setSound(null, null);
        c.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        getSystemService(NotificationManager.class).createNotificationChannel(c);
        return new Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_device);
    }
    private PendingIntent open(int request, Class<?> page) {
        return PendingIntent.getActivity(this, request, new Intent(this, page), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private Notification notification() {
        Notification.Builder b = builder(CHANNEL, R.string.corefind_title, R.string.notification_channel, NotificationManager.IMPORTANCE_LOW)
            .setContentTitle(getString(ring != null ? R.string.notification_ringing : R.string.notification_on)).setContentText(getString(R.string.notification_text))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open(0, CorefindActivity.class)).setOngoing(true).setOnlyAlertOnce(true);
        if (ring != null) {
            PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CorefindService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(null, getString(R.string.notification_stop), stop).build());
        }
        return b.build();
    }
    /** For whoever finds the phone. Android hides silent notifications on the lock screen, so this has its own channel. */
    private void showLost(NotificationManager manager) {
        JSONObject lost = store.lost();
        String shown = lost == null ? null : lost.optString("command_id");
        if (Objects.equals(shown, lostShown)) return;
        lostShown = shown;
        manager.cancel(LOST_ID);
        if (lost == null) return;
        String contact = lost.optString("contact");
        String text = contact.isEmpty() || contact.length() > 320 ? getString(R.string.notification_lost_text) : contact;
        manager.notify(LOST_ID, builder("corefind_lost", R.string.notification_lost_channel, R.string.notification_lost_channel_text, NotificationManager.IMPORTANCE_HIGH)
            .setContentTitle(getString(R.string.notification_lost)).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open(2, LostModeActivity.class)).setOngoing(true).build());
    }
}

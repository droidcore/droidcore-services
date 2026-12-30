package com.droidcore.corefind.lockedscreen;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Shows the owner's message over the lock screen while a phone is lost.
 *
 * It is an ordinary screen started by a visible notification. Android's own lock stays in charge:
 * emergency calls work, and the phone's PIN always opens the phone.
 */
public final class LostScreen {
    /** The app's screen where the owner ends lost mode. It must be declared in the same package. */
    public static final String ACTION_OWNER = "com.droidcore.corefind.action.OWNER";
    static final int MAX_MESSAGE = 320;
    private static final String CHANNEL = "corefind_lost";
    private static final int ID = 4302;
    /** True while the page covers the lock screen, also with the display off. */
    static boolean showing;

    private LostScreen() {}

    /** Readable before the first unlock, so it holds only what is meant for the lock screen. */
    static SharedPreferences state(Context c) {
        return c.getApplicationContext().createDeviceProtectedStorageContext().getSharedPreferences("lost_screen", Context.MODE_PRIVATE);
    }
    public static boolean active(Context c) { return state(c).contains("id"); }
    static String message(Context c) { return state(c).getString("message", ""); }

    /** Start lost mode, or update it when the owner sent a new request. */
    public static void show(Context c, String id, String message) {
        String text = message == null || message.length() > MAX_MESSAGE ? "" : message.trim();
        SharedPreferences s = state(c);
        boolean known = id.equals(s.getString("id", null)) && text.equals(message(c));
        s.edit().putString("id", id).putString("message", text).apply();
        if (!known || !showing) alert(c);
    }
    public static void clear(Context c) {
        // Before Android 11, clear() does not tell the open page that something changed.
        if (active(c)) state(c).edit().remove("id").remove("message").apply();
        c.getSystemService(NotificationManager.class).cancel(ID);
    }
    /** Call when the display turns off, so the message returns after someone unlocked the phone. */
    public static void onScreenOff(Context c) { if (active(c) && !showing) alert(c); }

    /** Android 14 and later let people turn this off. The message is then only a notification. */
    public static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager.class).canUseFullScreenIntent();
    }

    static void alert(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            // Android hides silent notifications on the lock screen, so this has its own channel.
            NotificationChannel channel = new NotificationChannel(CHANNEL, c.getString(R.string.lost_screen_channel), NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription(c.getString(R.string.lost_screen_channel_text));
            channel.setSound(null, null);
            channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            manager.createNotificationChannel(channel);
            b = new Notification.Builder(c, CHANNEL);
        } else b = new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH);
        String message = message(c), text = message.isEmpty() ? c.getString(R.string.lost_screen_no_message) : message;
        PendingIntent page = PendingIntent.getActivity(c, 0, new Intent(c, LostScreenActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        b.setSmallIcon(R.drawable.lost_screen_phone).setContentTitle(c.getString(R.string.lost_screen_title)).setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true).setContentIntent(page);
        if (allowed(c)) b.setFullScreenIntent(page, true);
        // Android opens the page only for a new notification.
        manager.cancel(ID);
        manager.notify(ID, b.build());
    }
}

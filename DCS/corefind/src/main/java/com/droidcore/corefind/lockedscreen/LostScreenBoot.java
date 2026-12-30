package com.droidcore.corefind.lockedscreen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarting a lost phone must not hide the owner's message. */
public final class LostScreenBoot extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(intent.getAction()) && LostScreen.active(c)) LostScreen.alert(c);
    }
}

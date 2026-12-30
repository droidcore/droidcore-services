package com.droidcore.corefind.lockedscreen;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** What someone who finds the phone sees. Back leads to the normal lock screen. */
public final class LostScreenActivity extends Activity {
    private static final Intent EMERGENCY = new Intent("com.android.phone.EmergencyDialer.DIAL")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    // Kept in a field, because SharedPreferences only holds listeners weakly.
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> draw();
    private SharedPreferences state;

    @SuppressWarnings("deprecation")
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
        state = LostScreen.state(this);
        state.registerOnSharedPreferenceChangeListener(changes);
        draw();
    }
    @Override protected void onResume() {
        super.onResume();
        LostScreen.showing = locked();
    }
    @Override protected void onStop() {
        super.onStop();
        // Stopping with the display on means someone left the page. With it off, the page is still on top.
        if (getSystemService(PowerManager.class).isInteractive()) LostScreen.showing = false;
    }
    @Override protected void onDestroy() {
        if (!isChangingConfigurations()) LostScreen.showing = false;
        state.unregisterOnSharedPreferenceChangeListener(changes);
        super.onDestroy();
    }
    private boolean locked() { return getSystemService(KeyguardManager.class).isKeyguardLocked(); }

    private void draw() {
        if (!LostScreen.active(this)) { finish(); return; }
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(24), dp(32), dp(24), dp(24));

        FrameLayout badge = new FrameLayout(this);
        badge.addView(new CookieView(this, getColor(R.color.lost_accent)), new FrameLayout.LayoutParams(-1, -1));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.lost_screen_phone);
        icon.setImageTintList(ColorStateList.valueOf(getColor(R.color.lost_on_accent)));
        badge.addView(icon, new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.CENTER));
        badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        column.addView(badge, new LinearLayout.LayoutParams(dp(136), dp(136)));

        TextView title = text(getString(R.string.lost_screen_title), 36, R.color.lost_text, true);
        title.setPadding(0, dp(24), 0, dp(8));
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        column.addView(title, new LinearLayout.LayoutParams(-1, -2));
        column.addView(text(getString(R.string.lost_screen_help), 16, R.color.lost_text, false), new LinearLayout.LayoutParams(-1, -2));

        String message = LostScreen.message(this);
        if (!message.isEmpty()) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(24), dp(20), dp(24), dp(24));
            card.setBackground(shape(R.color.lost_card, 28));
            card.addView(text(getString(R.string.lost_screen_message), 14, R.color.lost_text, false), new LinearLayout.LayoutParams(-1, -2));
            TextView words = text(message, 24, R.color.lost_text, true);
            words.setPadding(0, dp(8), 0, 0);
            card.addView(words, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(24);
            column.addView(card, lp);
        }
        column.addView(new View(this), new LinearLayout.LayoutParams(1, dp(16), 1));
        if (EMERGENCY.resolveActivity(getPackageManager()) != null)
            column.addView(button(R.string.lost_screen_emergency, R.color.lost_accent, R.color.lost_on_accent, this::emergency), wide());
        column.addView(button(R.string.lost_screen_owner, R.color.lost_card, R.color.lost_text, this::owner), wide());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(getColor(R.color.lost_background));
        FrameLayout center = new FrameLayout(this);
        int width = getResources().getConfiguration().screenWidthDp > 600 ? dp(560) : -1;
        center.addView(column, new FrameLayout.LayoutParams(width, -1, Gravity.CENTER_HORIZONTAL));
        scroll.addView(center, new FrameLayout.LayoutParams(-1, -1));
        scroll.setOnApplyWindowInsetsListener((v, i) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            }
            return i;
        });
        setContentView(scroll);
    }

    private void emergency() {
        try { startActivity(EMERGENCY); }
        catch (ActivityNotFoundException | SecurityException e) { finish(); }
    }
    /** Android asks for the PIN itself. DroidCore never sees it. */
    private void owner() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        if (Build.VERSION.SDK_INT < 26 || !keyguard.isKeyguardLocked()) { openOwner(); return; }
        keyguard.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { openOwner(); }
        });
    }
    private void openOwner() {
        try { startActivity(new Intent(LostScreen.ACTION_OWNER).setPackage(getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)); }
        catch (ActivityNotFoundException ignored) {}
        finish();
    }

    private int dp(float x) { return Math.round(x * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams wide() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        return lp;
    }
    private TextView text(CharSequence value, int sp, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(getColor(color));
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        if (strong) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(getColor(color));
        d.setCornerRadius(dp(radius));
        return d;
    }
    private Button button(int label, int fill, int ink, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(getColor(ink));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(64));
        b.setPadding(dp(24), dp(16), dp(24), dp(16));
        GradientDrawable mask = shape(fill, 32);
        mask.setColor(Color.WHITE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(getColor(ink) & 0x00FFFFFF | 0x33000000), shape(fill, 32), mask));
        b.setOnClickListener(v -> action.run());
        return b;
    }
}

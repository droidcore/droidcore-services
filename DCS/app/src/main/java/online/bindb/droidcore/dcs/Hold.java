package online.bindb.droidcore.dcs;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Runs an action after a long, still press. A shorter press stays a normal tap. */
final class Hold implements View.OnTouchListener {
    private final long time;
    private final Runnable action;
    private Runnable pending;
    private float x, y;
    private boolean held;

    Hold(long time, Runnable action) {
        this.time = time;
        this.action = action;
    }
    @SuppressLint("ClickableViewAccessibility") // Taps still go to the row's own click handling.
    @Override public boolean onTouch(View v, MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                held = false;
                x = e.getX();
                y = e.getY();
                pending = () -> {
                    held = true;
                    v.setPressed(false);
                    action.run();
                };
                v.postDelayed(pending, time);
                break;
            case MotionEvent.ACTION_MOVE:
                int slop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
                if (Math.abs(e.getX() - x) > slop || Math.abs(e.getY() - y) > slop) v.removeCallbacks(pending);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                v.removeCallbacks(pending);
                return held;
            default:
        }
        return false;
    }
}

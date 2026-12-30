package com.droidcore.corefind.lockedscreen;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** The soft scalloped shape used by Material 3 Expressive. */
final class CookieView extends View {
    private static final int LOBES = 9;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    CookieView(Context c, int color) {
        super(c);
        paint.setColor(color);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        path.rewind();
        float middle = Math.min(w, h) / 2f;
        for (int step = 0; step < 360; step++) {
            double angle = Math.toRadians(step);
            double radius = middle * (0.955 + 0.045 * Math.cos(LOBES * angle));
            float x = (float) (w / 2f + radius * Math.sin(angle)), y = (float) (h / 2f - radius * Math.cos(angle));
            if (step == 0) path.moveTo(x, y);
            else path.lineTo(x, y);
        }
        path.close();
    }
    @Override protected void onDraw(Canvas canvas) { canvas.drawPath(path, paint); }
}

package com.keshav.offlineassistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** The little voice bars that dance while Panther is listening. */
public class WaveView extends View {

    private final float[] bars = new float[26];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public WaveView(Context c) {
        super(c);
        paint.setColor(Color.parseColor("#6EA8FF"));
        for (int i = 0; i < bars.length; i++) bars[i] = 0.08f;
    }

    /** level is 0 (silence) to 1 (loud). */
    public void push(float level) {
        float v = level;
        if (v < 0.05f) v = 0.05f;
        if (v > 1f) v = 1f;
        System.arraycopy(bars, 1, bars, 0, bars.length - 1);
        bars[bars.length - 1] = v;
        invalidate();
    }

    public void decay() {
        System.arraycopy(bars, 1, bars, 0, bars.length - 1);
        bars[bars.length - 1] = 0.08f;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        int n = bars.length;
        float slot = w / n;
        float barW = slot * 0.55f;
        for (int i = 0; i < n; i++) {
            float bh = h * bars[i];
            if (bh < h * 0.08f) bh = h * 0.08f;
            float cx = slot * i + slot / 2f;
            rect.set(cx - barW / 2f, (h - bh) / 2f, cx + barW / 2f, (h + bh) / 2f);
            canvas.drawRoundRect(rect, barW / 2f, barW / 2f, paint);
        }
    }
}

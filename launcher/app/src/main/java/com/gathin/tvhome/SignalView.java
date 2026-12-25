package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** Four small Wi-Fi signal bars. Display only: not focusable, not clickable. */
public class SignalView extends View {
    private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint off = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int level;          // 0..4
    private boolean offline;

    public SignalView(Context c, AttributeSet a) {
        super(c, a);
        on.setColor(0xF2FFFFFF);
        off.setColor(0x33FFFFFF);
        setFocusable(false);
        setClickable(false);
    }

    /** level 0..4; offline draws all bars dim. */
    public void setLevel(int level, boolean offline) {
        level = Math.max(0, Math.min(4, level));
        if (level == this.level && offline == this.offline) return;
        this.level = level;
        this.offline = offline;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension((int) (22 * d), (int) (16 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float barW = 3.5f * d, gap = 1.8f * d, radius = 1.4f * d;
        float baseY = getHeight();
        for (int i = 0; i < 4; i++) {
            float bh = (4f + i * 3.2f) * d;
            float left = i * (barW + gap);
            r.set(left, baseY - bh, left + barW, baseY);
            c.drawRoundRect(r, radius, radius, (!offline && i < level) ? on : off);
        }
    }
}

package com.yg.todayusage;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** 排行行底部的时长比例条。 */
final class UsageBar extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int trackColor;
    private final int fillColor;
    private float ratio;

    UsageBar(Context c, int trackColor, int fillColor) {
        super(c);
        this.trackColor = trackColor;
        this.fillColor = fillColor;
    }

    void setRatio(float r) {
        ratio = Math.max(0f, Math.min(1f, r));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float h = getHeight();
        if (h <= 0) return;
        float r = h / 2f;
        paint.setColor(trackColor);
        canvas.drawRoundRect(0, 0, getWidth(), h, r, r, paint);
        if (ratio > 0f) {
            float w = getWidth() * ratio;
            if (w < h) w = Math.min(h, getWidth());
            paint.setColor(fillColor);
            canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        }
    }
}

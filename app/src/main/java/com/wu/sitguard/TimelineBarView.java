package com.wu.sitguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Horizontal session timeline: each sample coloured good / bad / away. */
public class TimelineBarView extends View {

    private int[] data = new int[0];
    private long stepMs = 5000;

    private final Paint seg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float d;

    public TimelineBarView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        txt.setColor(Ui.DIM);
        txt.setTextSize(10 * d);
        txt.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        bg.setColor(0xFF1A2740);
    }

    public void setData(int[] timeline, long stepMs) {
        this.data = timeline == null ? new int[0] : timeline;
        this.stepMs = Math.max(1000, stepMs);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float top = 2 * d, barH = 22 * d;
        rect.set(0, top, w, top + barH);
        float r = 6 * d;
        if (data.length == 0) {
            c.drawRoundRect(rect, r, r, bg);
            return;
        }
        // rounded background then segments clipped by drawing inset rounded rects per run
        c.drawRoundRect(rect, r, r, bg);
        float sw = w / data.length;
        int i = 0;
        while (i < data.length) {
            int st = data[i];
            int j = i;
            while (j < data.length && data[j] == st) j++;
            seg.setColor(st == 0 ? Ui.LIME : st == 1 ? Ui.AMBER : 0xFF3A4C6B);
            float l = i * sw, rr = j * sw;
            float inset = 0.6f * d;
            c.drawRect(l + (i == 0 ? 0 : inset), top + inset, rr - (j == data.length ? 0 : inset), top + barH - inset, seg);
            i = j;
        }
        // time labels
        long totalSec = Math.round(data.length * stepMs / 1000.0);
        String l0 = "0:00";
        String l1 = fmt(totalSec);
        String lm = fmt(totalSec / 2);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float ty = top + barH + 4 * d - fm.ascent;
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText(l0, 0, ty, txt);
        txt.setTextAlign(Paint.Align.CENTER);
        c.drawText(lm, w / 2f, ty, txt);
        txt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(l1, w, ty, txt);
    }

    private static String fmt(long s) {
        return (s / 60) + ":" + String.format(java.util.Locale.US, "%02d", s % 60);
    }
}

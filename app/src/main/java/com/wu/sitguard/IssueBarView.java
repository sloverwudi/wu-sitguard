package com.wu.sitguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** One issue row: name + value on the first line, proportion bar underneath. */
public class IssueBarView extends View {

    private String name = "", value = "";
    private float frac = 0f;
    private int color = Ui.AMBER;

    private final Paint nameP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public IssueBarView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        nameP.setColor(Ui.TEXT);
        nameP.setTextSize(13 * d);
        nameP.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        valP.setColor(Ui.SUB);
        valP.setTextSize(12.5f * d);
        valP.setTextAlign(Paint.Align.RIGHT);
        track.setColor(0xFF1A2740);
    }

    public void bind(String name, String value, float frac, int color) {
        this.name = name;
        this.value = value;
        this.frac = Math.max(0f, Math.min(1f, frac));
        this.color = color;
        bar.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        Paint.FontMetrics fm = nameP.getFontMetrics();
        float baseline = 3 * d - fm.ascent;
        c.drawText(name, 0, baseline, nameP);
        c.drawText(value, w, baseline, valP);
        float top = h - 9 * d;
        float bh = 7 * d;
        c.drawRoundRect(0, top, w, top + bh, bh / 2, bh / 2, track);
        if (frac > 0) {
            float bw = Math.max(bh, w * frac);
            c.drawRoundRect(0, top, bw, top + bh, bh / 2, bh / 2, bar);
        }
    }
}

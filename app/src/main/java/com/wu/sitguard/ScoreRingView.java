package com.wu.sitguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** Circular score gauge with the score number and grade label in the centre. */
public class ScoreRingView extends View {

    private float score = 0f;
    private String grade = "";
    private int color = Ui.LIME;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cap = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private float d;

    public ScoreRingView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(11 * d);
        track.setColor(0xFF1A2740);

        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(11 * d);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(color);

        num.setTextAlign(Paint.Align.CENTER);
        num.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        num.setColor(Ui.TEXT);

        cap.setTextAlign(Paint.Align.CENTER);
        cap.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        cap.setColor(Ui.SUB);

        sub.setTextAlign(Paint.Align.CENTER);
        sub.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        sub.setTextSize(14 * d);
    }

    public void setData(float score, String grade, int color) {
        this.score = Math.max(0f, Math.min(100f, score));
        this.grade = grade == null ? "" : grade;
        this.color = color;
        arc.setColor(color);
        sub.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float r = Math.min(w, h) * 0.5f - 10 * d;
        float cx = w * 0.5f, cy = h * 0.5f;
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(oval, 0, 360, false, track);
        c.drawArc(oval, -90, 360f * score / 100f, false, arc);

        num.setTextSize(r * 0.56f);
        c.drawText(String.valueOf(Math.round(score)), cx, cy + r * 0.16f, num);
        sub.setTextSize(r * 0.24f);
        c.drawText(grade, cx, cy + r * 0.56f, sub);
        cap.setTextSize(r * 0.17f);
        c.drawText("综合评分", cx, cy - r * 0.42f, cap);
    }
}

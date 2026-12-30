package com.wu.sitguard;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small UI helpers: colours, dp/sp, rounded backgrounds, text views. */
public final class Ui {
    public static final int BG = 0xFF0B1220;
    public static final int BG2 = 0xFF0F1828;
    public static final int CARD = 0xFF121C2E;
    public static final int CARD2 = 0xFF1A2740;
    public static final int LINE = 0xFF24334F;
    public static final int TEXT = 0xFFEAF2FF;
    public static final int SUB = 0xFF8FA3BF;
    public static final int DIM = 0xFF5D6F8C;
    public static final int LIME = 0xFFC8FF4D;
    public static final int CYAN = 0xFF35E0D0;
    public static final int AMBER = 0xFFFFB547;
    public static final int RED = 0xFFFF5C7A;
    public static final int ON_LIME = 0xFF0B1220;

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static float sp(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(int fill, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable round(int fill, float radiusPx, int strokeColor, float strokePx) {
        GradientDrawable g = round(fill, radiusPx);
        g.setStroke(Math.max(1, Math.round(strokePx)), strokeColor);
        return g;
    }

    public static TextView tv(Context c, String s, float spSize, int color, boolean medium) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    /** Pad the root view by the system bars so content is never drawn under the status/nav bar. */
    public static void fitSystemBars(View v) {
        v.setOnApplyWindowInsetsListener((view, insets) -> {
            int l, t, r, b;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                l = i.left;
                t = i.top;
                r = i.right;
                b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft();
                t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight();
                b = insets.getSystemWindowInsetBottom();
            }
            view.setPadding(l, t, r, b);
            return insets;
        });
    }

    public static int statusColor(int status) {
        return status == 0 ? LIME : status == 1 ? AMBER : RED;
    }

    public static String statusText(int status) {
        return status == 0 ? "良好" : status == 1 ? "注意" : "需改善";
    }
}

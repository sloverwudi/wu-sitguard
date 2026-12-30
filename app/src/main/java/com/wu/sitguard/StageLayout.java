package com.wu.sitguard;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Stage that keeps its PreviewView + SkeletonOverlayView in a centred 3:4 portrait rectangle,
 * while HUD children (status chip, live panel, countdown, progress bar) use the full area.
 */
public class StageLayout extends FrameLayout {

    private View previewChild;
    private View overlayChild;

    public StageLayout(Context c) {
        super(c);
    }

    public StageLayout(Context c, AttributeSet a) {
        super(c, a);
    }

    /** First child is laid out inside the 3:4 rect, second child (overlay) matches it. */
    public void setStageChildren(View preview, View overlay) {
        this.previewChild = preview;
        this.overlayChild = overlay;
    }

    private int innerW, innerH, innerL, innerT;

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        int w = getMeasuredWidth(), h = getMeasuredHeight();
        if (w <= 0 || h <= 0) {
            innerW = w;
            innerH = h;
            innerL = 0;
            innerT = 0;
            return;
        }
        if ((double) w / h > 0.75) {
            innerH = h;
            innerW = Math.round(h * 0.75f);
        } else {
            innerW = w;
            innerH = Math.round(w / 0.75f);
        }
        innerL = (w - innerW) / 2;
        innerT = (h - innerH) / 2;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (previewChild != null && overlayChild != null) {
            previewChild.layout(innerL, innerT, innerL + innerW, innerT + innerH);
            overlayChild.layout(innerL, innerT, innerL + innerW, innerT + innerH);
        }
    }
}

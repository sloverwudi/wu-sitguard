package com.wu.sitguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Live skeleton overlay for the sitting monitor. Supports horizontal mirroring (front camera preview) and alert tint. */
public class SkeletonOverlayView extends View {

    private PoseFrame frame;
    private boolean mirror;
    private boolean alert;

    private final Paint boneL = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boneR = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boneT = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint joint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint desk = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path deskPath = new Path();

    private static final int COL_LEFT = 0xFF35E0D0;
    private static final int COL_RIGHT = 0xFFC8FF4D;
    private static final int COL_TORSO = 0xFFEAF2FF;
    private static final int COL_ALERT = 0xFFFF5C7A;

    private static final int[][] SIDE_CONN = {
            {11, 13}, {13, 15}, {11, 23}, {23, 25}
    };
    private static final int[][] SIDE_R_CONN = {
            {12, 14}, {14, 16}, {12, 24}, {24, 26}
    };
    private static final int[] JOINTS_L = {11, 13, 15, 23, 25};
    private static final int[] JOINTS_R = {12, 14, 16, 24, 26};

    public SkeletonOverlayView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        float d = c.getResources().getDisplayMetrics().density;
        boneL.setStyle(Paint.Style.STROKE);
        boneL.setStrokeWidth(2.6f * d);
        boneL.setStrokeCap(Paint.Cap.ROUND);
        boneL.setAlpha(230);
        boneR.setStyle(Paint.Style.STROKE);
        boneR.setStrokeWidth(2.6f * d);
        boneR.setStrokeCap(Paint.Cap.ROUND);
        boneR.setAlpha(230);
        boneT.setStyle(Paint.Style.STROKE);
        boneT.setStrokeWidth(2.2f * d);
        boneT.setStrokeCap(Paint.Cap.ROUND);
        boneT.setAlpha(200);
        halo.setStyle(Paint.Style.FILL);
        joint.setStyle(Paint.Style.FILL);
        desk.setStyle(Paint.Style.STROKE);
        desk.setStrokeWidth(1.5f * d);
        desk.setColor(0xFFC8FF4D);
        desk.setAlpha(100);
        applyColors();
    }

    private void applyColors() {
        boneL.setColor(alert ? COL_ALERT : COL_LEFT);
        boneR.setColor(alert ? COL_ALERT : COL_RIGHT);
        boneT.setColor(alert ? COL_ALERT : COL_TORSO);
    }

    public void setFrame(PoseFrame f) {
        this.frame = f;
        invalidate();
    }

    public void setMirror(boolean m) {
        this.mirror = m;
        invalidate();
    }

    public void setAlert(boolean a) {
        if (this.alert != a) {
            this.alert = a;
            applyColors();
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        PoseFrame f = frame;
        if (f == null) return;
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (mirror) {
            c.save();
            c.scale(-1f, 1f, w * 0.5f, h * 0.5f);
        }

        // subtle desk line at hip height
        float hipY = 0.5f * (py(f, 23, h) + py(f, 24, h));
        deskPath.reset();
        deskPath.moveTo(w * 0.10f, hipY + 4);
        deskPath.lineTo(w * 0.90f, hipY + 4);
        c.drawPath(deskPath, desk);

        float d = getResources().getDisplayMetrics().density;
        // torso: shoulders, hips, spine
        float sx = 0.5f * (px(f, 11, w) + px(f, 12, w)), sy = 0.5f * (py(f, 11, h) + py(f, 12, h));
        float hx = 0.5f * (px(f, 23, w) + px(f, 24, w)), hy = hipY;
        c.drawLine(px(f, 11, w), py(f, 11, h), px(f, 12, w), py(f, 12, h), boneT);
        c.drawLine(px(f, 23, w), py(f, 23, h), px(f, 24, w), py(f, 24, h), boneT);
        c.drawLine(sx, sy, hx, hy, boneT);
        c.drawLine(sx, sy, px(f, 0, w), py(f, 0, h), boneT);
        // neck line to eyes midpoint for head tilt
        float ex = 0.5f * (px(f, 2, w) + px(f, 5, w)), ey = 0.5f * (py(f, 2, h) + py(f, 5, h));
        c.drawLine(px(f, 2, w), py(f, 2, h), px(f, 5, w), py(f, 5, h), boneT);
        c.drawLine(px(f, 0, w), py(f, 0, h), ex, ey, boneT);

        for (int[] cn : SIDE_CONN) c.drawLine(px(f, cn[0], w), py(f, cn[0], h), px(f, cn[1], w), py(f, cn[1], h), boneL);
        for (int[] cn : SIDE_R_CONN) c.drawLine(px(f, cn[0], w), py(f, cn[0], h), px(f, cn[1], w), py(f, cn[1], h), boneR);

        drawJoints(c, f, JOINTS_L, w, h, alert ? COL_ALERT : COL_LEFT, d);
        drawJoints(c, f, JOINTS_R, w, h, alert ? COL_ALERT : COL_RIGHT, d);

        // head
        halo.setColor(alert ? 0x33FF5C7A : 0x33EAF2FF);
        c.drawCircle(px(f, 0, w), py(f, 0, h), 15 * d, halo);
        joint.setColor(alert ? COL_ALERT : COL_TORSO);
        c.drawCircle(px(f, 0, w), py(f, 0, h), 4 * d, joint);
        joint.setColor(0xFFFFFFFF);
        c.drawCircle(px(f, 2, w), py(f, 2, h), 2.2f * d, joint);
        c.drawCircle(px(f, 5, w), py(f, 5, h), 2.2f * d, joint);

        if (mirror) c.restore();
    }

    private void drawJoints(Canvas c, PoseFrame f, int[] idx, float w, float h, int color, float d) {
        halo.setColor((color & 0x00FFFFFF) | 0x44000000);
        for (int k : idx) c.drawCircle(px(f, k, w), py(f, k, h), 10 * d, halo);
        joint.setColor(color);
        for (int k : idx) c.drawCircle(px(f, k, w), py(f, k, h), 4.2f * d, joint);
        joint.setColor(0xFFFFFFFF);
        for (int k : idx) c.drawCircle(px(f, k, w), py(f, k, h), 1.4f * d, joint);
    }

    private static float px(PoseFrame f, int k, float w) {
        return f.x[k] * w;
    }

    private static float py(PoseFrame f, int k, float h) {
        return f.y[k] * h;
    }
}

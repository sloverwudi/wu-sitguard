package com.wu.sitguard;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Log;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult;

/** Thin wrapper around MediaPipe PoseLandmarker (LIVE_STREAM mode, single pose, CPU). */
public class PoseTracker {
    private static final String TAG = "PoseTracker";

    public interface Listener {
        /** Called on a MediaPipe worker thread. */
        void onPose(PoseLandmarkerResult result, long tsMs);

        void onTrackerError(String msg);
    }

    private PoseLandmarker landmarker;
    private Listener listener;
    private long lastTs = -1;

    public boolean init(Context context, Listener l) {
        this.listener = l;
        try {
            BaseOptions base = BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_full.task")
                    .setDelegate(Delegate.CPU)
                    .build();
            PoseLandmarker.PoseLandmarkerOptions options = PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumPoses(1)
                    .setMinPoseDetectionConfidence(0.5f)
                    .setMinPosePresenceConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .setResultListener((result, input) -> {
                        Listener li = listener;
                        if (li != null) li.onPose(result, result.timestampMs());
                    })
                    .setErrorListener(e -> {
                        Log.w(TAG, "mp error", e);
                        Listener li = listener;
                        if (li != null) li.onTrackerError(String.valueOf(e.getMessage()));
                    })
                    .build();
            landmarker = PoseLandmarker.createFromOptions(context, options);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "init failed", t);
            if (l != null) l.onTrackerError(String.valueOf(t.getMessage()));
            return false;
        }
    }

    /** Feed an upright bitmap. tsMs must be monotonically increasing. */
    public void detect(Bitmap upright, long tsMs) {
        PoseLandmarker p = landmarker;
        if (p == null) return;
        if (tsMs <= lastTs) tsMs = lastTs + 1;
        lastTs = tsMs;
        try {
            MPImage img = new BitmapImageBuilder(upright).build();
            p.detectAsync(img, tsMs);
        } catch (Throwable t) {
            Log.w(TAG, "detectAsync", t);
        }
    }

    public void close() {
        try {
            if (landmarker != null) landmarker.close();
        } catch (Throwable ignored) {
        }
        landmarker = null;
        listener = null;
    }
}

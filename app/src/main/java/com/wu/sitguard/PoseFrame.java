package com.wu.sitguard;

/** One pose observation: 33 MediaPipe landmarks in normalised image coordinates. Pure data. */
public class PoseFrame {
    public long t;                  // monotonic ms (elapsedRealtime)
    public int w, h;                // upright bitmap size
    public final float[] x = new float[33];   // 0..1 of width
    public final float[] y = new float[33];   // 0..1 of height
    public final float[] z = new float[33];
    public final float[] vis = new float[33];

    public static final int NOSE = 0;
    public static final int L_EYE = 2, R_EYE = 5;
    public static final int L_EAR = 7, R_EAR = 8;
    public static final int L_SHO = 11, R_SHO = 12;
    public static final int L_HIP = 23, R_HIP = 24;
}

package com.wu.sitguard;

import java.util.ArrayList;

/** Result of one sitting-posture monitoring session. Pure data. */
public class SessionReport {
    public boolean ok;
    public String error;
    public float score;              // 0–100, share of good posture while monitored
    public String grade = "";
    public String summary = "";
    public long totalMs;             // goodMs + badMs (time with a person in frame)
    public long goodMs, badMs, awayMs;
    public int alerts;
    public String[] issueNames = PostureEngine.ISSUE_NAMES.clone();
    public long[] issueMs = new long[4];
    public int[] timeline = new int[0];   // 0 good, 1 bad, 2 away
    public long timelineStepMs = 5000;
    public final ArrayList<String> advice = new ArrayList<>();
    public String poseLabel = "正面机位";
    public long wallClock;           // when the session ended (System.currentTimeMillis)
}

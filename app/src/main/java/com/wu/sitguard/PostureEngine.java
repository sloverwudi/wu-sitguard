package com.wu.sitguard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java sitting-posture analyser + session tracker.
 *
 * <p>Per frame: measure upper-body geometry relative to a calibrated "good sitting" baseline, classify into
 * four issue flags, smooth them over time (debounce), and when a bad posture is kept for longer than the
 * hold time raise a reminder (with cooldown). All durations are accumulated for the session report.
 */
public class PostureEngine {

    public static final int F_HEAD_DOWN = 1;   // 低头 / 含胸塌腰
    public static final int F_TOO_CLOSE = 2;   // 身体前倾 / 离屏幕过近
    public static final int F_LEAN_SIDE = 4;   // 身体侧倾 / 高低肩
    public static final int F_HEAD_TILT = 8;   // 歪头

    public static final int STATE_GOOD = 0, STATE_BAD = 1, STATE_AWAY = 2;

    public static final String[] ISSUE_NAMES = {"低头 / 含胸", "前倾 / 离屏过近", "侧倾 / 高低肩", "歪头"};
    public static final String[] ISSUE_SHORT = {"低头", "前倾", "侧倾", "歪头"};
    public static final String[] ISSUE_ALERT = {
            "抬头，后脑勺向上顶，别低头",
            "坐直，离屏幕远一点",
            "坐正，两肩放平，别歪身子",
            "头摆正，别歪头"
    };

    // ---- classification thresholds (relative to the calibrated baseline)
    public static final double HEAD_RATIO_BAD = 0.80;      // nose height above shoulders drops 20 %
    public static final double TORSO_RATIO_BAD = 0.86;     // shoulder-to-hip length shrinks 14 %
    public static final double CLOSE_RATIO_BAD = 1.14;     // shoulder width grows 14 %
    public static final double SHOULDER_TILT_BAD = 5.0;    // deg change of shoulder-line angle
    public static final double BODY_LEAN_BAD = 8.0;        // deg change of trunk lateral lean
    public static final double EYE_TILT_BAD = 10.0;        // deg change of eye-line angle
    public static final double VIS_MIN = 0.45;
    public static final double MIN_TORSO = 0.06;           // torso length in units of image height

    // ===================================================================================== baseline
    /** Calibrated "good sitting" geometry (units: image height). */
    public static class Baseline {
        public double shoulderW, torsoLen, noseDrop, shoulderTiltDeg, eyeTiltDeg, bodyLeanDeg;
        public boolean valid;

        public String encode() {
            return String.format(Locale.US, "%f,%f,%f,%f,%f,%f", shoulderW, torsoLen, noseDrop, shoulderTiltDeg, eyeTiltDeg, bodyLeanDeg);
        }

        public static Baseline decode(String s) {
            Baseline b = new Baseline();
            if (s == null) return b;
            String[] p = s.split(",");
            if (p.length != 6) return b;
            try {
                b.shoulderW = Double.parseDouble(p[0]);
                b.torsoLen = Double.parseDouble(p[1]);
                b.noseDrop = Double.parseDouble(p[2]);
                b.shoulderTiltDeg = Double.parseDouble(p[3]);
                b.eyeTiltDeg = Double.parseDouble(p[4]);
                b.bodyLeanDeg = Double.parseDouble(p[5]);
                b.valid = b.shoulderW > 0.03 && b.torsoLen > MIN_TORSO && b.noseDrop > 0.01;
            } catch (Exception e) {
                b.valid = false;
            }
            return b;
        }
    }

    // ===================================================================================== measurement
    public static class Raw {
        public boolean valid;
        public double shoulderW, torsoLen, noseDrop, shoulderTilt, eyeTilt, bodyLean;
        public long t;
    }

    public static class Posture {
        public boolean valid;
        public int flags;
        public double headRatio = 1, torsoRatio = 1, closeRatio = 1;
        public double dShoulderTilt, dBodyLean, dEyeTilt;
    }

    /** Measure the upper-body geometry of one frame. Aspect corrected: u = x * (w/h), v = y. */
    public static Raw measure(PoseFrame f) {
        Raw r = new Raw();
        if (f == null) return r;
        r.t = f.t;
        int[] need = {PoseFrame.NOSE, PoseFrame.L_EYE, PoseFrame.R_EYE, PoseFrame.L_SHO, PoseFrame.R_SHO, PoseFrame.L_HIP, PoseFrame.R_HIP};
        for (int k : need) {
            if (f.vis[k] < VIS_MIN) return r;
        }
        double a = (double) f.w / (double) f.h;
        double lsU = f.x[PoseFrame.L_SHO] * a, lsV = f.y[PoseFrame.L_SHO];
        double rsU = f.x[PoseFrame.R_SHO] * a, rsV = f.y[PoseFrame.R_SHO];
        double lhU = f.x[PoseFrame.L_HIP] * a, lhV = f.y[PoseFrame.L_HIP];
        double rhU = f.x[PoseFrame.R_HIP] * a, rhV = f.y[PoseFrame.R_HIP];
        double shoU = 0.5 * (lsU + rsU), shoV = 0.5 * (lsV + rsV);
        double hipU = 0.5 * (lhU + rhU), hipV = 0.5 * (lhV + rhV);
        double noseU = f.x[PoseFrame.NOSE] * a, noseV = f.y[PoseFrame.NOSE];
        double leU = f.x[PoseFrame.L_EYE] * a, leV = f.y[PoseFrame.L_EYE];
        double reU = f.x[PoseFrame.R_EYE] * a, reV = f.y[PoseFrame.R_EYE];

        double sw = Math.hypot(rsU - lsU, rsV - lsV);
        double tl = Math.hypot(shoU - hipU, shoV - hipV);
        double nd = shoV - noseV;
        // reject obviously broken poses: head must be above shoulders, shoulders above hips
        if (sw < 0.03 || tl < MIN_TORSO || nd < 0.01 || shoV - noseV > tl * 1.6 || hipV < shoV - 0.02) return r;

        r.shoulderW = sw;
        r.torsoLen = tl;
        r.noseDrop = nd;
        r.shoulderTilt = Math.toDegrees(Math.atan2(rsV - lsV, rsU - lsU));
        r.eyeTilt = Math.toDegrees(Math.atan2(reV - leV, reU - leU));
        r.bodyLean = Math.toDegrees(Math.atan2(shoU - hipU, Math.max(1e-6, hipV - shoV)));
        r.valid = true;
        return r;
    }

    public static int classify(Posture p, Raw raw, Baseline b) {
        p.valid = true;
        int flags = 0;
        p.closeRatio = raw.shoulderW / b.shoulderW;
        p.headRatio = raw.noseDrop / b.noseDrop;
        p.torsoRatio = raw.torsoLen / b.torsoLen;
        p.dShoulderTilt = raw.shoulderTilt - b.shoulderTiltDeg;
        p.dEyeTilt = raw.eyeTilt - b.eyeTiltDeg;
        p.dBodyLean = wrap180(raw.bodyLean - b.bodyLeanDeg);

        if (p.headRatio < HEAD_RATIO_BAD || p.torsoRatio < TORSO_RATIO_BAD) flags |= F_HEAD_DOWN;
        if (p.closeRatio > CLOSE_RATIO_BAD) flags |= F_TOO_CLOSE;
        if (Math.abs(p.dShoulderTilt) > SHOULDER_TILT_BAD || Math.abs(p.dBodyLean) > BODY_LEAN_BAD) flags |= F_LEAN_SIDE;
        if (Math.abs(p.dEyeTilt) > EYE_TILT_BAD) flags |= F_HEAD_TILT;
        p.flags = flags;
        return flags;
    }

    public static Posture classifyPosture(Raw raw, Baseline b) {
        Posture p = new Posture();
        if (raw == null || !raw.valid || b == null || !b.valid) return p;
        classify(p, raw, b);
        return p;
    }

    private static double wrap180(double d) {
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d;
    }

    /** Median of a set of calibrated frames → baseline. Invalid if too few usable frames. */
    public static Baseline medianBaseline(List<Raw> raws) {
        List<Raw> good = new ArrayList<>();
        if (raws != null) {
            for (Raw r : raws) if (r != null && r.valid) good.add(r);
        }
        Baseline b = new Baseline();
        if (good.size() < 8) return b;
        double[] sw = new double[good.size()], tl = new double[good.size()], nd = new double[good.size()],
                st = new double[good.size()], et = new double[good.size()], bl = new double[good.size()];
        for (int i = 0; i < good.size(); i++) {
            Raw r = good.get(i);
            sw[i] = r.shoulderW;
            tl[i] = r.torsoLen;
            nd[i] = r.noseDrop;
            st[i] = r.shoulderTilt;
            et[i] = r.eyeTilt;
            bl[i] = r.bodyLean;
        }
        b.shoulderW = median(sw);
        b.torsoLen = median(tl);
        b.noseDrop = median(nd);
        b.shoulderTiltDeg = median(st);
        b.eyeTiltDeg = median(et);
        b.bodyLeanDeg = median(bl);
        b.valid = b.shoulderW > 0.03 && b.torsoLen > MIN_TORSO && b.noseDrop > 0.01;
        return b;
    }

    public static double median(double[] a) {
        double[] c = a.clone();
        Arrays.sort(c);
        int n = c.length;
        return n % 2 == 1 ? c[n / 2] : 0.5 * (c[n / 2 - 1] + c[n / 2]);
    }

    // ===================================================================================== session tracker
    public static class Config {
        public int holdMs = 10000;       // bad posture kept this long → reminder
        public int releaseOnMs = 700;    // flag must persist this long to count
        public int releaseOffMs = 900;   // flag must be absent this long to clear
        public int cooldownMs = 25000;   // min gap between two reminders
        public int sampleMs = 5000;      // timeline sampling step
        public int awayResetMs = 1000;   // no person this long → clear active state
        public int maxDtMs = 500;        // cap one frame's contribution
    }

    private final Config cfg;
    private Baseline base;
    private boolean calibrated;

    private boolean hasPrev;
    private long prevMs;
    private long startMs = -1, endMs = -1, nextSampleMs;
    private long goodMs, badMs, awayMs;
    private final long[] issueMs = new long[4];

    private int smoothed;
    private final long[] onPending = {-1, -1, -1, -1};
    private final long[] offPending = {-1, -1, -1, -1};
    private final long[] activeSince = {-1, -1, -1, -1};

    private boolean alerting;
    private long alertStartMs;
    private long lastAlertEndMs = Long.MIN_VALUE / 4;
    public int alerts;
    private long awaySince = -1;
    private final ArrayList<Integer> timeline = new ArrayList<>();
    private int lastState = STATE_AWAY;
    private Posture lastPosture = new Posture();
    private Raw lastRaw = new Raw();

    public PostureEngine(Baseline b, Config c) {
        this.base = b;
        this.cfg = c == null ? new Config() : c;
        this.calibrated = b != null && b.valid;
    }

    public void setBaseline(Baseline b) {
        this.base = b;
        this.calibrated = b != null && b.valid;
    }

    public boolean isCalibrated() {
        return calibrated;
    }

    public Config config() {
        return cfg;
    }

    /** Feed one pose frame (may be null when MediaPipe returned no pose). Returns the smoothed flags + raw posture. */
    public Posture onFrame(PoseFrame f, long now) {
        if (startMs < 0) {
            startMs = now;
            nextSampleMs = now + cfg.sampleMs;
        }
        if (!hasPrev) {
            hasPrev = true;
            prevMs = now;
        }
        long dt = Math.min(cfg.maxDtMs, Math.max(0, now - prevMs));
        prevMs = now;

        Raw raw = measure(f);
        Posture p = new Posture();
        int state;
        if (raw.valid && calibrated) {
            classify(p, raw, base);
            for (int i = 0; i < 4; i++) {
                int bit = 1 << i;
                boolean r = (p.flags & bit) != 0;
                boolean s = (smoothed & bit) != 0;
                if (r && !s) {
                    if (onPending[i] < 0) onPending[i] = now;
                    offPending[i] = -1;
                    if (now - onPending[i] >= cfg.releaseOnMs) {
                        smoothed |= bit;
                        activeSince[i] = onPending[i];
                        onPending[i] = -1;
                    }
                } else if (r) {
                    onPending[i] = -1;
                    offPending[i] = -1;
                } else if (s) {
                    onPending[i] = -1;
                    if (offPending[i] < 0) offPending[i] = now;
                    if (now - offPending[i] >= cfg.releaseOffMs) {
                        smoothed &= ~bit;
                        activeSince[i] = -1;
                        offPending[i] = -1;
                    }
                } else {
                    onPending[i] = -1;
                    offPending[i] = -1;
                }
            }
            awaySince = -1;

            int sustained = 0;
            for (int i = 0; i < 4; i++) {
                if ((smoothed & (1 << i)) != 0 && activeSince[i] >= 0 && now - activeSince[i] >= cfg.holdMs) sustained |= 1 << i;
            }
            if (sustained != 0) {
                if (!alerting && now - lastAlertEndMs >= cfg.cooldownMs) {
                    alerting = true;
                    alertStartMs = now;
                    alerts++;
                }
            } else if (alerting) {
                alerting = false;
                lastAlertEndMs = now;
            }
            state = smoothed != 0 ? STATE_BAD : STATE_GOOD;
            if (state == STATE_GOOD) {
                goodMs += dt;
            } else {
                badMs += dt;
                for (int i = 0; i < 4; i++) if ((smoothed & (1 << i)) != 0) issueMs[i] += dt;
            }
        } else {
            p.valid = false;
            for (int i = 0; i < 4; i++) {
                onPending[i] = -1;
                offPending[i] = -1;
            }
            if (awaySince < 0) awaySince = now;
            if (now - awaySince >= cfg.awayResetMs) {
                if (alerting) {
                    alerting = false;
                    lastAlertEndMs = now;
                }
                smoothed = 0;
                for (int i = 0; i < 4; i++) activeSince[i] = -1;
            }
            awayMs += dt;
            state = STATE_AWAY;
        }
        lastPosture = p;
        lastRaw = raw;
        lastState = state;
        while (now >= nextSampleMs) {
            timeline.add(state);
            nextSampleMs += cfg.sampleMs;
        }
        endMs = now;
        return p;
    }

    public boolean isAlerting() {
        return alerting;
    }

    public long alertStartMs() {
        return alertStartMs;
    }

    /** Highest-priority (longest active) smoothed issue bit, or 0. */
    public int primaryIssue(long now) {
        int best = 0;
        long bestSince = Long.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            if ((smoothed & (1 << i)) != 0 && activeSince[i] >= 0 && activeSince[i] < bestSince) {
                bestSince = activeSince[i];
                best = 1 << i;
            }
        }
        return best;
    }

    /** How long issue i has been continuously active (ms), 0 if not active. */
    public long activeFor(int i, long now) {
        if ((smoothed & (1 << i)) == 0 || activeSince[i] < 0) return 0;
        return Math.max(0, now - activeSince[i]);
    }

    public int smoothedFlags() {
        return smoothed;
    }

    public Posture lastPosture() {
        return lastPosture;
    }

    public Raw lastRaw() {
        return lastRaw;
    }

    public long goodMs() {
        return goodMs;
    }

    public long badMs() {
        return badMs;
    }

    public long awayMs() {
        return awayMs;
    }

    public long elapsedMs(long now) {
        return startMs < 0 ? 0 : Math.max(0, now - startMs);
    }

    /** Finalise: append a last timeline sample and build the report. */
    public SessionReport finish() {
        if (timeline.isEmpty() || !timeline.get(timeline.size() - 1).equals(lastState)) timeline.add(lastState);
        return snapshot();
    }

    public SessionReport snapshot() {
        SessionReport r = new SessionReport();
        r.totalMs = goodMs + badMs;
        r.goodMs = goodMs;
        r.badMs = badMs;
        r.awayMs = awayMs;
        r.alerts = alerts;
        r.issueMs = issueMs.clone();
        r.timeline = new int[timeline.size()];
        for (int i = 0; i < r.timeline.length; i++) r.timeline[i] = timeline.get(i);
        r.timelineStepMs = cfg.sampleMs;
        r.wallClock = System.currentTimeMillis();
        if (r.totalMs < 3000) {
            r.ok = false;
            r.error = "监控时间太短（有效监控不足 3 秒），请先校准并保持上半身入框。";
            return r;
        }
        r.ok = true;
        double pct = 100.0 * goodMs / (double) (goodMs + badMs);
        r.score = (float) pct;
        r.grade = gradeFor(pct);
        r.summary = buildSummary(r, pct);
        buildAdvice(r, pct);
        return r;
    }

    public static String gradeFor(double pct) {
        if (pct >= 90) return "优秀";
        if (pct >= 75) return "良好";
        if (pct >= 60) return "一般";
        return "需改善";
    }

    private static String fmtDur(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " 秒";
        return (s / 60) + " 分 " + (s % 60) + " 秒";
    }

    private String buildSummary(SessionReport r, double pct) {
        StringBuilder sb = new StringBuilder();
        sb.append("本次监控 ").append(fmtDur(r.totalMs));
        sb.append("，良好坐姿占 ").append(Math.round(pct)).append("%");
        if (r.alerts > 0) sb.append("，共提醒 ").append(r.alerts).append(" 次");
        sb.append("。");
        int worst = -1;
        long worstMs = 0;
        for (int i = 0; i < 4; i++) {
            if (r.issueMs[i] > worstMs) {
                worstMs = r.issueMs[i];
                worst = i;
            }
        }
        if (worst >= 0 && worstMs >= r.totalMs * 0.08) {
            sb.append("最突出的问题是「").append(ISSUE_NAMES[worst]).append("」（占 ")
                    .append(Math.round(100.0 * worstMs / r.totalMs)).append("%）。");
        } else {
            sb.append("坐姿保持得不错。");
        }
        return sb.toString();
    }

    private void buildAdvice(SessionReport r, double pct) {
        long t = r.totalMs;
        if (pct >= 90) r.advice.add("坐姿保持得很好，继续保持这个椅子高度和屏幕位置，不用刻意改变。");
        if (r.issueMs[0] >= t * 0.08) {
            r.advice.add("低头 / 含胸时间占 " + Math.round(100.0 * r.issueMs[0] / t) + "%：把屏幕抬高到上沿与眼睛平齐，坐时想象后脑勺被人向上提、下巴微收；每 20–30 分钟做 10 次「颈部后缩」动作。");
        }
        if (r.issueMs[1] >= t * 0.08) {
            r.advice.add("前倾 / 离屏过近时间占 " + Math.round(100.0 * r.issueMs[1] / t) + "%：屁股坐满椅面、背靠椅背，胸口离桌沿留一拳；屏幕离眼睛约一臂（50–70 cm），不要趴向屏幕。");
        }
        if (r.issueMs[2] >= t * 0.08) {
            r.advice.add("侧倾 / 高低肩时间占 " + Math.round(100.0 * r.issueMs[2] / t) + "%：双脚平放地面、两肘对称支撑在桌上，避免单手托腮、单手撑头或翘二郎腿；椅子高度调到前臂平放桌面时肩膀不上耸。");
        }
        if (r.issueMs[3] >= t * 0.08) {
            r.advice.add("歪头时间占 " + Math.round(100.0 * r.issueMs[3] / t) + "%：把屏幕或座位移到正前方，看手机或用平板时尽量用支架立在面前。");
        }
        if (r.alerts > 0) {
            r.advice.add("听到提醒时跟着做一次深呼吸并主动坐直 3 秒，几次之后身体会重新记住正确姿势。");
        }
        r.advice.add("每 30–45 分钟起身走动 2 分钟、接杯水，比任何坐姿都更护腰颈。");
        r.advice.add("以上为单摄像头 2D 估算，仅供习惯提醒参考，非医疗诊断；如有疼痛请咨询专业人士。");
    }
}

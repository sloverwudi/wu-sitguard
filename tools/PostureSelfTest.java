package com.wu.sitguard;

import java.util.ArrayList;
import java.util.List;

/** JVM self-test for PostureEngine: synthetic seated person, classification, alert timing, session stats. */
public class PostureSelfTest {
    static final int W = 480, H = 640;

    public static void main(String[] args) {
        testMeasureAndClassify();
        testCalibration();
        testSessionAndAlerts();
        testShortSession();
        testAwayReset();
        System.out.println("ALL POSTURE TESTS PASSED");
    }

    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError("FAIL: " + msg);
        System.out.println("  ok  " + msg);
    }

    /** Upright seated "good posture": hipMid (240,480), shoulder height 170px, shoulder width 96px, nose 78px above shoulders. */
    static PoseFrame seated(double headFactor, double torsoFactor, double closeFactor, double shoulderTiltDeg,
                            double bodyLeanDeg, double eyeTiltDeg) {
        PoseFrame f = new PoseFrame();
        f.w = W;
        f.h = H;
        for (int i = 0; i < 33; i++) {
            f.x[i] = 0.5f;
            f.y[i] = 0.5f;
            f.vis[i] = 0f;
        }
        double hipU = 240 * 0.75, hipV = 480; // aspect corrected px (u,v both in units of 1/640 image height)
        double torso = 170 * torsoFactor;
        double shoV = hipV - torso;
        // lateral trunk lean: horizontal shift of shoulders = tan(deg) * torso (converted v-px → u-px by *0.75)
        double shoU = hipU + Math.tan(Math.toRadians(bodyLeanDeg)) * torso * 0.75;
        double halfSw = 48 * closeFactor;               // u-px
        double halfSwV = halfSw * (640.0 / 480.0);      // same length in v-px
        double tn = Math.tan(Math.toRadians(shoulderTiltDeg));
        // shoulder line rotated by shoulderTiltDeg around its centre
        double lU = shoU - halfSw, lV = shoV + halfSwV * tn;
        double rU = shoU + halfSw, rV = shoV - halfSwV * tn;
        double noseV = shoV - 78 * headFactor;
        double eyeBaseV = shoV - 105 * headFactor;
        double halfEyeV = 23 * (640.0 / 480.0) * Math.tan(Math.toRadians(eyeTiltDeg));
        double lEyeV = eyeBaseV - halfEyeV;
        double rEyeV = eyeBaseV + halfEyeV;
        setU(f, PoseFrame.L_SHO, lU, lV);
        setU(f, PoseFrame.R_SHO, rU, rV);
        setU(f, PoseFrame.L_HIP, 200 * 0.75, 480);
        setU(f, PoseFrame.R_HIP, 280 * 0.75, 480);
        setU(f, PoseFrame.NOSE, shoU, noseV);
        setU(f, PoseFrame.L_EYE, shoU - 23, lEyeV);
        setU(f, PoseFrame.R_EYE, shoU + 23, rEyeV);
        return f;
    }

    static void setU(PoseFrame f, int idx, double uPx, double vPx) {
        f.x[idx] = (float) (uPx / 0.75 / W);
        f.y[idx] = (float) (vPx / H);
        f.vis[idx] = 0.99f;
    }

    static List<PoseFrame> frames(PoseFrame proto, int n, double fps, long startMs) {
        List<PoseFrame> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            PoseFrame f = seated(proto == null ? 1 : proto.x[PoseFrame.NOSE] * 0, 1, 1, 0, 0, 0);
            out.add(f);
        }
        return out;
    }

    static void testMeasureAndClassify() {
        System.out.println("== measure & classify ==");
        PoseFrame good = seated(1, 1, 1, 0, 0, 0);
        PostureEngine.Raw r = PostureEngine.measure(good);
        check(r.valid, "good frame is valid");
        check(Math.abs(r.shoulderW - 96.0 / 480) < 0.005, "shoulderW=" + r.shoulderW);
        check(Math.abs(r.torsoLen - 170.0 / 640) < 0.005, "torsoLen=" + r.torsoLen);
        check(Math.abs(r.noseDrop - 78.0 / 640) < 0.005, "noseDrop=" + r.noseDrop);

        PostureEngine.Baseline b = PostureEngine.medianBaseline(java.util.Collections.singletonList(r));
        // medianBaseline needs >= 8 frames; build 10 identical
        List<PostureEngine.Raw> list = new ArrayList<>();
        for (int i = 0; i < 10; i++) list.add(PostureEngine.measure(seated(1, 1, 1, 0, 0, 0)));
        b = PostureEngine.medianBaseline(list);
        check(b.valid, "baseline valid");
        PostureEngine.Baseline rt = PostureEngine.Baseline.decode(b.encode());
        check(rt.valid && Math.abs(rt.shoulderW - b.shoulderW) < 1e-4, "baseline encode/decode roundtrip");

        check(PostureEngine.classifyPosture(PostureEngine.measure(good), b).flags == 0, "good posture → no flag");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(0.72, 1, 1, 0, 0, 0)), b).flags == PostureEngine.F_HEAD_DOWN, "head dropped 28% → head-down");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(1, 0.82, 1, 0, 0, 0)), b).flags == PostureEngine.F_HEAD_DOWN, "torso collapsed 18% → head-down/slouch");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(1, 1, 1.2, 0, 0, 0)), b).flags == PostureEngine.F_TOO_CLOSE, "shoulders 20% wider → too close");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(1, 1, 1, 7, 0, 0)), b).flags == PostureEngine.F_LEAN_SIDE, "shoulder tilt 7° → lean side");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(1, 1, 1, 0, 10, 0)), b).flags == PostureEngine.F_LEAN_SIDE, "trunk lean 10° → lean side");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(1, 1, 1, 0, 0, 13)), b).flags == PostureEngine.F_HEAD_TILT, "eye tilt 13° → head tilt");
        check(PostureEngine.classifyPosture(PostureEngine.measure(seated(0.9, 0.93, 1.05, 3, 0, 5)), b).flags == 0, "mild deviation → still ok");
        PoseFrame bad = seated(1, 1, 1, 0, 0, 0);
        bad.vis[PoseFrame.NOSE] = 0.1f;
        check(!PostureEngine.measure(bad).valid, "low visibility rejected");
    }

    static void testCalibration() {
        System.out.println("== calibration ==");
        List<PostureEngine.Raw> raws = new ArrayList<>();
        raws.add(PostureEngine.measure(seated(1, 1, 1, 0, 0, 0)));
        check(!PostureEngine.medianBaseline(raws).valid, "too few frames → invalid baseline");
    }

    static void testSessionAndAlerts() {
        System.out.println("== session & alerts ==");
        List<PostureEngine.Raw> cal = new ArrayList<>();
        for (int i = 0; i < 10; i++) cal.add(PostureEngine.measure(seated(1, 1, 1, 0, 0, 0)));
        PostureEngine.Baseline b = PostureEngine.medianBaseline(cal);
        PostureEngine.Config cfg = new PostureEngine.Config();
        PostureEngine eng = new PostureEngine(b, cfg);

        long t = 1_000_000;
        long step = 100; // 10 fps
        // ---- 5 s good
        for (int i = 0; i < 50; i++) { eng.onFrame(seated(1, 1, 1, 0, 0, 0), t); t += step; }
        check(!eng.isAlerting() && eng.alerts == 0, "good 5s: no alert");
        check(Math.abs(eng.goodMs() - 5000) <= 200, "goodMs≈5000 (" + eng.goodMs() + ")");
        check(eng.badMs() == 0, "badMs=0");

        // ---- 12 s head down (nose 30% lower)
        long tBadStart = t;
        for (int i = 0; i < 120; i++) { eng.onFrame(seated(0.70, 1, 1, 0, 0, 0), t); t += step; }
        check(eng.isAlerting(), "head-down 12s → alerting");
        check(eng.alerts == 1, "alerts=1 (" + eng.alerts + ")");
        long delay = eng.alertStartMs() - tBadStart;
        check(delay >= 10000 && delay <= 11200, "alert fired after ~10.7s (delay=" + delay + " ms)");
        check(eng.badMs() > 10500 && eng.badMs() < 12000, "badMs≈11s (" + eng.badMs() + ")");
        check(eng.primaryIssue(t) == PostureEngine.F_HEAD_DOWN, "primary issue = head-down");

        // ---- correct posture 5 s: alert clears
        for (int i = 0; i < 50; i++) { eng.onFrame(seated(1, 1, 1, 0, 0, 0), t); t += step; }
        check(!eng.isAlerting(), "corrected → alert cleared");
        check(eng.goodMs() > 9000, "good time accumulated (" + eng.goodMs() + ")");

        // ---- slouch again for 12 s: within cooldown of last alert end (≈ 16 s ago) → no new alert
        long tBad2 = t;
        for (int i = 0; i < 120; i++) { eng.onFrame(seated(1, 0.8, 1, 0, 0, 0), t); t += step; }
        long sinceEnd = 0; // cooldown check: alertEnd was ~ 0.9-1.0 s into the 5 s good window
        check(!eng.isAlerting() && eng.alerts == 1, "re-slouch within cooldown → no new alert (alerts=" + eng.alerts + ", alertEnd=" + eng.alertStartMs() + ")");

        // ---- keep slouching until cooldown passes → second alert
        for (int i = 0; i < 200; i++) { eng.onFrame(seated(1, 0.8, 1, 0, 0, 0), t); t += step; }
        check(eng.alerts == 2 && eng.isAlerting(), "after cooldown still bad → 2nd alert (alerts=" + eng.alerts + ")");

        // ---- 2 s good then finish
        for (int i = 0; i < 20; i++) { eng.onFrame(seated(1, 1, 1, 0, 0, 0), t); t += step; }
        SessionReport r = eng.finish();
        check(r.ok, "report ok");
        double expect = 100.0 * eng.goodMs() / (eng.goodMs() + eng.badMs());
        check(Math.abs(r.score - expect) < 0.01, "score = good share (" + r.score + " vs " + expect + ")");
        check(r.alerts == 2, "report alerts=2");
        check(r.timeline.length >= 5, "timeline has samples (" + r.timeline.length + ")");
        check(!r.advice.isEmpty() && r.advice.get(r.advice.size() - 1).startsWith("以上为单摄像头"), "advice ends with disclaimer");
        System.out.println("  report: score=" + r.score + " " + r.grade + " good=" + r.goodMs + " bad=" + r.badMs
                + " alerts=" + r.alerts + " issueMs=" + java.util.Arrays.toString(r.issueMs));
    }

    static void testShortSession() {
        System.out.println("== short session ==");
        List<PostureEngine.Raw> cal = new ArrayList<>();
        for (int i = 0; i < 10; i++) cal.add(PostureEngine.measure(seated(1, 1, 1, 0, 0, 0)));
        PostureEngine eng = new PostureEngine(PostureEngine.medianBaseline(cal), new PostureEngine.Config());
        long t = 5000;
        for (int i = 0; i < 10; i++) { eng.onFrame(seated(1, 1, 1, 0, 0, 0), t); t += 100; }
        SessionReport r = eng.finish();
        check(!r.ok && r.error != null, "short session rejected: " + r.error);
    }

    static void testAwayReset() {
        System.out.println("== away reset ==");
        List<PostureEngine.Raw> cal = new ArrayList<>();
        for (int i = 0; i < 10; i++) cal.add(PostureEngine.measure(seated(1, 1, 1, 0, 0, 0)));
        PostureEngine eng = new PostureEngine(PostureEngine.medianBaseline(cal), new PostureEngine.Config());
        long t = 1_000_000;
        for (int i = 0; i < 130; i++) { eng.onFrame(seated(0.70, 1, 1, 0, 0, 0), t); t += 100; }
        check(eng.isAlerting(), "alerting after 13s slouch");
        for (int i = 0; i < 100; i++) { eng.onFrame(null, t); t += 100; }   // 10 s nobody in frame
        check(!eng.isAlerting() && eng.smoothedFlags() == 0, "away 10s clears state and alert");
        check(eng.awayMs() > 9500 && eng.awayMs() < 10500, "awayMs≈10s (" + eng.awayMs() + ")");
        // back with good posture: no instant alert
        for (int i = 0; i < 30; i++) { eng.onFrame(seated(1, 1, 1, 0, 0, 0), t); t += 100; }
        check(!eng.isAlerting(), "return with good posture → no alert");
    }
}

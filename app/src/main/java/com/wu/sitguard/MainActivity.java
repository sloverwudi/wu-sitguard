package com.wu.sitguard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sitting-posture monitor: live front-camera preview, calibration, continuous monitoring, reminders and report. */
public class MainActivity extends Activity implements LifecycleOwner {

    private static final String TAG = "SitGuard";
    private static final int REQ_CAMERA = 3001;
    private static final int STATE_IDLE = 0, STATE_CALIBRATING = 1, STATE_MONITORING = 2;
    private static final String PREFS = "sitguard";

    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);

    @NonNull
    @Override
    public Lifecycle getLifecycle() {
        return lifecycleRegistry;
    }

    // ---- views
    private PreviewView previewView;
    private SkeletonOverlayView overlay;
    private StageLayout stage;
    private TextView tvStatus, tvAlert, tvGuide, tvStart;
    private TextView tvLiveState, tvLiveTime, tvLiveWait, tvLiveAlerts;
    private TextView chipFront, chipBack, chipHold5, chipHold10, chipHold20, chipRing, chipCalib;

    // ---- state
    private volatile int state = STATE_IDLE;
    private boolean frontCamera = true;
    private boolean ringEnabled = true;
    private int holdSec = 10;
    private boolean cameraReady = false;
    private boolean trackerReady = false;
    private int camLensFacing = -1; // currently bound lens facing

    private PostureEngine.Baseline baseline;
    private PostureEngine engine;
    private final PostureEngine.Config cfg = new PostureEngine.Config();

    private PoseTracker poseTracker;
    private ExecutorService camExec;
    private final ConcurrentHashMap<Long, Bitmap> pending = new ConcurrentHashMap<>();
    private volatile PoseFrame lastPose;
    private volatile long lastPoseSeenAt = 0;

    // calibration
    private long calibStart;
    private final ArrayList<PostureEngine.Raw> calibRaws = new ArrayList<>();

    // alert
    private boolean wasAlerting = false;
    private MediaPlayer alarm;
    private Vibrator vibrator;

    // pending report after leaving the screen while monitoring
    private volatile SessionReport pendingReport;
    private boolean resumedOnce = false;

    private final Handler ui = new Handler(Looper.getMainLooper());

    // ===================================================================================== lifecycle
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String enc = sp.getString("baseline", null);
        if (enc != null) {
            PostureEngine.Baseline b = PostureEngine.Baseline.decode(enc);
            if (b.valid) baseline = b;
        }
        holdSec = sp.getInt("holdSec", 10);
        if (holdSec != 5 && holdSec != 10 && holdSec != 20) holdSec = 10;
        ringEnabled = sp.getBoolean("ring", true);
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        buildUi();
        styleChips();
        updateIdleUi();
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            initAll();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                initAll();
            } else {
                tvStatus.setText("需要相机权限");
                new AlertDialog.Builder(this)
                        .setTitle("需要相机权限")
                        .setMessage("坐姿监控需要使用摄像头识别上半身姿态，画面只在本机处理，不会上传或保存。请授予相机权限。")
                        .setPositiveButton("重新授权", (d, w) -> requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA))
                        .setNegativeButton("关闭", (d, w) -> finish())
                        .show();
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START);
    }

    @Override
    protected void onResume() {
        super.onResume();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME);
        if (resumedOnce && pendingReport != null) {
            SessionReport r = pendingReport;
            pendingReport = null;
            openReport(r);
        }
        resumedOnce = true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP);
        if (state == STATE_MONITORING) {
            SessionReport r = finishMonitoring();
            if (r != null && r.ok) pendingReport = r;
        } else if (state == STATE_CALIBRATING) {
            cancelCalibration();
        }
    }

    @Override
    protected void onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY);
        ui.removeCallbacksAndMessages(null);
        stopAlertSound();
        if (poseTracker != null) poseTracker.close();
        if (camExec != null) camExec.shutdownNow();
        super.onDestroy();
    }

    // ===================================================================================== UI
    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void buildUi() {
        final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
        final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Ui.BG);

        // ---------- top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(10), dp(16), dp(4));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.addView(Ui.tv(this, "坐姿监控", 20, Ui.TEXT, true));
        TextView sub = Ui.tv(this, "单摄像头 · AI 骨骼识别 · 本地处理", 10.5f, Ui.SUB, false);
        LinearLayout.LayoutParams subLp = Ui.lp(WRAP, WRAP);
        subLp.topMargin = dp(3);
        titleBox.addView(sub, subLp);
        top.addView(titleBox, new LinearLayout.LayoutParams(0, WRAP, 1f));

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setBackground(Ui.round(Ui.CARD, dp(20)));
        pill.setPadding(dp(3), dp(3), dp(3), dp(3));
        chipFront = makeChip("前置", dp(50), dp(30));
        chipBack = makeChip("后置", dp(50), dp(30));
        pill.addView(chipFront);
        pill.addView(chipBack);
        top.addView(pill);
        col.addView(top);

        // ---------- stage with preview + overlay + HUD
        stage = new StageLayout(this);
        previewView = new PreviewView(this);
        previewView.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        previewView.setBackgroundColor(0xFF050A12);
        stage.addView(previewView, new FrameLayout.LayoutParams(MATCH, MATCH));
        overlay = new SkeletonOverlayView(this);
        overlay.setMirror(frontCamera);
        stage.addView(overlay, new FrameLayout.LayoutParams(MATCH, MATCH));
        stage.setStageChildren(previewView, overlay);

        tvStatus = Ui.tv(this, "正在初始化…", 12, Ui.TEXT, true);
        tvStatus.setBackground(Ui.round(0xCC0E1626, dp(16), Ui.LINE, dp(1)));
        tvStatus.setPadding(dp(12), dp(6), dp(12), dp(6));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.START);
        slp.setMargins(dp(12), dp(12), dp(12), 0);
        stage.addView(tvStatus, slp);

        // alert banner
        tvAlert = Ui.tv(this, "", 17, 0xFFFFFFFF, true);
        tvAlert.setGravity(Gravity.CENTER);
        tvAlert.setBackground(Ui.round(Ui.RED, dp(16)));
        tvAlert.setPadding(dp(18), dp(11), dp(18), dp(11));
        tvAlert.setVisibility(View.GONE);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        alp.topMargin = dp(56);
        stage.addView(tvAlert, alp);

        // live HUD panel
        LinearLayout livePanel = new LinearLayout(this);
        livePanel.setOrientation(LinearLayout.HORIZONTAL);
        livePanel.setBackground(Ui.round(0xCC0E1626, dp(14), Ui.LINE, dp(1)));
        livePanel.setPadding(dp(6), dp(9), dp(6), dp(9));
        tvLiveState = addLiveCol(livePanel, "当前状态");
        tvLiveTime = addLiveCol(livePanel, "已监控");
        tvLiveWait = addLiveCol(livePanel, "待提醒");
        tvLiveAlerts = addLiveCol(livePanel, "提醒次数");
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        plp.setMargins(dp(12), 0, dp(12), dp(14));
        stage.addView(livePanel, plp);

        col.addView(stage, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        // ---------- bottom controls
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(16), dp(6), dp(16), dp(12));

        tvGuide = Ui.tv(this, "", 12, Ui.SUB, false);
        tvGuide.setLineSpacing(dp(2), 1f);
        bottom.addView(tvGuide);

        LinearLayout optRow = new LinearLayout(this);
        optRow.setOrientation(LinearLayout.HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        optLp.topMargin = dp(8);
        optRow.addView(Ui.tv(this, "等待", 12, Ui.SUB, false));
        chipHold5 = makeChip("5秒", dp(46), dp(30));
        chipHold10 = makeChip("10秒", dp(46), dp(30));
        chipHold20 = makeChip("20秒", dp(46), dp(30));
        optRow.addView(chipHold5, chipMargin(8));
        optRow.addView(chipHold10, chipMargin(6));
        optRow.addView(chipHold20, chipMargin(6));
        chipRing = makeChip("响铃", dp(50), dp(30));
        optRow.addView(chipRing, chipMargin(12));
        optRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        chipCalib = makeChip("重校准", dp(60), dp(30));
        optRow.addView(chipCalib);
        bottom.addView(optRow, optLp);

        tvStart = Ui.tv(this, "", 17, Ui.ON_LIME, true);
        tvStart.setGravity(Gravity.CENTER);
        tvStart.setBackground(Ui.round(Ui.LIME, dp(28)));
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(MATCH, dp(54));
        startLp.topMargin = dp(10);
        bottom.addView(tvStart, startLp);

        TextView hint = Ui.tv(this, "全程本地处理，画面不保存、不上传 · 提醒 = 响铃 + 震动 + 屏幕横幅", 10.5f, Ui.DIM, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        hintLp.topMargin = dp(7);
        bottom.addView(hint, hintLp);
        col.addView(bottom, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        Ui.fitSystemBars(root);
        root.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        // listeners
        chipFront.setOnClickListener(v -> switchCamera(true));
        chipBack.setOnClickListener(v -> switchCamera(false));
        chipHold5.setOnClickListener(v -> setHold(5));
        chipHold10.setOnClickListener(v -> setHold(10));
        chipHold20.setOnClickListener(v -> setHold(20));
        chipRing.setOnClickListener(v -> toggleRing());
        chipCalib.setOnClickListener(v -> onCalibrateClicked());
        tvStart.setOnClickListener(v -> onMainClicked());
    }

    private LinearLayout.LayoutParams chipMargin(int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(left);
        return lp;
    }

    private TextView addLiveCol(LinearLayout parent, String label) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(4), 0, dp(4), 0);
        c.addView(Ui.tv(this, label, 11, Ui.SUB, false));
        TextView val = Ui.tv(this, "--", 17, Ui.TEXT, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        c.addView(val, vlp);
        parent.addView(c, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return val;
    }

    private TextView makeChip(String text, int w, int h) {
        TextView t = Ui.tv(this, text, 12.5f, Ui.SUB, true);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        return t;
    }

    private void styleChip(TextView t, boolean selected) {
        if (selected) {
            t.setBackground(Ui.round(Ui.LIME, dp(16)));
            t.setTextColor(Ui.ON_LIME);
        } else {
            t.setBackground(Ui.round(0x00000000, dp(16), Ui.LINE, 1));
            t.setTextColor(Ui.SUB);
        }
    }

    private void styleChips() {
        styleChip(chipFront, frontCamera);
        styleChip(chipBack, !frontCamera);
        styleChip(chipHold5, holdSec == 5);
        styleChip(chipHold10, holdSec == 10);
        styleChip(chipHold20, holdSec == 20);
        styleChip(chipRing, ringEnabled);
        chipRing.setText(ringEnabled ? "响铃·开" : "响铃·关");
        chipCalib.setVisibility(baseline != null && state == STATE_IDLE ? View.VISIBLE : View.INVISIBLE);
        chipHold5.setAlpha(state == STATE_IDLE ? 1f : 0.45f);
        chipHold10.setAlpha(state == STATE_IDLE ? 1f : 0.45f);
        chipHold20.setAlpha(state == STATE_IDLE ? 1f : 0.45f);
        chipFront.setAlpha(state == STATE_IDLE ? 1f : 0.45f);
        chipBack.setAlpha(state == STATE_IDLE ? 1f : 0.45f);
    }

    private void setHold(int s) {
        if (state != STATE_IDLE || holdSec == s) return;
        holdSec = s;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("holdSec", s).apply();
        styleChips();
    }

    private void toggleRing() {
        ringEnabled = !ringEnabled;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("ring", ringEnabled).apply();
        if (!ringEnabled) stopAlertSound();
        styleChips();
        toast(ringEnabled ? "提醒声音：开" : "提醒声音：关（仍有震动和横幅）");
    }

    private void updateIdleUi() {
        if (state == STATE_CALIBRATING) return;
        if (baseline == null) {
            tvGuide.setText("先把手机放在屏幕旁或桌上（前置镜头正对上半身），以舒服的好坐姿坐好，点下方按钮校准 3 秒，应用会记住你的肩宽、躯干和头部位置。");
            tvStart.setText("校准好坐姿（保持 3 秒）");
            tvStart.setBackground(Ui.round(Ui.LIME, dp(28)));
            tvStart.setTextColor(Ui.ON_LIME);
            tvStart.setAlpha(cameraReady && trackerReady ? 1f : 0.6f);
        } else {
            String cam = frontCamera ? "前置镜头" : "后置镜头";
            tvGuide.setText(String.format(Locale.CHINA, "好坐姿已记住（%s）· 不良姿势保持 %d 秒会响铃提醒。保持上半身入框，点「开始监控」。", cam, holdSec));
            tvStart.setText("开始监控");
            tvStart.setBackground(Ui.round(Ui.LIME, dp(28)));
            tvStart.setTextColor(Ui.ON_LIME);
            tvStart.setAlpha(cameraReady && trackerReady ? 1f : 0.6f);
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ===================================================================================== camera + pose
    private final PoseTracker.Listener poseListener = new PoseTracker.Listener() {
        @Override
        public void onPose(PoseLandmarkerResult result, long tsMs) {
            handlePose(result, tsMs);
        }

        @Override
        public void onTrackerError(String msg) {
            ui.post(() -> {
                if (tvStatus != null) tvStatus.setText("识别异常：" + msg);
            });
        }
    };

    private void initAll() {
        if (poseTracker != null) return;
        tvStatus.setText("正在加载姿态模型…");
        camExec = Executors.newSingleThreadExecutor();
        final PoseTracker pt = new PoseTracker();
        poseTracker = pt;
        new Thread(() -> {
            final boolean ok = pt.init(getApplicationContext(), poseListener);
            ui.post(() -> {
                if (ok) {
                    trackerReady = true;
                    tvStatus.setText("相机启动中…");
                    startCamera();
                } else {
                    tvStatus.setText("姿态模型初始化失败");
                    toast("姿态模型初始化失败，请重启应用");
                }
            });
        }, "pose-init").start();
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider cp = future.get();
                Preview preview = new Preview.Builder().build();
                ImageAnalysis ia = new ImageAnalysis.Builder()
                        .setTargetResolution(new Size(480, 640))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                ia.setAnalyzer(camExec, this::analyzeFrame);
                cp.unbindAll();
                CameraSelector sel = frontCamera
                        ? CameraSelector.DEFAULT_FRONT_CAMERA
                        : CameraSelector.DEFAULT_BACK_CAMERA;
                boolean usedFront = frontCamera;
                if (!cp.hasCamera(sel)) {
                    sel = frontCamera ? CameraSelector.DEFAULT_BACK_CAMERA : CameraSelector.DEFAULT_FRONT_CAMERA;
                    usedFront = !frontCamera;
                    frontCamera = usedFront;
                    styleChips();
                }
                cp.bindToLifecycle(this, sel, preview, ia);
                camLensFacing = usedFront ? CameraSelector.LENS_FACING_FRONT : CameraSelector.LENS_FACING_BACK;
                overlay.setMirror(usedFront);
                cameraReady = true;
                updateIdleUi();
            } catch (Throwable t) {
                Log.e(TAG, "camera start failed", t);
                tvStatus.setText("相机启动失败");
                toast("相机启动失败：" + t.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void switchCamera(boolean front) {
        if (state != STATE_IDLE || frontCamera == front || !cameraReady) return;
        frontCamera = front;
        styleChips();
        updateIdleUi();
        startCamera();
    }

    private void analyzeFrame(ImageProxy image) {
        try {
            int rot = image.getImageInfo().getRotationDegrees();
            long ts = image.getImageInfo().getTimestamp() / 1_000_000L;
            Bitmap bmp = image.toBitmap();
            Bitmap up = rotate(bmp, rot);
            if (up != bmp) bmp.recycle();
            PoseTracker pt = poseTracker;
            if (pt == null || !trackerReady) return;
            pending.put(ts, up);
            if (pending.size() > 8) {
                for (Long k : pending.keySet()) {
                    if (k < ts - 2500) {
                        Bitmap old = pending.remove(k);
                        if (old != null && !old.isRecycled()) old.recycle();
                    }
                }
            }
            pt.detect(up, ts);
        } catch (Throwable t) {
            Log.w(TAG, "analyzeFrame", t);
        } finally {
            try {
                image.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Bitmap rotate(Bitmap b, int deg) {
        if (deg == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    /** Runs on MediaPipe's worker thread. */
    private void handlePose(PoseLandmarkerResult result, long tsMs) {
        Bitmap up = pending.remove(tsMs);
        if (up != null) {
            // bitmap no longer needed after inference; keep only dimensions for PoseFrame
        }
        PoseFrame pf = null;
        try {
            List<List<NormalizedLandmark>> all = result.landmarks();
            if (all != null && !all.isEmpty() && !all.get(0).isEmpty()) {
                List<NormalizedLandmark> lm = all.get(0);
                pf = new PoseFrame();
                pf.t = tsMs;
                pf.w = up != null ? up.getWidth() : 480;
                pf.h = up != null ? up.getHeight() : 640;
                for (int i = 0; i < 33; i++) {
                    if (i < lm.size()) {
                        NormalizedLandmark p = lm.get(i);
                        pf.x[i] = p.x();
                        pf.y[i] = p.y();
                        pf.z[i] = p.z();
                        float v = 1.0f;
                        if (p.visibility().isPresent()) v = p.visibility().get();
                        pf.vis[i] = v;
                    } else {
                        pf.vis[i] = 0f;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "parse pose", t);
        }
        if (up != null && !up.isRecycled()) up.recycle();
        lastPose = pf;
        if (pf != null) lastPoseSeenAt = SystemClock.elapsedRealtime();
        final PoseFrame uiPf = pf;
        ui.post(() -> onPoseUi(uiPf));
    }

    private void onPoseUi(PoseFrame pf) {
        overlay.setFrame(pf);
        if (state == STATE_IDLE) updateIdleStatus();
    }

    private void updateIdleStatus() {
        if (!cameraReady || !trackerReady) return;
        long now = SystemClock.elapsedRealtime();
        PoseFrame pf = lastPose;
        if (pf == null || now - lastPoseSeenAt > 1200) {
            tvStatus.setText("未识别到上半身 · 请坐到镜头前，让头到腰入框");
            tvStatus.setTextColor(Ui.AMBER);
            return;
        }
        PostureEngine.Raw raw = PostureEngine.measure(pf);
        if (raw.valid) {
            tvStatus.setText(baseline == null ? "上半身入框 ✓ 可以校准" : "上半身入框 ✓ 可以开始监控");
            tvStatus.setTextColor(Ui.LIME);
        } else {
            tvStatus.setText("请调整角度：让头部、双肩和髋部都在画面内");
            tvStatus.setTextColor(Ui.AMBER);
        }
    }

    // ===================================================================================== calibration
    private void onCalibrateClicked() {
        if (state != STATE_IDLE) return;
        startCalibration();
    }

    private void startCalibration() {
        if (!cameraReady || !trackerReady) {
            toast("相机或识别模型还在启动，请稍候");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        PoseFrame pf = lastPose;
        if (pf == null || now - lastPoseSeenAt > 1200 || !PostureEngine.measure(pf).valid) {
            toast("未识别到上半身：请坐好让头和双肩入框后再校准");
            return;
        }
        if (alarm != null) stopAlertSound();
        calibRaws.clear();
        calibStart = now;
        state = STATE_CALIBRATING;
        overlay.setAlert(false);
        tvStart.setText("校准中…保持好坐姿");
        tvStart.setAlpha(0.6f);
        styleChips();
        tvAlert.setVisibility(View.GONE);
        ui.post(calibTick);
    }

    private final Runnable calibTick = new Runnable() {
        @Override
        public void run() {
            if (state != STATE_CALIBRATING) return;
            long now = SystemClock.elapsedRealtime();
            PoseFrame pf = lastPose;
            if (pf != null && now - lastPoseSeenAt <= 500) {
                PostureEngine.Raw raw = PostureEngine.measure(pf);
                if (raw.valid) calibRaws.add(raw);
            }
            long el = now - calibStart;
            if (el >= 3000) {
                finishCalibration();
                return;
            }
            tvStatus.setText(String.format(Locale.CHINA, "校准中 %.1f / 3.0 秒 · 已采集 %d 帧", el / 1000f, calibRaws.size()));
            tvStatus.setTextColor(Ui.LIME);
            ui.postDelayed(this, 100);
        }
    };

    private void finishCalibration() {
        PostureEngine.Baseline b = PostureEngine.medianBaseline(calibRaws);
        state = STATE_IDLE;
        if (!b.valid) {
            toast("校准失败：有效帧太少，请保持上半身入框并坐稳 3 秒再试");
            updateIdleUi();
            styleChips();
            return;
        }
        baseline = b;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("baseline", b.encode()).apply();
        toast("校准完成，已记住你的好坐姿");
        updateIdleUi();
        styleChips();
    }

    private void cancelCalibration() {
        state = STATE_IDLE;
        ui.removeCallbacks(calibTick);
        updateIdleUi();
        styleChips();
    }

    // ===================================================================================== monitoring
    private void onMainClicked() {
        if (state == STATE_CALIBRATING) return;
        if (state == STATE_IDLE) {
            if (!cameraReady || !trackerReady) {
                toast("相机或识别模型还在启动，请稍候");
                return;
            }
            if (baseline == null) {
                startCalibration();
            } else {
                startMonitoring();
            }
        } else if (state == STATE_MONITORING) {
            stopMonitoringAndShowReport();
        }
    }

    private void startMonitoring() {
        long now = SystemClock.elapsedRealtime();
        PoseFrame pf = lastPose;
        if (pf == null || now - lastPoseSeenAt > 1200) {
            toast("未识别到上半身：请坐好让头和双肩入框后再开始");
            return;
        }
        cfg.holdMs = holdSec * 1000;
        engine = new PostureEngine(baseline, cfg);
        wasAlerting = false;
        state = STATE_MONITORING;
        overlay.setAlert(false);
        tvAlert.setVisibility(View.GONE);
        tvStart.setText("结束并查看报告");
        tvStart.setBackground(Ui.round(Ui.RED, dp(28)));
        tvStart.setTextColor(0xFFFFFFFF);
        tvStart.setAlpha(1f);
        tvStatus.setText("监控中…");
        tvStatus.setTextColor(Ui.LIME);
        tvLiveState.setText("--");
        tvLiveTime.setText("0:00");
        tvLiveWait.setText("--");
        tvLiveAlerts.setText("0");
        styleChips();
        ui.post(monitorTick);
    }

    private long lastMonitorHud = 0;

    private final Runnable monitorTick = new Runnable() {
        @Override
        public void run() {
            if (state != STATE_MONITORING || engine == null) return;
            long now = SystemClock.elapsedRealtime();
            PoseFrame pf = lastPose;
            if (pf == null || now - lastPoseSeenAt > 450) pf = null;
            engine.onFrame(pf, now);
            int flags = engine.smoothedFlags();
            boolean alerting = engine.isAlerting();
            int primary = engine.primaryIssue(now);
            long alertCount = engine.alerts;

            // alert edge
            if (alerting && !wasAlerting) {
                wasAlerting = true;
                int idx = primary != 0 ? Integer.numberOfTrailingZeros(primary) : 0;
                showAlert(PostureEngine.ISSUE_ALERT[idx]);
            } else if (!alerting && wasAlerting) {
                wasAlerting = false;
                hideAlert();
            }
            overlay.setAlert(alerting);

            // HUD refresh at ~5 Hz
            if (now - lastMonitorHud >= 200) {
                lastMonitorHud = now;
                long good = engine.goodMs(), bad = engine.badMs();
                long secs = (good + bad) / 1000;
                tvLiveTime.setText(String.format(Locale.US, "%d:%02d", secs / 60, secs % 60));
                tvLiveAlerts.setText(String.valueOf(alertCount));
                if (pf == null && !alerting) {
                    tvLiveState.setText("离屏");
                    tvLiveState.setTextColor(Ui.SUB);
                    tvLiveWait.setText("--");
                    tvStatus.setText("未识别到上半身 · 请回到镜头前");
                    tvStatus.setTextColor(Ui.AMBER);
                } else if (flags == 0) {
                    tvLiveState.setText("良好");
                    tvLiveState.setTextColor(Ui.LIME);
                    tvLiveWait.setText("--");
                    tvStatus.setText("监控中 · 坐姿良好");
                    tvStatus.setTextColor(Ui.LIME);
                } else {
                    int idx = primary != 0 ? Integer.numberOfTrailingZeros(primary) : Integer.numberOfTrailingZeros(Integer.lowestOneBit(flags));
                    tvLiveState.setText(PostureEngine.ISSUE_SHORT[idx]);
                    tvLiveState.setTextColor(alerting ? Ui.RED : Ui.AMBER);
                    long active = engine.activeFor(idx, now);
                    long remain = Math.max(0, cfg.holdMs - active);
                    tvLiveWait.setText(String.format(Locale.CHINA, "%.1f秒", remain / 1000f));
                    if (alerting) {
                        tvStatus.setText("提醒：" + PostureEngine.ISSUE_ALERT[idx]);
                        tvStatus.setTextColor(Ui.RED);
                    } else {
                        tvStatus.setText("姿势偏离：" + PostureEngine.ISSUE_NAMES[idx] + " · 快坐直");
                        tvStatus.setTextColor(Ui.AMBER);
                    }
                }
            }
            ui.postDelayed(this, 120);
        }
    };

    private void showAlert(String msg) {
        tvAlert.setText(msg);
        tvAlert.setVisibility(View.VISIBLE);
        startAlertSound();
    }

    private void hideAlert() {
        tvAlert.setVisibility(View.GONE);
        stopAlertSound();
    }

    private void startAlertSound() {
        stopAlertSound();
        // vibrate: repeating waveform
        try {
            Vibrator v = vibrator;
            if (v != null && v.hasVibrator()) {
                long[] pat = {0, 350, 180, 350, 180, 600};
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createWaveform(pat, 0));
                } else {
                    v.vibrate(pat, 0);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "vibrate", t);
        }
        // ring: loop the alarm tone
        if (ringEnabled) {
            try {
                Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                if (uri != null) {
                    MediaPlayer mp = new MediaPlayer();
                    mp.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build());
                    mp.setDataSource(this, uri);
                    mp.setLooping(true);
                    mp.prepare();
                    mp.start();
                    alarm = mp;
                }
            } catch (Throwable t) {
                Log.w(TAG, "alarm", t);
            }
        }
        // safety: never ring longer than 8 s per alert
        ui.removeCallbacks(stopSoundRunnable);
        ui.postDelayed(stopSoundRunnable, 8000);
    }

    private final Runnable stopSoundRunnable = this::stopAlertSound;

    private void stopAlertSound() {
        ui.removeCallbacks(stopSoundRunnable);
        try {
            if (alarm != null) {
                if (alarm.isPlaying()) alarm.stop();
                alarm.release();
            }
        } catch (Throwable ignored) {
        }
        alarm = null;
        try {
            if (vibrator != null) vibrator.cancel();
        } catch (Throwable ignored) {
        }
    }

    private void stopMonitoringAndShowReport() {
        if (state != STATE_MONITORING) return;
        SessionReport r = finishMonitoring();
        if (r == null || !r.ok) {
            String err = r == null || r.error == null ? "监控结束" : r.error;
            new AlertDialog.Builder(this)
                    .setTitle("无法生成报告")
                    .setMessage(err)
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        openReport(r);
    }

    /** Finalise the engine session, restore idle UI. Returns null if engine missing. */
    private SessionReport finishMonitoring() {
        PostureEngine eng = engine;
        engine = null;
        state = STATE_IDLE;
        ui.removeCallbacks(monitorTick);
        wasAlerting = false;
        hideAlert();
        overlay.setAlert(false);
        SessionReport r = eng == null ? null : eng.finish();
        if (r != null) r.poseLabel = frontCamera ? "前置镜头" : "后置镜头";
        updateIdleUi();
        styleChips();
        return r;
    }

    private void openReport(SessionReport r) {
        ReportBus.report = r;
        startActivity(new Intent(this, ReportActivity.class));
    }
}

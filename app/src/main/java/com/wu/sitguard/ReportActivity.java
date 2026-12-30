package com.wu.sitguard;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Sitting-session report: score ring, summary, timeline, issue breakdown, advice, save as image. */
public class ReportActivity extends Activity {

    private SessionReport r;
    private LinearLayout col;
    private boolean saving = false;

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        r = ReportBus.report;
        if (r == null || !r.ok) {
            finish();
            return;
        }
        setContentView(buildUi());
    }

    private static String dur(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " 秒";
        return (s / 60) + " 分 " + (s % 60) + " 秒";
    }

    private View buildUi() {
        final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
        final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        Ui.fitSystemBars(root);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setClipToPadding(false);

        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Ui.BG);
        col.setPadding(dp(16), dp(10), dp(16), dp(24));

        // ---------- top bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.tv(this, "← 返回", 13, Ui.LIME, true);
        back.setPadding(dp(4), dp(8), dp(12), dp(8));
        back.setOnClickListener(v -> finish());
        topBar.addView(back);
        topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        topBar.addView(Ui.tv(this, "坐姿监控报告", 20, Ui.TEXT, true));
        col.addView(topBar);

        // ---------- chips
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(MATCH, WRAP);
        clp.topMargin = dp(2);
        String when = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(new Date(r.wallClock));
        chips.addView(makeInfoChip(when, Ui.SUB));
        chips.addView(makeInfoChip("监控 " + dur(r.goodMs + r.badMs + r.awayMs), Ui.SUB));
        chips.addView(makeInfoChip("提醒 " + r.alerts + " 次", r.alerts > 0 ? Ui.AMBER : Ui.SUB));
        col.addView(chips, clp);

        // ---------- score card
        int scoreColor = r.score >= 90 ? Ui.LIME : r.score >= 75 ? Ui.CYAN : r.score >= 60 ? Ui.AMBER : Ui.RED;
        LinearLayout scoreCard = new LinearLayout(this);
        scoreCard.setOrientation(LinearLayout.HORIZONTAL);
        scoreCard.setGravity(Gravity.CENTER_VERTICAL);
        scoreCard.setBackground(Ui.round(Ui.CARD, dp(18), Ui.LINE, 1));
        scoreCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(MATCH, WRAP);
        sclp.topMargin = dp(10);
        col.addView(scoreCard, sclp);

        ScoreRingView ring = new ScoreRingView(this);
        ring.setData(r.score, r.grade, scoreColor);
        scoreCard.addView(ring, new LinearLayout.LayoutParams(dp(128), dp(128)));

        LinearLayout scoreTxt = new LinearLayout(this);
        scoreTxt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        stlp.leftMargin = dp(12);
        scoreCard.addView(scoreTxt, stlp);
        scoreTxt.addView(Ui.tv(this, "等级：" + r.grade, 17, scoreColor, true));
        TextView sumTv = Ui.tv(this, r.summary == null ? "" : r.summary, 12.5f, Ui.SUB, false);
        sumTv.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams smlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        smlp.topMargin = dp(6);
        scoreTxt.addView(sumTv, smlp);

        // ---------- stats strip
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setBackground(Ui.round(Ui.CARD, dp(16), Ui.LINE, 1));
        stats.setPadding(dp(6), dp(12), dp(6), dp(12));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        stLp.topMargin = dp(10);
        col.addView(stats, stLp);
        addStat(stats, "良好坐姿", dur(r.goodMs), Ui.LIME);
        addStat(stats, "不良坐姿", dur(r.badMs), Ui.AMBER);
        addStat(stats, "离开 / 未识别", dur(r.awayMs), Ui.SUB);

        // ---------- timeline
        LinearLayout tlCard = addCard("全程坐姿时间线", "绿 = 良好，橙 = 不良，灰蓝 = 离开画面 / 未识别到上半身");
        TimelineBarView tl = new TimelineBarView(this);
        tl.setData(r.timeline, r.timelineStepMs);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(MATCH, dp(44));
        tlp.topMargin = dp(12);
        tlCard.addView(tl, tlp);

        // ---------- issues
        LinearLayout isCard = addCard("问题分布", "各问题占有效监控时长的比例（可同时命中多项）");
        long total = Math.max(1, r.totalMs);
        for (int i = 0; i < 4; i++) {
            long ms = r.issueMs[i];
            float frac = (float) ms / total;
            int pct = Math.round(100f * frac);
            IssueBarView row = new IssueBarView(this);
            int c = pct >= 30 ? Ui.RED : pct >= 8 ? Ui.AMBER : Ui.SUB;
            row.bind(PostureEngine.ISSUE_NAMES[i], dur(ms) + " · " + pct + "%", frac, c);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, dp(40));
            rlp.topMargin = i == 0 ? dp(10) : dp(12);
            isCard.addView(row, rlp);
        }

        // ---------- advice
        LinearLayout adviceCard = addCard("改进建议", null);
        int num = 1;
        for (String a : r.advice) {
            if (a == null || a.isEmpty()) continue;
            if (a.startsWith("以上为单摄像头")) continue;
            SpannableStringBuilder sb = new SpannableStringBuilder();
            String prefix = String.format(Locale.CHINA, "%02d  ", num++);
            sb.append(prefix);
            sb.setSpan(new ForegroundColorSpan(Ui.LIME), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(a);
            TextView tv = Ui.tv(this, "", 13, Ui.TEXT, false);
            tv.setText(sb);
            tv.setLineSpacing(dp(3), 1f);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(MATCH, WRAP);
            alp.topMargin = dp(10);
            adviceCard.addView(tv, alp);
        }

        // ---------- disclaimer
        TextView disclaimer = Ui.tv(this, "以上为单摄像头 2D 估算，仅供习惯提醒参考，非医疗诊断；如有疼痛请咨询专业人士。", 10.5f, Ui.DIM, false);
        disclaimer.setGravity(Gravity.CENTER);
        disclaimer.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams dislp = new LinearLayout.LayoutParams(MATCH, WRAP);
        dislp.topMargin = dp(14);
        col.addView(disclaimer, dislp);

        // ---------- bottom buttons
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        btnLp.topMargin = dp(14);
        TextView again = Ui.tv(this, "继续监控", 15, Ui.ON_LIME, true);
        again.setGravity(Gravity.CENTER);
        again.setBackground(Ui.round(Ui.LIME, dp(26)));
        again.setOnClickListener(v -> finish());
        TextView save = Ui.tv(this, "保存报告图片", 15, Ui.TEXT, true);
        save.setGravity(Gravity.CENTER);
        save.setBackground(Ui.round(Ui.CARD2, dp(26), Ui.LINE, 1));
        save.setOnClickListener(v -> saveReportImage());
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(50), 1f);
        l1.rightMargin = dp(5);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, dp(50), 1f);
        l2.leftMargin = dp(5);
        btns.addView(again, l1);
        btns.addView(save, l2);
        col.addView(btns, btnLp);

        scroll.addView(col, new ScrollView.LayoutParams(MATCH, WRAP));
        root.addView(scroll, new FrameLayout.LayoutParams(MATCH, MATCH));
        return root;
    }

    private void addStat(LinearLayout parent, String label, String val, int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.addView(Ui.tv(this, label, 10.5f, Ui.SUB, false));
        TextView v = Ui.tv(this, val, 14.5f, color, true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        c.addView(v, vlp);
        parent.addView(c, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    }

    private TextView makeInfoChip(String s, int color) {
        TextView t = Ui.tv(this, s, 11, color, true);
        t.setBackground(Ui.round(Ui.CARD, dp(12), Ui.LINE, 1));
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout addCard(String title, String subtitle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.CARD, dp(18), Ui.LINE, 1));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        col.addView(card, lp);
        if (title != null) card.addView(Ui.tv(this, title, 15, Ui.TEXT, true));
        if (subtitle != null) {
            TextView s = Ui.tv(this, subtitle, 11, Ui.SUB, false);
            s.setLineSpacing(dp(1), 1f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(4);
            card.addView(s, slp);
        }
        return card;
    }

    // ===================================================================================== save as image
    private void saveReportImage() {
        if (saving || col == null) return;
        saving = true;
        Toast.makeText(this, "正在生成报告图片…", Toast.LENGTH_SHORT).show();
        final int w = col.getWidth();
        final int h = col.getHeight();
        if (w <= 0 || h <= 0) {
            saving = false;
            return;
        }
        Bitmap sheet;
        try {
            sheet = Bitmap.createBitmap(w, h + dp(24), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(sheet);
            c.drawColor(Ui.BG);
            c.translate(0, dp(12));
            col.draw(c);
        } catch (Throwable t) {
            saving = false;
            Toast.makeText(this, "生成图片失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            String name = "SitGuard_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date()) + ".png";
            String msg;
            boolean ok = false;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SitGuard");
                    Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (uri != null) {
                        try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                            ok = os != null && sheet.compress(Bitmap.CompressFormat.PNG, 100, os);
                        }
                    }
                    msg = ok ? "已保存到相册 Pictures/SitGuard/" + name : "保存失败";
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), "SitGuard");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, name);
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        ok = sheet.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    }
                    msg = ok ? "已保存：" + f.getAbsolutePath() : "保存失败";
                }
            } catch (Throwable t) {
                msg = "保存失败：" + t.getMessage();
                ok = false;
            }
            final String fm = msg;
            runOnUiThread(() -> {
                saving = false;
                Toast.makeText(ReportActivity.this, fm, Toast.LENGTH_LONG).show();
            });
        }, "save-report").start();
    }
}

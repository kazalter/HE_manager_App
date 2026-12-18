package com.hemanager.motion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.*;
import android.widget.*;

import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

import org.json.*;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MotionActivity extends AndroidApplication
        implements TouchPlan.Output, VoicePlayer.Host {
    public int pixelWidth() {
        return getGraphics().getWidth();
    }

    public int pixelHeight() {
        return getGraphics().getHeight();
    }

    public void trace(String message) {
        Log.i("HEMotion", message);
    }

    public String replayStep(String id, int step) {
        return null;
    }

    volatile String sceneId;
    private static Library session;
    private Library library;
    private MotionStage stage;
    private TextView status;
    private ChallengePanel challenge;

    public void panel(Challenge.Frame state) {
        runOnUiThread(
                () -> {
                    if (!isFinishing() && challenge != null) challenge.show(state);
                });
    }

    private View canvas, tools;
    volatile boolean toolsHidden;

    boolean revealArea(int y) {
        return toolsHidden && y < dp(64);
    }

    private volatile int surfaceWidth, surfaceHeight;
    private int slop;

    public int viewWidth() {
        return surfaceWidth;
    }

    int viewHeight() {
        return surfaceHeight;
    }

    public int touchSlop() {
        return slop;
    }

    void toggleTools() {
        runOnUiThread(
                () -> {
                    if (tools == null) return;
                    toolsHidden = !toolsHidden;
                    tools.setVisibility(toolsHidden ? View.GONE : View.VISIBLE);
                    if (toolsHidden && !prefs.getBoolean("revealHint", false)) {
                        Toast.makeText(this, "轻触画面顶部可显示操作栏", Toast.LENGTH_SHORT).show();
                        prefs.edit().putBoolean("revealHint", true).apply();
                    }
                });
    }

    public void clearVoice() {
        runOnUiThread(
                () -> {
                    if (voice != null) voice.stop();
                });
    }

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private VoicePlayer voice;
    private TextView stats, trackPlay, trackTime;
    private LinearLayout trackBar;
    private SeekBar seek;
    private SharedPreferences prefs;
    private int quality, rate;
    private float volume, speed;
    private boolean stopped, enabledStats, trackWasPaused;
    private long deadline;
    private final Choreographer.FrameCallback pacer =
            new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long nanos) {
                    if (!foreground || stopped || rate == 0) return;
                    long step = 1_000_000_000L / rate;
                    if (deadline == 0 || nanos - deadline > step) deadline = nanos;
                    if (nanos + 250_000L >= deadline) {
                        getGraphics().requestRendering();
                        deadline += step;
                    }
                    Choreographer.getInstance().postFrameCallback(this);
                }
            };
    private boolean foreground;

    public static void disconnect(Library library) {
        if (session == library) session = null;
    }

    public static void open(Activity from, Library active, String id) {
        session = active;
        from.startActivity(new Intent(from, MotionActivity.class).putExtra("skin", id));
    }

    protected Library source() throws Exception {
        return session;
    }

    protected String mode() {
        return "play";
    }

    protected int percent() {
        return 100;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        WindowManager.LayoutParams params = getWindow().getAttributes();
        prefs = getSharedPreferences("play", MODE_PRIVATE);
        boolean watching = mode().equals("play");
        rate = watching ? prefs.getInt("rate", 0) : 0;
        quality = watching ? prefs.getInt("quality", 100) : percent();
        volume = watching ? prefs.getFloat("volume", 1) : 1;
        speed = watching ? prefs.getFloat("speed", 1) : 1;
        enabledStats = watching && prefs.getBoolean("stats", false);
        params.preferredRefreshRate = watching ? rate : 60;
        getWindow().setAttributes(params);
        String id = getIntent().getStringExtra("skin");
        try {
            Library.checkId(id);
            library = source();
            if (library == null) throw new IllegalStateException();
        } catch (Exception e) {
            initialize(new com.badlogic.gdx.ApplicationAdapter() {});
            finish();
            return;
        }

        long start = SystemClock.elapsedRealtime();
        stage = new MotionStage(this, library, io, id, mode(), start);
        voice = new VoicePlayer(this, this, library, io);
        voice.options(speed, volume);
        stage.speed = speed;
        AndroidApplicationConfiguration cfg = new AndroidApplicationConfiguration();
        cfg.useAccelerometer = false;
        cfg.useCompass = false;
        cfg.disableAudio = true;
        cfg.r = cfg.g = cfg.b = 8;
        View surface = initializeForView(stage, cfg);
        canvas = surface;
        slop = ViewConfiguration.get(this).getScaledTouchSlop();
        surface.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    surfaceWidth = r - l;
                    surfaceHeight = b - t;
                    if (surfaceWidth > 0 && surfaceHeight > 0 && quality != 100) resolution();
                    if (challenge != null) {
                        challenge.getLayoutParams().width =
                                Math.min(dp(408), Math.max(1, surfaceWidth - dp(24)));
                        challenge.requestLayout();
                    }
                });
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(12, 16, 23));
        frame.addView(surface);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        status.setPadding(dp(14), dp(7), dp(14), dp(7));
        status.setBackground(panel(0xdb101b29, 12));
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(4);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        frame.addView(
                status,
                new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        info("正在读取装束…");
        if (mode().equals("play")) {
            LinearLayout actions = new LinearLayout(this);
            actions.setBackground(panel(0xd4162030, 24));
            actions.setPadding(dp(6), 0, dp(6), 0);
            button(actions, "返回", v -> finish());
            button(actions, "场景", v -> postRunnable(() -> stage.menu(true)));
            button(actions, "动作", v -> postRunnable(() -> stage.menu(false)));
            button(actions, "语音", v -> postRunnable(stage::voices));
            button(
                    actions,
                    "热区",
                    v ->
                            postRunnable(
                                    () -> {
                                        stage.hints = !stage.hints;
                                        highlight(v, stage.hints);
                                    }));
            button(
                    actions,
                    "暂停",
                    v -> {
                        stopped = !stopped;
                        ((TextView) v).setText(stopped ? "播放" : "暂停");
                        if (stopped) trackWasPaused = voice.paused();
                        if (stopped || !trackWasPaused) voice.pause(stopped);
                        boolean value = stopped;
                        postRunnable(
                                () -> {
                                    stage.paused = value;
                                    if (value) stage.cancelTouch();
                                });
                        schedule();
                    });
            button(
                    actions,
                    "调景",
                    v ->
                            postRunnable(
                                    () -> {
                                        stage.cancelTouch();
                                        stage.adjusting = !stage.adjusting;
                                        highlight(v, stage.adjusting);
                                        runOnUiThread(
                                                () ->
                                                        Toast.makeText(
                                                                        this,
                                                                        stage.adjusting
                                                                                ? "拖动平移，双指缩放。再点调景恢复互动"
                                                                                : "已恢复角色互动",
                                                                        Toast.LENGTH_SHORT)
                                                                .show());
                                    }));
            button(actions, "复位", v -> postRunnable(stage::resetCamera));
            button(
                    actions,
                    "重置",
                    v -> {
                        voice.stop();
                        postRunnable(stage::reset);
                    });
            button(actions, "设置", v -> options());
            button(actions, "收起", v -> toggleTools());
            addHostActions(frame, id);
            HorizontalScrollView strip = new HorizontalScrollView(this);
            strip.setHorizontalScrollBarEnabled(false);
            tools = strip;
            strip.addView(actions);
            FrameLayout.LayoutParams tl =
                    new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            tl.setMargins(dp(10), dp(14), dp(10), 0);
            frame.addView(strip, tl);
            stats = new TextView(this);
            stats.setPadding(dp(12), dp(7), dp(12), dp(7));
            stats.setBackground(panel(0xcc101927, 10));
            stats.setTextColor(0xff90eed1);
            stats.setVisibility(View.GONE);
            stats.setTextSize(12);
            FrameLayout.LayoutParams st =
                    new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            st.setMargins(dp(12), dp(72), 0, 0);
            frame.addView(stats, st);
            addTrackBar(frame);
            frame.setOnApplyWindowInsetsListener(
                    (v, insets) -> {
                        if (android.os.Build.VERSION.SDK_INT >= 28
                                && insets.getDisplayCutout() != null) {
                            var cutout = insets.getDisplayCutout();
                            tl.topMargin = dp(14) + cutout.getSafeInsetTop();
                            tl.leftMargin = dp(10) + cutout.getSafeInsetLeft();
                            tl.rightMargin = dp(10) + cutout.getSafeInsetRight();
                            strip.requestLayout();
                        }
                        return insets;
                    });
        }
        challenge = new ChallengePanel(this, index -> postRunnable(() -> stage.panelInput(index)));
        FrameLayout.LayoutParams panelLayout =
                new FrameLayout.LayoutParams(
                        Math.min(dp(408), getResources().getDisplayMetrics().widthPixels - dp(24)),
                        -2,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        panelLayout.bottomMargin = dp(18);
        frame.addView(challenge, panelLayout);
        setContentView(frame);
    }

    String sample(
            String id,
            boolean failed,
            Rig rig,
            com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch batch) {
        return null;
    }

    protected void addHostActions(FrameLayout frame, String id) {}

    private int dp(int n) {
        return Math.round(getResources().getDisplayMetrics().density * n);
    }

    private void button(LinearLayout row, String name, View.OnClickListener listener) {
        TextView b = new TextView(this);
        b.setGravity(Gravity.CENTER);
        b.setText(name);
        b.setMinWidth(dp(48));
        b.setMaxLines(1);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            b.setAutoSizeTextTypeUniformWithConfiguration(
                    11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setTextSize(15);
        b.setTextColor(Color.WHITE);
        b.setOnClickListener(listener);
        row.addView(
                b,
                Math.max(
                        dp(48),
                        Math.min(dp(62), getResources().getDisplayMetrics().widthPixels / 6)),
                dp(48));
    }

    private String caption = "", progress = "";

    void notice(String text) {
        runOnUiThread(
                () -> {
                    if (!isDestroyed() && !isFinishing())
                        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
                });
    }

    void info(String line) {
        runOnUiThread(
                () -> {
                    caption = line;
                    updateStatus();
                });
    }

    void progress(String text) {
        if (mode().equals("play"))
            runOnUiThread(
                    () -> {
                        progress = text;
                        updateStatus();
                    });
    }

    private void updateStatus() {
        if (isDestroyed() || isFinishing() || status == null) return;
        String line = progress.isEmpty() ? caption : progress;
        status.setText(line);
        status.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private GradientDrawable panel(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(color);
        d.setStroke(dp(1), 0x22e6f1ff);
        return d;
    }

    private void highlight(View v, boolean on) {
        runOnUiThread(() -> ((TextView) v).setTextColor(on ? 0xff76e3c4 : Color.WHITE));
    }

    private void resolution() {
        if (canvas instanceof SurfaceView sv && surfaceWidth > 0 && surfaceHeight > 0) {
            if (quality == 100) sv.getHolder().setSizeFromLayout();
            else
                sv.getHolder()
                        .setFixedSize(surfaceWidth * quality / 100, surfaceHeight * quality / 100);
        }
    }

    private void schedule() {
        Choreographer choreographer = Choreographer.getInstance();
        choreographer.removeFrameCallback(pacer);
        deadline = 0;
        if (stage == null) return;
        getGraphics().setContinuousRendering(!stopped && rate == 0);
        if (!stopped && rate > 0 && foreground) choreographer.postFrameCallback(pacer);
    }

    private void addTrackBar(FrameLayout root) {
        trackBar = new LinearLayout(this);
        trackBar.setGravity(Gravity.CENTER);
        trackBar.setBackground(panel(0xdd101b29, 24));
        button(
                trackBar,
                "暂停",
                v -> {
                    if (!stopped) voice.pause(!voice.paused());
                });
        trackPlay = (TextView) trackBar.getChildAt(0);
        seek = new SeekBar(this);
        seek.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onStartTrackingTouch(SeekBar b) {}

                    public void onProgressChanged(SeekBar b, int progress, boolean user) {}

                    public void onStopTrackingTouch(SeekBar b) {
                        voice.seek(b.getProgress());
                    }
                });
        trackBar.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1));
        trackTime = new TextView(this);
        trackTime.setTextColor(Color.WHITE);
        trackTime.setTextSize(12);
        trackBar.addView(trackTime);
        button(trackBar, "结束", v -> voice.stop());
        FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        lp.setMargins(dp(16), 0, dp(16), dp(18));
        root.addView(trackBar, lp);
        trackBar.setVisibility(View.GONE);
    }

    private static String time(int millis) {
        return String.format(
                java.util.Locale.ROOT, "%02d:%02d", millis / 60000, millis / 1000 % 60);
    }

    volatile AudioTimeline.Sample audioTime;

    public void track(String scene, boolean playing, int position, int duration) {
        boolean visible = scene != null;
        audioTime =
                visible
                        ? new AudioTimeline.Sample(
                                scene, position, duration, playing ? speed : 0, System.nanoTime())
                        : null;
        if (trackBar == null) return;
        if (visible != (trackBar.getVisibility() == View.VISIBLE)) {
            trackBar.setVisibility(visible ? View.VISIBLE : View.GONE);
            ((FrameLayout.LayoutParams) status.getLayoutParams()).bottomMargin =
                    dp(visible ? 78 : 16);
            status.requestLayout();
        }
        if (!visible) return;
        if (!seek.isPressed()) {
            seek.setMax(duration);
            seek.setProgress(position);
        }
        String action = playing ? "暂停" : "继续";
        if (!action.contentEquals(trackPlay.getText())) trackPlay.setText(action);
        String label = getString(R.string.motion_time, time(position), time(duration));
        if (!label.contentEquals(trackTime.getText())) trackTime.setText(label);
    }

    public void caption(String text) {
        info(text);
    }

    public void speak(String id, String file, String line) {
        runOnUiThread(
                () -> {
                    if (foreground && !stopped && !isFinishing()) voice.play(id, file, line, false);
                });
    }

    void chooseVoice(String id, JSONArray tracks) {
        runOnUiThread(
                () -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (tracks == null || tracks.length() == 0) {
                        Toast.makeText(this, "暂无可选音轨", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String[] names = new String[tracks.length()];
                    for (int i = 0; i < names.length; i++) {
                        JSONObject a = tracks.optJSONObject(i);
                        String text = a.optString("text");
                        String category = a.optString("category", "");
                        names[i] =
                                (i + 1)
                                        + "    "
                                        + (category.isEmpty() ? "语音" : category)
                                        + "    "
                                        + (text.isEmpty() ? a.optString("file") : text);
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("选听语音")
                            .setItems(
                                    names,
                                    (dialog, i) -> {
                                        JSONObject a = tracks.optJSONObject(i);
                                        if (stopped) {
                                            Toast.makeText(this, "请先恢复播放", Toast.LENGTH_SHORT)
                                                    .show();
                                            return;
                                        }
                                        voice.play(
                                                id, a.optString("file"), a.optString("text"), true);
                                    })
                            .show();
                });
    }

    void stats(long fps, long us, long draws) {
        if (stats == null) return;
        runOnUiThread(
                () -> {
                    stats.setVisibility(enabledStats ? View.VISIBLE : View.GONE);
                    if (enabledStats)
                        stats.setText(
                                getString(
                                        R.string.motion_stats,
                                        fps,
                                        pixelWidth(),
                                        pixelHeight(),
                                        us,
                                        draws));
                });
    }

    private void options() {
        String[] rows = {
            "播放速度    " + speed + " ×",
            "音量    " + Math.round(volume * 100) + "%",
            "画质    " + quality + "%",
            "帧率    " + (rate == 0 ? "跟随系统" : rate + " FPS"),
            "渲染统计    " + (enabledStats ? "开" : "关")
        };
        new AlertDialog.Builder(this)
                .setTitle("播放设置")
                .setItems(
                        rows,
                        (dialog, i) -> {
                            String[][] labels = {
                                {"0.5 ×", "0.75 ×", "1 ×", "1.25 ×", "1.5 ×", "2 ×"},
                                {"静音", "25%", "50%", "75%", "100%"},
                                {"原分辨率", "75%"},
                                {"跟随系统", "60 FPS", "90 FPS", "120 FPS"},
                                {"关闭", "开启"}
                            };
                            new AlertDialog.Builder(this)
                                    .setTitle(rows[i])
                                    .setItems(
                                            labels[i],
                                            (choice, n) -> {
                                                switch (i) {
                                                    case 0 -> {
                                                        speed =
                                                                new float[] {
                                                                            .5f, .75f, 1, 1.25f,
                                                                            1.5f, 2
                                                                        }
                                                                        [n];
                                                        postRunnable(() -> stage.speed = speed);
                                                    }
                                                    case 1 -> volume = n * .25f;
                                                    case 2 -> {
                                                        quality = n == 0 ? 100 : 75;
                                                        resolution();
                                                    }
                                                    case 3 -> {
                                                        rate = new int[] {0, 60, 90, 120}[n];
                                                        WindowManager.LayoutParams params =
                                                                getWindow().getAttributes();
                                                        params.preferredRefreshRate = rate;
                                                        getWindow().setAttributes(params);
                                                        schedule();
                                                    }
                                                    case 4 -> {
                                                        enabledStats = n == 1;
                                                        stats.setVisibility(View.GONE);
                                                    }
                                                }
                                                voice.options(speed, volume);
                                                prefs.edit()
                                                        .putInt("rate", rate)
                                                        .putInt("quality", quality)
                                                        .putFloat("speed", speed)
                                                        .putFloat("volume", volume)
                                                        .putBoolean("stats", enabledStats)
                                                        .apply();
                                            })
                                    .show();
                        })
                .show();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) getWindow().getDecorView().setSystemUiVisibility(5894);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (voice != null) voice.foreground(true);
        schedule();
    }

    @Override
    protected void onPause() {
        foreground = false;
        Choreographer.getInstance().removeFrameCallback(pacer);
        if (voice != null) voice.foreground(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}

package com.hemanager.motion;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.*;
import android.widget.*;

import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MotionActivity extends AndroidApplication implements TouchPlan.Output {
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
                    if (tools != null)
                        tools.setVisibility(tools.isShown() ? View.GONE : View.VISIBLE);
                });
    }

    public void clearVoice() {
        runOnUiThread(
                () -> {
                    stopVoice();
                    info("");
                });
    }

    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private MediaPlayer audio;
    private int voiceGeneration;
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
        params.preferredRefreshRate = 60;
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
                });
        if (percent() == 75 && surface instanceof SurfaceView sv) {
            surface.addOnLayoutChangeListener(
                    (v, l, t, r, b, ol, ot, or, ob) -> {
                        if (r > l && b > t)
                            sv.getHolder().setFixedSize((r - l) * 3 / 4, (b - t) * 3 / 4);
                    });
        }
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(12, 16, 23));
        frame.addView(surface);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        status.setPadding(dp(14), dp(7), dp(14), dp(7));
        status.setBackgroundColor(0xcc111823);
        frame.addView(
                status,
                new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        info("正在读取装束…");
        if (mode().equals("play")) {
            LinearLayout actions = new LinearLayout(this);
            actions.setBackgroundColor(0xb9111823);
            button(actions, "返回", v -> finish());
            button(actions, "场景", v -> postRunnable(() -> stage.menu(true)));
            button(actions, "动作", v -> postRunnable(() -> stage.menu(false)));
            button(
                    actions,
                    "热区",
                    v ->
                            postRunnable(
                                    () -> {
                                        stage.hints = !stage.hints;
                                        runOnUiThread(
                                                () ->
                                                        ((TextView) v)
                                                                .setTextColor(
                                                                        stage.hints
                                                                                ? 0xff76e3c4
                                                                                : Color.WHITE));
                                    }));
            button(
                    actions,
                    "暂停",
                    v ->
                            postRunnable(
                                    () -> {
                                        stage.paused = !stage.paused;
                                        if (stage.paused) stage.cancelTouch();
                                        getGraphics().setContinuousRendering(!stage.paused);
                                        runOnUiThread(
                                                () -> {
                                                    ((TextView) v)
                                                            .setText(stage.paused ? "播放" : "暂停");
                                                    stopVoice();
                                                });
                                    }));
            button(
                    actions,
                    "重置",
                    v -> {
                        stopVoice();
                        postRunnable(stage::reset);
                    });
            addHostActions(frame, id);
            HorizontalScrollView strip = new HorizontalScrollView(this);
            strip.setHorizontalScrollBarEnabled(false);
            tools = strip;
            strip.addView(actions);
            frame.addView(strip, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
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

    String sample(String id, boolean failed) {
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

    void info(String line) {
        runOnUiThread(
                () -> {
                    if (isFinishing() || status == null) return;
                    status.setText(line);
                    status.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
                });
    }

    private void stopVoice() {
        voiceGeneration++;
        if (audio != null) {
            audio.release();
            audio = null;
        }
    }

    public void speak(String id, String file, String line) {
        runOnUiThread(
                () -> {
                    if (!foreground || isFinishing()) return;
                    stopVoice();
                    int gen = voiceGeneration;
                    info(line);
                    status.postDelayed(
                            () -> {
                                if (gen == voiceGeneration) info("");
                            },
                            Math.max(3500, line.length() * 160L));
                    if (file.isEmpty() || io.isShutdown()) return;
                    io.execute(
                            () -> {
                                try {
                                    File local = library.voice(id, file);
                                    runOnUiThread(
                                            () -> {
                                                if (!foreground || gen != voiceGeneration) return;
                                                try {
                                                    audio = new MediaPlayer();
                                                    audio.setDataSource(local.getPath());
                                                    audio.setOnPreparedListener(
                                                            mp -> {
                                                                if (mp == audio && foreground)
                                                                    mp.start();
                                                            });
                                                    audio.setOnCompletionListener(
                                                            mp -> {
                                                                if (mp == audio) {
                                                                    mp.release();
                                                                    audio = null;
                                                                }
                                                            });
                                                    audio.setOnErrorListener(
                                                            (mp, what, extra) -> {
                                                                if (mp == audio) stopVoice();
                                                                return true;
                                                            });
                                                    audio.prepareAsync();
                                                } catch (Exception e) {
                                                    stopVoice();
                                                }
                                            });
                                } catch (Exception e) {
                                    Log.w("HEMotion", "Voice unavailable");
                                }
                            });
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
    }

    @Override
    protected void onPause() {
        foreground = false;
        stopVoice();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}

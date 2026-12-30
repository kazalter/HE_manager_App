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
                    if (!isFinishing() && challenge != null) {
                        if (showingPanel != (state != null)) {
                            showingPanel = state != null;
                            scheduleHide();
                        }
                        challenge.show(state);
                        placeBottomOverlays();
                    }
                });
    }

    private int bottomInset;

    private void placeBottomOverlays() {
        if (status == null || challenge == null) return;
        int bottom = Math.max(dp(16), bottomInset) + (lower != null && !toolsHidden ? dp(56) : 0);
        if (trackBar != null && trackBar.getVisibility() == View.VISIBLE) {
            bottom += Math.max(dp(48), trackBar.getHeight()) + dp(8);
        }
        setBottom(challenge, bottom);
        if (challenge.getVisibility() == View.VISIBLE) bottom += challenge.getHeight() + dp(8);
        setBottom(status, bottom);
    }

    private void setBottom(View child, int margin) {
        FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) child.getLayoutParams();
        if (layout.bottomMargin == margin) return;
        layout.bottomMargin = margin;
        child.requestLayout();
    }

    private View canvas, tools, lower;
    private TextView hintButton, expandButton;
    private HintLayer dots;

    void updateHints(TouchPlan plan) {
        if (dots == null) return;
        float density = getResources().getDisplayMetrics().density;
        var markers =
                plan == null
                        ? java.util.Collections.<HintLayer.Marker>emptyList()
                        : plan.markers(surfaceWidth / density, surfaceHeight / density);
        runOnUiThread(() -> dots.show(markers));
    }

    @Override
    public void flash(float x, float y) {
        if (dots == null) return;
        float density = getResources().getDisplayMetrics().density;
        runOnUiThread(() -> dots.flash(x * surfaceWidth / density, y * surfaceHeight / density));
    }

    private volatile boolean fullscreen;

    boolean landscape() {
        return fullscreen;
    }

    boolean singleCamera() {
        return !getPackageName().startsWith("com.hemanager.viewer");
    }

    private String orientationLabel() {
        if (!fullscreen) return "全屏";
        return singleCamera() ? "收起" : "竖屏";
    }

    private void orientation() {
        postRunnable(stage::cancelTouch);
        fullscreen = !fullscreen;
        setRequestedOrientation(
                fullscreen
                        ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        expandButton.setText(orientationLabel());
        boolean accessible =
                ((android.view.accessibility.AccessibilityManager)
                                getSystemService(ACCESSIBILITY_SERVICE))
                        .isTouchExplorationEnabled();
        if (toolsHidden != (fullscreen && !accessible)) toggleTools();
        placeBottomOverlays();
    }

    void hintAvailable(boolean available) {
        runOnUiThread(
                () -> {
                    if (hintButton != null)
                        hintButton.setVisibility(available ? View.VISIBLE : View.GONE);
                    stageReady = true;
                    scheduleHide();
                });
    }

    private void toggleHint() {
        stage.hints = !stage.hints;
        library.history().edit().putBoolean("hints", stage.hints).apply();
        hintButton.setTextColor(stage.hints ? 0xff82e6cc : Color.WHITE);
        hintButton.setSelected(stage.hints);
    }

    @Override
    public void hit(String scene, String action) {
        runOnUiThread(() -> canvas.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY));
    }

    public int radiusPixels() {
        return dp(22);
    }

    private TextView modeButton;
    private int interaction;
    private int subtitleSize;
    private boolean autoHide, showingPanel, stageReady;
    private final Runnable hide =
            () -> {
                if (this.foreground
                        && !this.stopped
                        && !this.toolsHidden
                        && !showingPanel
                        && hasWindowFocus()) toggleTools();
            };

    private void scheduleHide() {
        if (tools == null) return;
        tools.removeCallbacks(hide);
        if (autoHide
                && (stageReady || singleCamera())
                && fullscreen
                && !toolsHidden
                && !stopped
                && !showingPanel
                && !((android.view.accessibility.AccessibilityManager)
                                getSystemService(ACCESSIBILITY_SERVICE))
                        .isTouchExplorationEnabled()) tools.postDelayed(hide, 5000);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (tools != null) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) tools.removeCallbacks(hide);
            else if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) scheduleHide();
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public void onBackPressed() {
        if (showingPanel) {
            if (stopped) notice("请先恢复播放");
            else postRunnable(() -> stage.panelInput(-1));
        } else if (interaction != 0) {
            chooseMode(0);
            if (toolsHidden) toggleTools();
        } else if (fullscreen && singleCamera()) orientation();
        else super.onBackPressed();
    }

    volatile boolean toolsHidden;

    boolean revealArea(int y) {
        return false;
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
                    if (tools == null || !fullscreen && !toolsHidden) return;
                    toolsHidden = !toolsHidden;
                    scheduleHide();
                    tools.setVisibility(toolsHidden ? View.GONE : View.VISIBLE);
                    if (lower != null) lower.setVisibility(toolsHidden ? View.GONE : View.VISIBLE);
                    placeBottomOverlays();
                    if (toolsHidden && !prefs.getBoolean("doubleTapHint", false)) {
                        Toast.makeText(this, "双击空白处或双指轻点显示操作栏", Toast.LENGTH_SHORT).show();
                        prefs.edit().putBoolean("doubleTapHint", true).apply();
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
        open(from, active, id, id);
    }

    public static void open(Activity from, Library active, String id, String initial) {
        session = active;
        from.startActivity(
                new Intent(from, MotionActivity.class)
                        .putExtra("skin", id)
                        .putExtra("origin", initial));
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
        fullscreen = watching && !singleCamera();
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
        dots = new HintLayer(this);
        frame.addView(dots);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        subtitleSize = prefs.getInt("subtitle", 14);
        autoHide = prefs.getBoolean("autoHide", true);
        status.setTextSize(subtitleSize == 0 ? 14 : subtitleSize);
        status.setMaxWidth(dp(640));
        status.setPadding(dp(14), dp(7), dp(14), dp(7));
        status.setBackground(panel(0xdb101b29, 12));
        status.setGravity(Gravity.CENTER);
        status.setMaxLines(4);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        frame.addView(
                status,
                new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        progress("正在载入装束 · 0%");
        if (mode().equals("play")) {
            LinearLayout actions = new LinearLayout(this);
            actions.setBackground(panel(0xd4162030, 24));
            actions.setPadding(dp(6), 0, dp(6), 0);
            button(actions, "图鉴", v -> finish());
            button(actions, "互动", v -> interaction());
            modeButton = (TextView) actions.getChildAt(1);
            modeButton.setTextColor(0xff82e4cc);
            button(actions, "语音", v -> postRunnable(stage::voices));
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
                        scheduleHide();
                    });
            button(actions, "更多", v -> more());
            button(
                    actions,
                    volume == 0 ? "有声" : "静音",
                    v -> {
                        if (volume > 0) {
                            prefs.edit().putFloat("beforeMute", volume).apply();
                            volume = 0;
                        } else volume = prefs.getFloat("beforeMute", 1);
                        voice.options(speed, volume);
                        prefs.edit().putFloat("volume", volume).apply();
                        ((TextView) v).setText(volume == 0 ? "有声" : "静音");
                    });
            LinearLayout bottomRow = new LinearLayout(this);
            lower = bottomRow;
            bottomRow.setBackground(panel(0xd4162030, 24));
            button(bottomRow, "提示点", v -> toggleHint());
            hintButton = (TextView) bottomRow.getChildAt(0);
            hintButton.setSelected(stage.hints);
            hintButton.setTextColor(stage.hints ? 0xff82e6cc : Color.WHITE);
            button(bottomRow, "镜头", v -> cameraMenu());
            button(bottomRow, "场景", v -> postRunnable(() -> stage.menu(true)));
            button(bottomRow, orientationLabel(), v -> orientation());
            expandButton = (TextView) bottomRow.getChildAt(3);
            expandButton.setTextColor(0xff82e6cc);
            FrameLayout.LayoutParams bottomParams =
                    new FrameLayout.LayoutParams(
                            -2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            bottomParams.bottomMargin = dp(14);
            frame.addView(bottomRow, bottomParams);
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
                        int bottom = Math.max(dp(16), insets.getSystemWindowInsetBottom());
                        if (android.os.Build.VERSION.SDK_INT >= 29)
                            bottom =
                                    Math.max(
                                            bottom,
                                            insets.getMandatorySystemGestureInsets().bottom);
                        bottomInset = bottom;
                        setBottom(lower, bottom);
                        setBottom(trackBar, bottom + dp(56));
                        placeBottomOverlays();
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
        View.OnLayoutChangeListener overlays =
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    if (b - t != ob - ot) placeBottomOverlays();
                };
        challenge.addOnLayoutChangeListener(overlays);
        if (trackBar != null) trackBar.addOnLayoutChangeListener(overlays);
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
        seek.setContentDescription("音轨进度");
        trackBar.addView(seek, new LinearLayout.LayoutParams(0, dp(48), 1));
        trackTime = new TextView(this);
        trackTime.setTextColor(Color.WHITE);
        trackTime.setTextSize(12);
        trackBar.addView(trackTime);
        trackTime.setPadding(dp(6), 0, dp(6), 0);
        if (getResources().getConfiguration().screenWidthDp >= 600) {
            button(trackBar, "−15秒", v -> voice.skip(-15000));
            button(trackBar, "+15秒", v -> voice.skip(15000));
        }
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
            placeBottomOverlays();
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

    public void audioNotice(String text) {
        info(text);
    }

    public void caption(String text) {
        info(subtitleSize == 0 ? "" : text);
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

    private void chooseMode(int n) {
        interaction = n;
        modeButton.setText(new String[] {"互动", "观看", "镜头"}[n]);
        postRunnable(() -> stage.setInteraction(MotionStage.Interaction.values()[n]));
        if (n == 1 && !toolsHidden) toggleTools();
        if (n == 2) notice("双指平移与缩放，返回可恢复互动");
    }

    private void cameraMenu() {
        new AlertDialog.Builder(this)
                .setTitle("镜头")
                .setItems(
                        new String[] {"适应", "填充", "原始", "重置视角"},
                        (dialog, n) ->
                                postRunnable(
                                        () -> {
                                            if (n == 3) stage.resetCamera();
                                            else stage.framing(Framing.Mode.values()[n]);
                                        }))
                .show();
    }

    private void interaction() {
        new AlertDialog.Builder(this)
                .setTitle("观看模式")
                .setSingleChoiceItems(
                        new String[] {"互动　轻触角色，双指缩放", "纯观看　横屏双击空白显示操作栏", "镜头调整　双指平移与缩放"},
                        interaction,
                        (d, n) -> {
                            d.dismiss();
                            chooseMode(n);
                        })
                .show();
    }

    private void background() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        java.util.List<String> labels = new java.util.ArrayList<>();
        java.util.List<String> options = new java.util.ArrayList<>(library.menuBackdrops());
        java.util.Collections.addAll(options, "street", "yard", "soft", "dark");
        for (String key : options) {
            if (!key.equals("soft") && !key.equals("dark") && !library.hasBackdrop(key)) continue;
            keys.add(key);
            labels.add(
                    switch (key) {
                        case "street" -> "街景";
                        case "yard" -> "木桶庭院";
                        case "soft" -> "柔光渐变";
                        case "dark" -> "深色";
                        default -> library.menuName(key);
                    });
        }
        int selected = keys.indexOf(library.history().getString("background", "street"));
        new AlertDialog.Builder(this)
                .setTitle("观看背景")
                .setSingleChoiceItems(
                        labels.toArray(new String[0]),
                        selected < 0 ? keys.indexOf("soft") : selected,
                        (dialog, n) -> {
                            dialog.dismiss();
                            String key = keys.get(n);
                            library.history().edit().putString("background", key).apply();
                            postRunnable(() -> stage.background(key));
                        })
                .show();
    }

    private void more() {
        new AlertDialog.Builder(this)
                .setTitle("观看选项")
                .setItems(
                        new String[] {
                            "预览动作",
                            stage.hints ? "隐藏互动热区" : "显示互动热区",
                            "画面构图",
                            "复位镜头",
                            "重置互动",
                            "播放设置",
                            "观看背景",
                            "用网页打开"
                        },
                        (d, n) -> {
                            switch (n) {
                                case 0 -> postRunnable(() -> stage.menu(false));
                                case 1 -> toggleHint();
                                case 2 ->
                                        new AlertDialog.Builder(this)
                                                .setTitle("画面构图")
                                                .setItems(
                                                        new String[] {
                                                            "适应画面 · 保留初始热区",
                                                            "填充屏幕 · 可能裁切边缘",
                                                            "原始构图 · 遮罩或预制体范围"
                                                        },
                                                        (dialog, k) ->
                                                                postRunnable(
                                                                        () ->
                                                                                stage.framing(
                                                                                        Framing.Mode
                                                                                                .values()[
                                                                                                k])))
                                                .show();
                                case 3 -> postRunnable(stage::resetCamera);
                                case 4 -> {
                                    voice.stop();
                                    postRunnable(stage::reset);
                                }
                                case 5 -> options();
                                case 6 -> background();
                                case 7 -> {
                                    try {
                                        startActivity(
                                                new Intent(
                                                        Intent.ACTION_VIEW,
                                                        android.net.Uri.parse(
                                                                library.web(
                                                                        "/live2d?game=crosscore"))));
                                    } catch (android.content.ActivityNotFoundException missing) {
                                        notice("未找到浏览器");
                                    }
                                }
                            }
                        })
                .show();
    }

    private void options() {
        String[] rows = {
            "播放速度    " + speed + " ×",
            "音量    " + Math.round(volume * 100) + "%",
            "画质    " + quality + "%",
            "帧率    " + (rate == 0 ? "跟随系统" : rate + " FPS"),
            "渲染统计    " + (enabledStats ? "开" : "关"),
            "字幕    " + (subtitleSize == 0 ? "关闭" : subtitleSize + " sp"),
            "自动隐藏操作栏    " + (autoHide ? "开" : "关"),
            "记住每套镜头    " + (library.history().getBoolean("rememberCamera", true) ? "开" : "关"),
            "从上次场景继续    " + (library.history().getBoolean("resume", false) ? "开" : "关")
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
                                {"关闭", "开启"},
                                {"关闭", "小", "标准", "大", "特大"},
                                {"关闭", "开启"},
                                {"关闭", "开启"},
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
                                                    case 5 -> {
                                                        subtitleSize =
                                                                new int[] {0, 12, 14, 18, 22}[n];
                                                        status.setTextSize(
                                                                subtitleSize == 0
                                                                        ? 14
                                                                        : subtitleSize);
                                                        if (subtitleSize == 0) caption("");
                                                    }
                                                    case 6 -> {
                                                        autoHide = n == 1;
                                                        scheduleHide();
                                                    }
                                                    case 7 -> {
                                                        library.history()
                                                                .edit()
                                                                .putBoolean(
                                                                        "rememberCamera", n == 1)
                                                                .apply();
                                                        postRunnable(
                                                                () -> stage.rememberCamera(n == 1));
                                                    }
                                                    case 8 ->
                                                            library.history()
                                                                    .edit()
                                                                    .putBoolean("resume", n == 1)
                                                                    .apply();
                                                    case 4 -> {
                                                        enabledStats = n == 1;
                                                        stats.setVisibility(View.GONE);
                                                    }
                                                }
                                                voice.options(speed, volume);
                                                prefs.edit()
                                                        .putInt("subtitle", subtitleSize)
                                                        .putBoolean("autoHide", autoHide)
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
        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(5894);
            scheduleHide();
        }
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
        if (tools != null) tools.removeCallbacks(hide);
        Choreographer.getInstance().removeFrameCallback(pacer);
        if (voice != null) voice.foreground(false);
        super.onPause();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (stage != null
                && (level == TRIM_MEMORY_RUNNING_LOW
                        || level == TRIM_MEMORY_RUNNING_CRITICAL
                        || level >= TRIM_MEMORY_UI_HIDDEN)) postRunnable(stage::trimMemory);
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }
}

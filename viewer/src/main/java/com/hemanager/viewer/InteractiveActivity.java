package com.hemanager.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.*;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;
import com.badlogic.gdx.graphics.GL20;
import com.hemanager.motion.HintLayer;
import com.hemanager.motion.Library;

import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.*;

public final class InteractiveActivity extends AndroidApplication implements SensorEventListener {
    private record Request(Library client, int game, JSONObject item) {}

    private static Request pending;

    static void open(Activity activity, Library library, int game, JSONObject item) {
        pending = new Request(library, game, item);
        activity.startActivity(new Intent(activity, InteractiveActivity.class));
    }

    final ExecutorService worker = Executors.newSingleThreadExecutor();
    Library client;
    JSONObject item;
    SceneAudio audio;
    private int game;
    private volatile Playback scene;
    private Future<?> loading;
    volatile boolean hints, paused;
    boolean captions;
    private boolean muted, fullscreen = true, visible = true, failed, foreground;
    private View canvas;
    private FrameLayout frame;
    private HintLayer dots;
    TextView caption;
    private TextView status, resume, pose, mute, hint;
    private LinearLayout toolbar, header, messages;
    private ProgressBar progress;
    private final Runnable hide =
            () -> {
                if (fullscreen && !pinned()) controls(false);
            };
    private SensorManager manager;
    private Sensor rotation, acceleration;
    private volatile boolean gyro;
    private volatile float[] motion = new float[6];
    private float[] reference;
    private float shake;
    private final int mint = 0xff82e6cc, ink = 0xffeef4fd;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Request request = pending;
        pending = null;
        if (request == null) {
            initialize(new ApplicationAdapter() {});
            finish();
            return;
        }
        client = request.client;
        item = request.item;
        game = request.game;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        var prefs = client.history();
        hints = prefs.getBoolean("hints", true);
        muted = prefs.getBoolean("interactive-muted", false);
        captions = prefs.getBoolean("captions", true);
        manager = (SensorManager) getSystemService(SENSOR_SERVICE);
        rotation = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if (rotation == null) rotation = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        acceleration = manager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
        AndroidApplicationConfiguration cfg = new AndroidApplicationConfiguration();
        cfg.useAccelerometer = false;
        cfg.useCompass = false;
        cfg.disableAudio = true;
        cfg.r = cfg.g = cfg.b = 8;
        cfg.useImmersiveMode = true;
        canvas = initializeForView(new Renderer(), cfg);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(0xff0b111b);
        frame.addView(canvas);
        dots = new HintLayer(this);
        frame.addView(dots);
        canvas.setOnTouchListener(this::input);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setGravity(Gravity.CENTER);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setVisibility(View.GONE);
        messages.addView(progress, dp(180), dp(12));
        caption = text("", 16);
        caption.setVisibility(View.GONE);
        caption.setMaxLines(4);
        caption.setBackground(panel());
        messages.addView(caption);
        frame.addView(messages, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        status = text("", 16);
        status.setBackground(panel());
        frame.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        resume = text("继续", 17);
        resume.setTextColor(mint);
        resume.setBackground(panel());
        resume.setOnClickListener(v -> pause(false));
        resume.setVisibility(View.GONE);
        frame.addView(resume, new FrameLayout.LayoutParams(-2, dp(52), Gravity.CENTER));
        audio = new SceneAudio(this);
        bars();
        setContentView(frame);
        start();
    }

    private GradientDrawable panel() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xe5101b29);
        bg.setCornerRadius(dp(16));
        return bg;
    }

    private TextView text(String name, int size) {
        TextView label = new TextView(this);
        label.setText(name);
        label.setTextColor(ink);
        label.setTextSize(size);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(12), dp(6), dp(12), dp(6));
        return label;
    }

    private TextView button(LinearLayout bar, String name, Runnable action) {
        TextView b = text(name, 15);
        b.setMinWidth(dp(48));
        b.setSingleLine();
        b.setOnClickListener(
                v -> {
                    action.run();
                    schedule();
                });
        bar.addView(b, -2, dp(50));
        return b;
    }

    private void spacer(LinearLayout bar) {
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    private void bars() {
        if (header != null) {
            frame.removeView(header);
            frame.removeView(toolbar);
        }
        header = new LinearLayout(this);
        toolbar = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(0xff0b111b);
        toolbar.setBackgroundColor(fullscreen ? 0xd9111c29 : 0xff182435);
        for (LinearLayout bar : new LinearLayout[] {header, toolbar})
            bar.setPadding(dp(8), dp(3), dp(8), dp(3));
        LinearLayout top = fullscreen ? toolbar : header;
        button(top, "‹ 图鉴", this::finish).setTextColor(mint);
        if (!fullscreen) {
            TextView title = text(item.optString("name"), 17);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        } else spacer(toolbar);
        hint =
                button(
                        toolbar,
                        "提示点",
                        () -> {
                            hints = !hints;
                            client.history().edit().putBoolean("hints", hints).apply();
                            updateButtons();
                        });
        if (!fullscreen) spacer(toolbar);
        pose =
                button(
                        toolbar,
                        "姿势与道具",
                        () ->
                                postRunnable(
                                        () -> {
                                            if (scene instanceof Guest g && g.ready) g.options();
                                        }));
        pose.setContentDescription("姿势与道具");
        if (!fullscreen) spacer(toolbar);
        mute =
                button(
                        top,
                        "静音",
                        () -> {
                            muted = !muted;
                            client.history().edit().putBoolean("interactive-muted", muted).apply();
                            audio.mute(muted);
                            updateButtons();
                        });
        button(top, "•••", this::menu).setContentDescription("播放选项");
        if (fullscreen) spacer(toolbar);
        button(toolbar, fullscreen ? "竖屏" : "全屏", this::rotate).setTextColor(mint);
        frame.addView(header, new FrameLayout.LayoutParams(-1, dp(56), Gravity.TOP));
        frame.addView(toolbar, new FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM));
        int margin = fullscreen ? 0 : dp(56);
        for (View view : new View[] {canvas, dots}) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1);
            lp.topMargin = lp.bottomMargin = margin;
            view.setLayoutParams(lp);
        }
        updateButtons();
        controls(!fullscreen || pinned());
    }

    private void updateButtons() {
        boolean ready = scene != null && scene.ready;
        pose.setVisibility(game == 2 && ready ? View.VISIBLE : View.GONE);
        hint.setVisibility(game != 0 && ready ? View.VISIBLE : View.GONE);
        hint.setTextColor(hints ? mint : ink);
        hint.setSelected(hints);
        dots.setVisibility(hints && !paused ? View.VISIBLE : View.INVISIBLE);
        mute.setVisibility(ready && scene.hasVoice ? View.VISIBLE : View.GONE);
        mute.setText(muted ? "取消静音" : "静音");
    }

    private boolean pinned() {
        return failed
                || scene == null
                || !scene.ready
                || ((AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE))
                        .isTouchExplorationEnabled();
    }

    private void controls(boolean show) {
        visible = show || !fullscreen;
        header.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        toolbar.setVisibility(visible ? View.VISIBLE : View.GONE);
        var lp = (FrameLayout.LayoutParams) messages.getLayoutParams();
        lp.bottomMargin = dp(visible ? 68 : 12);
        messages.setLayoutParams(lp);
        schedule();
    }

    private void schedule() {
        frame.removeCallbacks(hide);
        if (fullscreen && visible && !paused && !pinned()) frame.postDelayed(hide, 5000);
    }

    private void toggle() {
        runOnUiThread(
                () -> {
                    if (fullscreen && !pinned()) controls(!visible);
                });
    }

    private void rotate() {
        fullscreen = !fullscreen;
        clearInput();
        reference = null;
        setRequestedOrientation(
                fullscreen
                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        bars();
    }

    private void pause(boolean stop) {
        paused = stop;
        clearInput();
        updateSensors();
        audio.pause(paused || !foreground);
        resume.setVisibility(stop ? View.VISIBLE : View.GONE);
        updateButtons();
        schedule();
    }

    void choices(List<String> labels, List<Runnable> actions) {
        runOnUiThread(
                () -> {
                    if (!isFinishing() && !isDestroyed())
                        new AlertDialog.Builder(this)
                                .setTitle("姿势与道具")
                                .setItems(
                                        labels.toArray(new String[0]),
                                        (d, i) -> postRunnable(actions.get(i)))
                                .setOnDismissListener(d -> schedule())
                                .show();
                });
    }

    private void menu() {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (scene != null && scene.ready) {
            if (game != 0) {
                labels.add(paused ? "继续" : "暂停");
                actions.add(() -> pause(!paused));
            }
            labels.add("重置视角");
            actions.add(() -> postRunnable(() -> scene.reset()));
            if (game == 2 && scene.hasVoice)
                for (String language : new String[] {"ja-JP", "ko-KR"}) {
                    labels.add(
                            (language.equals(audio.language) ? "✓  " : "")
                                    + (language.equals("ja-JP") ? "日语优先" : "韩语优先"));
                    actions.add(
                            () -> {
                                if (language.equals(audio.language)) return;
                                audio.stop();
                                audio.language = language;
                                client.language(language);
                                postRunnable(() -> ((Guest) scene).warm());
                                worker.submit(
                                        () -> {
                                            try {
                                                client.syncViewer();
                                            } catch (Exception ignored) {
                                            }
                                        });
                            });
                }
            if (scene.hasText) {
                labels.add(captions ? "隐藏字幕" : "显示字幕");
                actions.add(
                        () -> {
                            captions = !captions;
                            client.history().edit().putBoolean("captions", captions).apply();
                            audio.captions();
                        });
            }
            if (scene.hasSensor && rotation != null) {
                labels.add((gyro ? "关闭" : "开启") + (game == 1 ? "倾斜设备互动" : "倾斜与摇动互动"));
                actions.add(
                        () -> {
                            gyro = !gyro;
                            updateSensors();
                        });
            }
        }
        labels.add(failed ? "重新加载" : "重新开始");
        actions.add(this::start);
        labels.add("用网页打开");
        actions.add(() -> Games.web(this, client, game));
        new AlertDialog.Builder(this)
                .setTitle("播放选项")
                .setItems(labels.toArray(new String[0]), (d, i) -> actions.get(i).run())
                .setOnDismissListener(d -> schedule())
                .show();
    }

    void notice(String text) {
        runOnUiThread(() -> Toast.makeText(this, text, Toast.LENGTH_SHORT).show());
    }

    void haptic() {
        runOnUiThread(() -> frame.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY));
    }

    void showLoading(Playback current, int percent) {
        runOnUiThread(
                () -> {
                    if (scene != current
                            || current.ready
                            || failed
                            || isFinishing()
                            || isDestroyed()) return;
                    String title = game == 0 ? "正在载入立绘" : "正在载入互动场景";
                    status.setText(title + " · " + percent + "%");
                });
    }

    private void start() {
        if (loading != null) loading.cancel(true);
        Playback old = scene;
        if (old != null) postRunnable(old::dispose);
        gyro = failed = paused = false;
        updateSensors();
        if (old != null) {
            audio.close();
            audio = new SceneAudio(this);
        }
        Playback next =
                game == 1 ? new Live(this) : game == 2 ? new Guest(this) : new Playback.Still(this);
        scene = next;
        status.setVisibility(View.VISIBLE);
        showLoading(next, 0);
        status.setOnClickListener(null);
        resume.setVisibility(View.GONE);
        progress.setVisibility(View.GONE);
        dots.show(Collections.emptyList());
        updateButtons();
        controls(true);
        loading =
                worker.submit(
                        () -> {
                            try {
                                next.prepare();
                                postRunnable(
                                        () -> {
                                            if (scene != next || isFinishing()) return;
                                            try {
                                                next.viewport();
                                                next.install();
                                                next.ready = true;
                                                client.watched(next.key, game == 0 ? next.key : "");
                                                runOnUiThread(
                                                        () -> {
                                                            if (scene != next || isFinishing())
                                                                return;
                                                            status.setVisibility(View.GONE);
                                                            updateButtons();
                                                            controls(true);
                                                        });
                                                worker.submit(
                                                        () -> {
                                                            try {
                                                                client.syncViewer();
                                                            } catch (Exception ignored) {
                                                            }
                                                        });
                                            } catch (Exception
                                                    | LinkageError
                                                    | OutOfMemoryError e) {
                                                failure(next, e);
                                            }
                                        });
                            } catch (Exception | LinkageError | OutOfMemoryError e) {
                                failure(next, e);
                            }
                        });
    }

    private void failure(Playback current, Throwable error) {
        current.ready = false;
        if (getPackageName().endsWith(".qa")) android.util.Log.e("HEStage", "Stage", error);
        runOnUiThread(
                () -> {
                    if (scene != current || isFinishing() || isDestroyed()) return;
                    failed = true;
                    audio.stop();
                    updateButtons();
                    controls(true);
                    status.setText(client.expired() ? "登录已过期，请返回图鉴" : "场景加载失败 · 点此重试");
                    status.setVisibility(View.VISIBLE);
                    status.setOnClickListener(
                            v -> {
                                if (client.expired()) finish();
                                else start();
                            });
                });
    }

    private final class Renderer extends ApplicationAdapter {
        float timer;

        public void render() {
            Gdx.gl.glClearColor(.043f, .067f, .106f, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            Playback p = scene;
            if (p == null || !p.ready) return;
            try {
                p.viewport();
                float dt = paused ? 0 : Math.min(.1f, Gdx.graphics.getDeltaTime());
                if (p.hasSensor && dt > 0) p.sensor(gyro, motion, dt);
                timer += dt;
                boolean report = timer >= .035f || (dt > 0 && hints && p.tracking());
                if (report) timer = 0;
                p.render(dt, report);
            } catch (Exception | LinkageError | OutOfMemoryError e) {
                failure(p, e);
            }
        }

        public void pause() {
            if (scene != null) scene.cancel();
        }

        public void dispose() {
            if (scene != null) scene.dispose();
        }
    }

    private String reportedClip;

    void markers(List<Playback.Dot> list, String clip, String label) {
        runOnUiThread(
                () -> {
                    if (isFinishing()) return;
                    dots.show(list);
                    if (!label.isEmpty() && !label.contentEquals(pose.getText()))
                        pose.setText(label);
                    if (getPackageName().endsWith(".qa") && !clip.equals(reportedClip)) {
                        reportedClip = clip;
                        StringBuilder report = new StringBuilder("stage ").append(clip);
                        for (var d : list)
                            report.append(" ")
                                    .append(d.type)
                                    .append("@")
                                    .append(dp(Math.round(d.x)))
                                    .append(",")
                                    .append(dp(Math.round(d.y)));
                        canvas.setContentDescription(report.toString());
                        android.util.Log.d("HEStage", report.toString());
                    }
                });
    }

    void gauge(float value) {
        runOnUiThread(
                () -> {
                    progress.setVisibility(value < 0 ? View.GONE : View.VISIBLE);
                    if (value >= 0) progress.setProgress(Math.round(1000 * value));
                });
    }

    private boolean multiple, moved, claimed;
    private float x0, y0, midX, midY, separation, travel, tapX, tapY;
    private long began, lastBlank;

    private void clearInput() {
        multiple = true;
        reference = null;
        postRunnable(
                () -> {
                    if (scene != null) scene.cancel();
                    lastBlank = 0;
                });
    }

    private boolean input(View v, MotionEvent event) {
        Playback p = scene;
        if (p == null || !p.ready) return true;
        float density = p.density;
        int action = event.getActionMasked();
        long time = event.getEventTime();
        float x = event.getX() / density, y = event.getY() / density;
        if (action == MotionEvent.ACTION_CANCEL) {
            clearInput();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            multiple = false;
            moved = false;
            x0 = x;
            y0 = y;
            travel = 0;
            began = time;
        }
        if (event.getPointerCount() >= 2) {
            float b = event.getX(1) / density, c = event.getY(1) / density;
            float cx = (x + b) / 2, cy = (y + c) / 2, d = (float) Math.hypot(b - x, c - y);
            if (!multiple) {
                clearInput();
                midX = cx;
                midY = cy;
                separation = d;
                x0 = cx;
                y0 = cy;
                travel = d;
            }
            if (event.getPointerCount() > 2
                    || Math.hypot(cx - x0, cy - y0) > 6
                    || Math.abs(d - travel) > 7) moved = true;
            if (action == MotionEvent.ACTION_MOVE && moved) {
                float oldX = midX,
                        oldY = midY,
                        factor = separation < 6 ? 1 : Math.max(.7f, Math.min(1.4f, d / separation));
                postRunnable(
                        () -> {
                            if (scene == p && p.ready) p.camera(oldX, oldY, cx, cy, factor);
                        });
                midX = cx;
                midY = cy;
                separation = d;
            }
            return true;
        }
        if (multiple) {
            if (action == MotionEvent.ACTION_UP) {
                if (!moved && time - began < 320) toggle();
                if (p instanceof Playback.Still still) postRunnable(still::save);
            }
            return true;
        }
        // Android recycles the event before the GL runnable executes. Preserve
        // samples for one-shot targets that could be crossed within a frame.
        int history = event.getHistorySize();
        float[] path = p instanceof Guest && history > 0 ? new float[3 * history] : null;
        for (int i = 0; i < history; i++) {
            float hx = event.getHistoricalX(i) / density, hy = event.getHistoricalY(i) / density;
            travel = Math.max(travel, (float) Math.hypot(hx - x0, hy - y0));
            if (path != null) {
                path[3 * i] = hx;
                path[3 * i + 1] = hy;
                path[3 * i + 2] = travel;
            }
        }
        travel = Math.max(travel, (float) Math.hypot(x - x0, y - y0));
        float distance = travel;
        int phase =
                action == MotionEvent.ACTION_DOWN ? 0 : action == MotionEvent.ACTION_MOVE ? 1 : 2;
        postRunnable(
                () -> {
                    if (scene != p || !p.ready) return;
                    try {
                        if (phase == 0) claimed = false;
                        if (!paused) {
                            if (path != null && p instanceof Guest guest) {
                                for (int i = 0; i < path.length && guest.needsPath(); i += 3)
                                    claimed |= guest.touch(1, path[i], path[i + 1], path[i + 2]);
                            }
                            claimed |= p.touch(phase, x, y, distance);
                        }
                        if (claimed || distance > 7) lastBlank = 0;
                        else if (phase == 2) {
                            if (time - lastBlank <= 350 && Math.hypot(x - tapX, y - tapY) <= 42) {
                                lastBlank = 0;
                                toggle();
                            } else {
                                lastBlank = time;
                                tapX = x;
                                tapY = y;
                            }
                        }
                    } catch (RuntimeException error) {
                        failure(p, error);
                    }
                });
        return true;
    }

    private void updateSensors() {
        manager.unregisterListener(this);
        reference = null;
        motion = new float[6];
        shake = 0;
        if (gyro && foreground && !paused && rotation != null) {
            manager.registerListener(this, rotation, SensorManager.SENSOR_DELAY_GAME);
            if (acceleration != null)
                manager.registerListener(this, acceleration, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {}

    @Override
    public void onSensorChanged(SensorEvent event) {
        float[] v = event.values;
        if (event.sensor == acceleration) {
            shake =
                    (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
                            / SensorManager.GRAVITY_EARTH;
            return;
        }
        float[] q = new float[4];
        SensorManager.getQuaternionFromVector(q, v);
        if (reference == null) {
            reference = q;
            return;
        }
        float[] r = reference;
        float w = q[0] * r[0] + q[1] * r[1] + q[2] * r[2] + q[3] * r[3];
        float x = q[1] * r[0] - q[0] * r[1] - q[2] * r[3] + q[3] * r[2];
        float y = q[2] * r[0] - q[0] * r[2] - q[3] * r[1] + q[1] * r[3];
        float z = q[3] * r[0] - q[0] * r[3] - q[1] * r[2] + q[2] * r[1];
        float a = x;
        switch (getWindowManager().getDefaultDisplay().getRotation()) {
            case Surface.ROTATION_90 -> {
                x = -y;
                y = a;
            }
            case Surface.ROTATION_180 -> {
                x = -x;
                y = -y;
            }
            case Surface.ROTATION_270 -> {
                x = y;
                y = -a;
            }
        }
        float pitch =
                (float) Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, 2 * (w * x - y * z)))));
        float yaw =
                (float) Math.toDegrees(Math.atan2(2 * (w * y + x * z), 1 - 2 * (x * x + y * y)));
        motion = new float[] {x, y, z, -yaw, pitch, shake};
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (audio != null) {
            audio.pause(paused);
            updateSensors();
            schedule();
        }
    }

    @Override
    protected void onPause() {
        foreground = false;
        if (audio != null) {
            audio.pause(true);
            updateSensors();
            frame.removeCallbacks(hide);
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        if (audio != null) audio.close();
        super.onDestroy();
    }
}

package com.hemanager.motion;

import android.os.SystemClock;
import android.util.Log;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Vector3;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;

final class MotionStage extends ApplicationAdapter {
    private final MotionActivity owner;
    private final RigLoader loader;
    private final ExecutorService io;
    private final Library library;
    private final String initial, mode;
    private final long start;
    private PolygonSpriteBatch batch;
    private ShapeRenderer shapes;
    private Backdrop backdrop;

    void background(String key) {
        if (backdrop != null && !disposed) backdrop.select(key);
    }

    private Rig current, cut, target, lens;
    private PhoneLens phone;
    private float sceneTime;
    private String requested;
    private int samples;
    private boolean autoLens;
    private TouchPlan plan;
    private AudioTimeline audioTimeline;
    private final Vector3 point = new Vector3();

    enum Interaction {
        PLAY,
        WATCH,
        CAMERA
    }

    Interaction interaction = Interaction.PLAY;
    volatile boolean hints;
    private long hintFrame;
    boolean paused;
    private boolean remember;

    void setInteraction(Interaction value) {
        cancelTouch();
        interaction = value;
        owner.trace("interaction=" + value);
    }

    private void saveCamera() {
        if (!remember || current == null) return;
        library.history()
                .edit()
                .putString("camera." + current.scene.id, current.view.encode(current.frame))
                .apply();
    }

    void rememberCamera(boolean value) {
        remember = value;
        saveCamera();
    }

    void framing(Framing.Mode value) {
        if (current == null || loading) return;
        cancelTouch();
        current.view.reset();
        current.view.mode = value;
        fit(current);
        saveCamera();
        owner.trace("framing=" + value);
    }

    float speed = 1;
    private boolean waitingBody, prepared;
    private float bodyWait;
    private boolean loading, ready, disposed;
    private float cutTime, cutLength, handoff;
    private long statsAt, updates, draws, frames, flushes;
    private JSONObject change;

    MotionStage(
            MotionActivity owner,
            Library library,
            ExecutorService io,
            String initial,
            String mode,
            long start) {
        this.owner = owner;
        hints = mode.equals("play") && library.history().getBoolean("hints", true);
        this.library = library;
        this.io = io;
        this.loader = new RigLoader(owner, library, io);
        this.initial = initial;
        this.mode = mode;
        this.start = start;
        remember = mode.equals("play") && library.history().getBoolean("rememberCamera", true);
    }

    @Override
    public void create() {
        batch = new PolygonSpriteBatch(8192);
        shapes = new ShapeRenderer();
        load(initial, null);
        if (mode.equals("play")) {
            backdrop = new Backdrop(owner, library, io);
            background(library.history().getString("background", "street"));
        }
        Gdx.input.setInputProcessor(input);
    }

    private final Controls input = new Controls();

    private final class Controls extends InputAdapter {
        private final float[] xs = new float[2], ys = new float[2];
        private int mask;
        private float startX, startY;
        private boolean consumed, moving, pinched, pending;
        private long pressedAt, lastTap;
        private float tapX, tapY;
        private boolean twoTap;

        // Wait briefly for the second pointer before picking up a prop, interrupting
        // an intro or starting a drag. A quick tap is committed on release.
        void beginSingle(boolean force) {
            if (!pending || mask != 1 || pinched) return;
            if (!force && System.nanoTime() - pressedAt < 85000000L) return;
            pending = false;
            current.camera.unproject(point.set(startX, startY, 0));
            consumed =
                    plan.down(point.x, point.y, Math.round(startX), Math.round(startY), pressedAt);
        }

        private float sx(int x) {
            return x * Gdx.graphics.getWidth() / (float) Math.max(1, owner.viewWidth());
        }

        private float sy(int y) {
            return y * Gdx.graphics.getHeight() / (float) Math.max(1, owner.viewHeight());
        }

        void clear() {
            mask = 0;
            lastTap = 0;
            pending = false;
            if (plan != null) plan.cancel();
        }

        @Override
        public boolean touchDown(int x, int y, int p, int button) {
            if (p > 1 || plan == null || loading || plan.hasPanel()) return false;
            if (mask == 0 && p != 0) return false;
            xs[p] = sx(x);
            ys[p] = sy(y);
            mask |= 1 << p;
            if (mask == 3) {
                pending = false;
                plan.cancel();
                pinched = true;
                twoTap = !moving && System.nanoTime() - pressedAt < 220_000_000L;
                lastTap = 0;
            } else {
                startX = xs[p];
                startY = ys[p];
                moving = pinched = false;
                consumed = false;
                pressedAt = System.nanoTime();
                pending = !paused && interaction == Interaction.PLAY && !owner.revealArea(y);
            }
            return true;
        }

        @Override
        public boolean touchDragged(int x, int y, int p) {
            if (p > 1 || (mask & (1 << p)) == 0) return false;
            float ox = xs[p], oy = ys[p], nx = xs[p] = sx(x), ny = ys[p] = sy(y);
            int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
            float unit = current.camera.viewportWidth / w;
            if (mask == 3) {
                if (Math.hypot(nx - ox, ny - oy) > sx(owner.touchSlop()) * .5f) twoTap = false;
                if (interaction == Interaction.WATCH) return true;
                float tx = xs[1 - p], ty = ys[1 - p];
                float distance = (float) Math.hypot(tx - ox, ty - oy);
                float scale =
                        distance < 8
                                ? 1
                                : Math.max(
                                        .75f,
                                        Math.min(
                                                1.33f,
                                                (float) Math.hypot(tx - nx, ty - ny) / distance));
                current.view.move(
                        (ox + tx - w) / 2,
                        (oy + ty - h) / 2,
                        (nx + tx - w) / 2,
                        (ny + ty - h) / 2,
                        scale,
                        unit);
                fit(current);
            } else if (!pinched) {
                moving |= Math.hypot(nx - startX, ny - startY) > sx(owner.touchSlop());
                beginSingle(moving);
                if (consumed) plan.move(Math.round(nx), Math.round(ny));
                else if (moving && interaction == Interaction.CAMERA && owner.singleCamera()) {
                    current.view.move(
                            ox - w * .5f, oy - h * .5f, nx - w * .5f, ny - h * .5f, 1, unit);
                    fit(current);
                }
            }
            return true;
        }

        @Override
        public boolean touchCancelled(int x, int y, int p, int button) {
            clear();
            return true;
        }

        @Override
        public boolean touchUp(int x, int y, int p, int button) {
            if (p == 0) beginSingle(true);
            if (!touchDragged(x, y, p)) return false;
            mask &= ~(1 << p);
            if (!pinched) {
                if (consumed) {
                    plan.up(Math.round(sx(x)), Math.round(sy(y)));
                    lastTap = 0;
                } else if (!moving) {
                    long time = System.nanoTime();
                    if (owner.landscape()
                            && time - lastTap < 350_000_000L
                            && Math.hypot(x - tapX, y - tapY) < owner.touchSlop() * 5) {
                        owner.toggleTools();
                        lastTap = 0;
                    } else if (!paused && interaction == Interaction.PLAY && plan.fallback())
                        lastTap = 0;
                    else {
                        lastTap = time;
                        tapX = x;
                        tapY = y;
                    }
                }
            } else if (mask == 0
                    && twoTap
                    && System.nanoTime() - pressedAt < 350_000_000L
                    && owner.landscape()) owner.toggleTools();
            if (mask == 0 && (moving || pinched) && interaction != Interaction.WATCH) {
                saveCamera();
                owner.trace("camera zoom=" + current.view.zoom);
            }
            return true;
        }
    }

    void panelInput(int index) {
        if (plan != null && !paused && !loading) plan.press(index);
    }

    void resetCamera() {
        cancelTouch();
        if (current != null) {
            current.view.reset();
            fit(current);
            library.history().edit().remove("camera." + current.scene.id).apply();
            owner.trace("camera reset");
        }
    }

    private void fit(Rig rig) {
        rig.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
    }

    private void load(String id, JSONObject sw) {
        if (loading || disposed) return;
        if (current != null
                && !mode.equals("sweep")
                && (!Rules.member(current.scene.data.optJSONArray("scenes"), id)
                        || current.scene.id.equals(id))) return;
        cancelTouch();
        prepared = false;
        waitingBody = sw != null && plan != null && plan.busy();
        bodyWait = 0;
        loading = true;
        requested = id;
        String via = sw == null ? "" : sw.optString("via", "");
        cutLength = sw == null ? 0 : sw.optInt("ms", 1000) / 1000f;
        boolean withBridge = !via.isEmpty() && cutLength > 0;
        RigLoader.Step step = current == null ? RigLoader.Step.OUTFIT : RigLoader.Step.SWITCH;
        loader.request(
                id,
                withBridge ? RigLoader.Step.TARGET : step,
                next -> {
                    target = next;
                    fit(target);
                    change = sw;
                    if (!withBridge) {
                        prepared = true;
                        return;
                    }
                    loader.request(
                            via,
                            RigLoader.Step.BRIDGE,
                            bridge -> {
                                cut = bridge;
                                fit(cut);
                                prepared = true;

                                org.json.JSONArray list = current.scene.data.optJSONArray("scenes");
                                boolean returning = false;
                                for (int i = 0; list != null && i < list.length(); i++) {
                                    if (list.optString(i).equals(current.scene.id)) break;
                                    if (list.optString(i).equals(id)) {
                                        returning = true;
                                        break;
                                    }
                                }
                                cut.transition(returning);
                                cut.state.getCurrent(0).setTimeScale(0);
                                handoff = cutLength * cut.handoffFraction();
                                // Do not play a short fade to completion while the old body
                                // is still performing a longer action.
                                cutTime =
                                        waitingBody
                                                ? Math.min(
                                                        0,
                                                        handoff
                                                                - Math.min(
                                                                        12, plan.bodyRemaining()))
                                                : 0;
                            },
                            error -> {
                                Log.w("HEMotion", "Cut unavailable");
                                prepared = true;
                            });
                },
                this::failed);
    }

    private void failed(Exception e) {
        if (disposed) return;
        if (cut != null) cut.dispose();
        if (target != null) target.dispose();
        cut = target = null;
        loading = false;
        owner.progress("");
        if (library.expired() && mode.equals("play")) {
            owner.runOnUiThread(owner::finish);
            return;
        }
        Log.e("HEMotion", "Stage failed", e);
        if ("sweep".equals(mode)) {
            advanceSample(true);
            return;
        }
        owner.info("");
        if (mode.equals("play")) {
            String retry = requested;
            Rig previous = current;
            owner.runOnUiThread(
                    () -> {
                        if (owner.isFinishing() || owner.isDestroyed()) return;
                        new android.app.AlertDialog.Builder(owner)
                                .setTitle("暂时无法读取装束")
                                .setMessage("请检查网络连接或资源是否完整。")
                                .setPositiveButton(
                                        "重试",
                                        (d, n) ->
                                                owner.postRunnable(
                                                        () -> {
                                                            if (current == previous && !loading)
                                                                load(
                                                                        retry,
                                                                        plan == null
                                                                                ? null
                                                                                : plan
                                                                                        .prepareTransition(
                                                                                                retry));
                                                        }))
                                .setNegativeButton(
                                        previous == null ? "返回画廊" : "留在当前场景",
                                        (d, n) -> {
                                            if (previous == null) owner.finish();
                                        })
                                .setCancelable(previous != null)
                                .show();
                    });
        }
    }

    private void swap() {
        prepared = false;
        cancelTouch();
        if (current != null) {
            owner.clearVoice();
            loader.recycle(current);
        }
        if (lens != null) {
            lens.dispose();
            lens = null;
        }
        if (phone != null) {
            phone.dispose();
            phone = null;
        }
        autoLens = false;
        sceneTime = 0;
        current = target;
        owner.sceneId = current.scene.id;
        target = null;
        TouchPlan old = plan;
        plan = new TouchPlan(current, owner, this::load);
        audioTimeline = new AudioTimeline(current);
        owner.panel(null);
        if (mode.equals("play")) {
            String origin = owner.getIntent().getStringExtra("origin");
            if (change == null || !change.optBoolean("panel")) {
                library.watched(Library.valid(origin) ? origin : initial, current.scene.id);
            }
            Cover.capture(current, batch, library, io);
            if (remember)
                current.view.restore(
                        current.frame,
                        library.history().getString("camera." + current.scene.id, null));
        }
        owner.info("");
        plan.resume(old, change);
        owner.hintAvailable(plan.hasZones());
        fit(current);
        if (cut == null) loading = false;
        String overlay = plan.overlay();
        if (!overlay.isEmpty())
            loader.request(
                    overlay,
                    RigLoader.Step.LENS,
                    layer -> {
                        lens = layer;
                        phone = new PhoneLens(current, plan.lensSlots);
                        autoLens = mode.equals("lens");
                    },
                    e -> owner.info("无法加载透镜图层"));
        Log.i(
                "HEMotion",
                "scene "
                        + current.scene.id
                        + " zones="
                        + plan.visibleCount()
                        + " view="
                        + current.camera.viewportWidth
                        + "x"
                        + current.camera.viewportHeight
                        + " center="
                        + current.camera.position.x
                        + ","
                        + current.camera.position.y);
    }

    void voices() {
        if (current != null && !loading)
            owner.chooseVoice(current.scene.id, current.scene.data.optJSONArray("tracks"));
    }

    void menu(boolean scenes) {
        if (current == null || loading || plan.hasPanel()) return;
        Rig selected = current;
        java.util.List<String> ids = new java.util.ArrayList<>(),
                labels = new java.util.ArrayList<>();
        if (scenes) {
            org.json.JSONArray list = current.scene.data.optJSONArray("scenes");
            if (list == null) {
                owner.notice("这套装束只有一个场景");
                return;
            }
            for (int i = 0; i < list.length(); i++) {
                String id = list.optString(i);
                ids.add(id);
                labels.add(
                        (id.equals(current.scene.id) ? "✓  " : "")
                                + (id.equals(current.scene.data.optString("asmrScene"))
                                        ? "ASMR"
                                        : "场景 " + (i + 1)));
            }
        } else {
            for (com.esotericsoftware.spine.Animation a :
                    current.skeleton.getData().getAnimations()) {
                ids.add(a.getName());
                labels.add(a.getName());
            }
        }
        owner.runOnUiThread(
                () -> {
                    if (owner.isFinishing() || owner.isDestroyed()) return;
                    new android.app.AlertDialog.Builder(owner)
                            .setTitle(scenes ? "切换场景" : "预览动作")
                            .setItems(
                                    labels.toArray(new String[0]),
                                    (dialog, i) ->
                                            owner.postRunnable(
                                                    () -> {
                                                        if (current != selected || loading) return;
                                                        if (paused) {
                                                            owner.notice("请先恢复播放");
                                                            return;
                                                        }
                                                        if (scenes) {
                                                            if (!ids.get(i)
                                                                    .equals(current.scene.id))
                                                                load(
                                                                        ids.get(i),
                                                                        plan.prepareTransition(
                                                                                ids.get(i)));
                                                        } else plan.preview(ids.get(i));
                                                    }))
                            .show();
                });
    }

    void reset() {
        if (current == null || loading) return;
        cancelTouch();
        owner.panel(null);
        String savedView = current.view.encode(current.frame);
        current.rewind(false);
        current.view.restore(current.frame, savedView);
        fit(current);
        plan = new TouchPlan(current, owner, this::load);
        audioTimeline = new AudioTimeline(current);
        plan.overlay();
        owner.hintAvailable(plan.hasZones());
        owner.info("");
    }

    private void fit(Rig rig, int w, int h) {
        if (rig != null) rig.resize(w, h);
    }

    @Override
    public void resize(int w, int h) {
        if (w * h == 0) return;
        owner.trace("viewport=" + w + "x" + h);
        cancelTouch();
        fit(current, w, h);
        fit(target, w, h);
        fit(cut, w, h);
    }

    private void drawLens() {
        if (lens == null || phone == null || (!autoLens && !plan.lensActive())) return;
        int w = Gdx.graphics.getWidth(), h = Gdx.graphics.getHeight();
        int width = Math.round(plan.lensWidth * w / current.camera.viewportWidth);
        int height = Math.round(plan.lensHeight * h / current.camera.viewportHeight);
        int x = autoLens ? w / 2 : plan.lensX;
        int y = autoLens ? h / 2 : h - plan.lensY;
        lens.camera.setToOrtho(false, current.camera.viewportWidth, current.camera.viewportHeight);
        lens.camera.position.set(current.camera.position);
        lens.camera.update();
        lens.state.getCurrent(0).setTrackTime(current.state.getCurrent(0).getTrackTime());
        lens.update(0);
        phone.draw(batch, lens, x - width / 2, y - height / 2, width, height);
    }

    @Override
    public void render() {
        Gdx.gl.glClearColor(.039f, .047f, .067f, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        try {
            loader.pump();
        } catch (Exception e) {
            failed(e);
        }
        if (current == null && prepared) swap();
        if (current == null) return;
        float dt = paused ? 0 : Math.min(.1f, Gdx.graphics.getDeltaTime()) * speed;
        sceneTime += dt;
        if ((mode.equals("cycle") || mode.equals("sync") || mode.equals("async"))
                && !loading
                && sceneTime > 4) plan.nextScene();
        if (cut != null) {
            cutTime += dt;
            if (prepared && cutTime > handoff) cutTime = handoff;
            var entry = cut.state.getCurrent(0);
            entry.setTrackTime(entry.getAnimationEnd() * Math.max(0, cutTime) / cutLength);
        }
        if (prepared) {
            bodyWait += dt;
            if ((cut == null || cutTime >= handoff)
                    && (!waitingBody || !plan.busy() || bodyWait >= 12)) swap();
        }
        if (cut != null && cutTime >= cutLength && target == null) {
            loader.recycle(cut);
            cut = null;
            loading = false;
        }
        long begin = System.nanoTime();
        if (!mode.equals("freeze") && !paused) {
            input.beginSingle(false);
            if (mode.equals("script")) plan.replay();
            plan.tick(dt);
            audioTimeline.apply(current, owner.audioTime, begin, owner);
            current.update(dt);
            if (cut != null && cutTime >= 0) cut.update(dt);
        }
        long after = System.nanoTime();
        if (!mode.equals("update")) {
            if (backdrop != null)
                backdrop.draw(
                        batch, shapes, (float) Gdx.graphics.getWidth() / Gdx.graphics.getHeight());
            plan.props.hide();
            try {
                if (phone != null && lens != null && (autoLens || plan.lensActive()))
                    phone.drawMain(batch, current);
                else current.draw(batch);
            } finally {
                plan.props.restoreColors();
            }
            flushes += batch.renderCalls;
            drawLens();
            plan.props.draw(batch, shapes);
            if (cut != null && cutTime >= 0) cut.draw(batch);
            if (mode.equals("play") && (begin - hintFrame > 35_000_000L || paused)) {
                hintFrame = begin;
                owner.updateHints(hints && !loading && !paused && !plan.hasPanel() ? plan : null);
            }
        }
        long end = System.nanoTime();
        if (!ready) {
            ready = true;
            Log.i(
                    "HEMotion",
                    "ready native ms="
                            + (SystemClock.elapsedRealtime() - start)
                            + " "
                            + Gdx.graphics.getWidth()
                            + "x"
                            + Gdx.graphics.getHeight()
                            + " mode="
                            + mode);
            statsAt = end;
        }
        if ("sweep".equals(mode) && !loading && ++samples == 12) advanceSample(false);
        frames++;
        updates += after - begin;
        draws += end - after;
        if (end - statsAt >= 5000000000L) {
            Log.i(
                    "HEMotion",
                    "loop="
                            + (frames * 1000000000L / (end - statsAt))
                            + " updateUs="
                            + updates / frames / 1000
                            + " submitUs="
                            + draws / frames / 1000
                            + " draws="
                            + flushes / frames);
            Log.i(
                    "HEMotion",
                    "resident active="
                            + current.textureBytes()
                            + " inactive="
                            + loader.retainedBytes()
                            + " target="
                            + (target == null ? 0 : target.textureBytes())
                            + " cut="
                            + (cut == null ? 0 : cut.textureBytes())
                            + " lens="
                            + (lens == null ? 0 : lens.textureBytes()));
            owner.stats(
                    frames * 1000000000L / (end - statsAt),
                    draws / frames / 1000,
                    flushes / frames);
            frames = updates = draws = flushes = 0;
            statsAt = end;
        }
    }

    private void advanceSample(boolean failure) {
        String next = owner.sample(requested, failure, current, batch);
        if (next == null) return;
        if (current != null) current.dispose();
        if (phone != null) phone.dispose();
        if (lens != null) lens.dispose();
        current = lens = null;
        plan = null;
        audioTimeline = null;
        phone = null;
        samples = 0;
        load(next, null);
    }

    void trimMemory() {
        if (!disposed) loader.trim();
    }

    void cancelTouch() {
        input.clear();
    }

    @Override
    public void pause() {
        cancelTouch();
        loader.trim();
    }

    @Override
    public void dispose() {
        disposed = true;
        loader.dispose();
        if (phone != null) phone.dispose();
        if (lens != null) lens.dispose();
        if (current != null) current.dispose();
        if (target != null) target.dispose();
        if (cut != null) cut.dispose();
        if (backdrop != null) backdrop.dispose();
        batch.dispose();
        shapes.dispose();
    }
}

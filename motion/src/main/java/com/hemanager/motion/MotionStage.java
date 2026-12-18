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
    private final String initial, mode;
    private final long start;
    private PolygonSpriteBatch batch;
    private ShapeRenderer shapes;
    private Rig current, cut, target, lens;
    private PhoneLens phone;
    private float sceneTime;
    private boolean autoLens;
    private TouchPlan plan;
    private final Vector3 point = new Vector3();
    boolean hints, paused;
    private boolean loading, ready, disposed;
    private float cutTime, cutLength;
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
        this.loader = new RigLoader(owner, library, io);
        this.initial = initial;
        this.mode = mode;
        this.start = start;
    }

    @Override
    public void create() {
        batch = new PolygonSpriteBatch(8192);
        shapes = new ShapeRenderer();
        load(initial, null);
        Gdx.input.setInputProcessor(
                new InputAdapter() {
                    private boolean active(int pointer) {
                        return plan != null && !loading && pointer == 0 && !paused;
                    }

                    private void project(int x, int y) {
                        current.camera.unproject(point.set(x, y, 0));
                    }

                    @Override
                    public boolean touchDown(int x, int y, int p, int button) {
                        if (!active(p)) return false;
                        project(x, y);
                        plan.down(point.x, point.y, x, y);
                        return true;
                    }

                    @Override
                    public boolean touchDragged(int x, int y, int p) {
                        if (!active(p)) return false;
                        plan.move(x, y);
                        return true;
                    }

                    @Override
                    public boolean touchCancelled(int x, int y, int p, int button) {
                        if (plan != null && p == 0) plan.cancel();
                        return true;
                    }

                    @Override
                    public boolean touchUp(int x, int y, int p, int button) {
                        if (!active(p)) return false;
                        plan.up(x, y);
                        return true;
                    }
                });
    }

    private void fit(Rig rig) {
        rig.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
    }

    private void load(String id, JSONObject sw) {
        if (loading || disposed) return;
        if (plan != null) plan.cancel();
        loading = true;
        loader.request(
                id,
                false,
                next -> {
                    target = next;
                    fit(target);
                    change = sw;
                    String via = sw == null ? "" : sw.optString("via", "");
                    cutLength = sw == null ? 0 : sw.optInt("ms", 1000) / 1000f;
                    if (via.isEmpty() || cutLength <= 0) {
                        swap();
                        return;
                    }
                    loader.request(
                            via,
                            true,
                            bridge -> {
                                cut = bridge;
                                fit(cut);
                                cutTime = 0;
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
                                float duration = cut.state.getCurrent(0).getAnimationEnd();
                                cut.state.getCurrent(0).setTimeScale(duration / cutLength);
                            },
                            error -> {
                                Log.w("HEMotion", "Cut unavailable");
                                swap();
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
        Log.e("HEMotion", "Stage failed", e);
        owner.info("读取装束失败 · " + e.getClass().getSimpleName() + " · 返回后重试");
    }

    private void swap() {
        if (current != null) loader.recycle(current);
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
        target = null;
        TouchPlan old = plan;
        plan = new TouchPlan(current, owner, this::load);
        plan.resume(old, change);
        if (cut == null) loading = false;
        String overlay = plan.overlay();
        if (!overlay.isEmpty())
            loader.request(
                    overlay,
                    false,
                    layer -> {
                        lens = layer;
                        phone = new PhoneLens(current, plan.lensSlots);
                        autoLens = mode.equals("lens");
                    },
                    e -> owner.info("无法加载透镜图层"));
        owner.info("");
        Log.i("HEMotion", "scene " + current.scene.id);
    }

    void menu(boolean scenes) {
        if (current == null || loading) return;
        Rig selected = current;
        java.util.List<String> ids = new java.util.ArrayList<>(),
                labels = new java.util.ArrayList<>();
        if (scenes) {
            org.json.JSONArray list = current.scene.data.optJSONArray("scenes");
            if (list == null) {
                owner.info("这套装束只有一个场景");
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
                                                        if (scenes) {
                                                            if (!ids.get(i)
                                                                    .equals(current.scene.id))
                                                                load(
                                                                        ids.get(i),
                                                                        plan.transition(
                                                                                ids.get(i)));
                                                        } else plan.preview(ids.get(i));
                                                    }))
                            .show();
                });
    }

    void reset() {
        if (current == null || loading) return;
        current.rewind(false);
        plan = new TouchPlan(current, owner, this::load);
        plan.overlay();
        owner.info("");
    }

    private void fit(Rig rig, int w, int h) {
        if (rig != null) rig.resize(w, h);
    }

    @Override
    public void resize(int w, int h) {
        if (w * h == 0) return;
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
        if (current == null) return;
        float dt = paused ? 0 : Math.min(.1f, Gdx.graphics.getDeltaTime());
        sceneTime += dt;
        if ((mode.equals("cycle") || mode.equals("sync") || mode.equals("async"))
                && !loading
                && sceneTime > 4) plan.nextScene();
        if (cut != null) {
            cutTime += dt;
            if (target != null && cutTime >= cutLength * .5f) swap();
            if (cutTime >= cutLength) {
                loader.recycle(cut);
                cut = null;
                loading = false;
            }
        }
        long begin = System.nanoTime();
        if (!mode.equals("freeze") && !paused) {
            if (mode.equals("script")) plan.replay();
            plan.tick(dt);
            current.update(dt);
            if (cut != null) cut.update(dt);
        }
        long after = System.nanoTime();
        if (!mode.equals("update")) {
            if (phone != null && (autoLens || plan.lensActive())) phone.drawMain(batch, current);
            else current.draw(batch);
            flushes += batch.renderCalls;
            drawLens();
            if (cut != null) cut.draw(batch);
            if (hints && !loading) plan.draw(shapes);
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
            frames = updates = draws = flushes = 0;
            statsAt = end;
        }
    }

    void cancelTouch() {
        if (plan != null) plan.cancel();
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
        batch.dispose();
        shapes.dispose();
    }
}

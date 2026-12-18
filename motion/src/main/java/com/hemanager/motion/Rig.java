package com.hemanager.motion;

import android.os.SystemClock;
import android.util.Log;

import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.JsonValue;
import com.esotericsoftware.spine.*;
import com.esotericsoftware.spine.attachments.*;

import org.json.JSONObject;

import java.util.Locale;

final class Rig {
    final Library.Scene scene;
    final Skeleton skeleton;
    final AnimationState state;
    final SkeletonRenderer renderer = new SkeletonRenderer();
    final OrthographicCamera camera = new OrthographicCamera();
    private final TextureAtlas atlas;
    Framing.Box frame;
    final Framing view = new Framing();
    final String idle;

    Rig(Library.Scene scene, TextureAtlas atlas, JsonValue json, boolean cut) throws Exception {
        this.scene = scene;
        long start = SystemClock.elapsedRealtime();
        this.atlas = atlas;
        try {
            renderer.setPremultipliedAlpha(scene.pma);
            SkeletonData data = new SkeletonJson(atlas).readSkeletonData(json);
            if (data.getAnimations().size == 0) throw new IllegalArgumentException("缺少动画");
            skeleton = new Skeleton(data);
            state = new AnimationState(new AnimationStateData(data));
            JSONObject ui = scene.data.optJSONObject("ui");
            if (ui != null && ui.optDouble("scale", 1) < 0) skeleton.setScaleX(-1);
            String first = data.getAnimations().first().getName();
            for (Animation anim : data.getAnimations()) {
                String n = anim.getName().toLowerCase(Locale.ROOT);
                if (n.equals("idle")
                        || n.equals("idle1")
                        || n.startsWith("idle") && !first.startsWith("idle"))
                    first = anim.getName();
                if (n.equals("idle")) break;
            }
            idle = first;
            state.setAnimation(0, cut ? data.getAnimations().first().getName() : idle, !cut);
            update(0);
            bounds(ui, cut);
            Log.i(
                    "HEMotion",
                    "rig setupMs="
                            + (SystemClock.elapsedRealtime() - start)
                            + " bones="
                            + skeleton.getBones().size
                            + " slots="
                            + skeleton.getSlots().size
                            + " pma="
                            + scene.pma
                            + " viewport="
                            + frame.w()
                            + "x"
                            + frame.h()
                            + " center="
                            + cameraX()
                            + ","
                            + cameraY());
        } catch (Exception e) {
            atlas.dispose();
            throw e;
        }
    }

    private void bounds(JSONObject ui, boolean cut) throws Exception {
        java.util.List<Framing.Box> masks = new java.util.ArrayList<>();
        for (Slot slot : skeleton.getDrawOrder()) {
            if (!slot.getBone().isActive()
                    || !slot.getData().getName().matches("(?i)(tx_)?bg_black[0-9]*")
                    || slot.getColor().a < .5f) continue;
            Attachment a = slot.getAttachment();
            float[] v;
            if (a instanceof MeshAttachment mesh) {
                if (mesh.getColor().a * slot.getColor().a < .5f) continue;
                v = new float[mesh.getWorldVerticesLength()];
                mesh.computeWorldVertices(slot, 0, v.length, v, 0, 2);
            } else if (a instanceof RegionAttachment region) {
                if (region.getColor().a * slot.getColor().a < .5f) continue;
                v = new float[8];
                region.computeWorldVertices(slot, v, 0, 2);
            } else continue;
            float x0 = Float.MAX_VALUE, x1 = -x0, y0 = x0, y1 = -x0;
            for (int i = 0; i < v.length; i += 2) {
                x0 = Math.min(x0, v[i]);
                x1 = Math.max(x1, v[i]);
                y0 = Math.min(y0, v[i + 1]);
                y1 = Math.max(y1, v[i + 1]);
            }
            masks.add(new Framing.Box(x0, y0, x1 - x0, y1 - y0));
        }
        frame = Framing.mask(masks);
        SkeletonData data = skeleton.getData();
        if (frame == null)
            frame =
                    Framing.choose(
                            new Framing.Box(
                                    data.getX(), data.getY(), data.getWidth(), data.getHeight()),
                            ui,
                            cut || scene.data.has("scenes"));
        if (frame == null) {
            // A malformed export must not inherit a giant off-camera idle effect.
            Skeleton setup = new Skeleton(data);
            setup.setScaleX(skeleton.getScaleX());
            setup.updateWorldTransform(Skeleton.Physics.pose);
            Vector2 pos = new Vector2(), size = new Vector2();
            setup.getBounds(pos, size, new FloatArray());
            frame = new Framing.Box(pos.x, pos.y, size.x, size.y);
            if (!frame.valid()) throw new IllegalArgumentException("无效骨骼边界");
        }
    }

    private float cameraX() {
        return frame.x() + frame.w() / 2;
    }

    private float cameraY() {
        return frame.y() + frame.h() / 2;
    }

    void resize(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float unit = Math.max(frame.w() / w, frame.h() / h) / view.zoom;
        camera.viewportWidth = w * unit;
        camera.viewportHeight = h * unit;
        float maxX = (frame.w() + camera.viewportWidth) * .45f;
        float maxY = (frame.h() + camera.viewportHeight) * .45f;
        view.dx = Math.max(-maxX, Math.min(maxX, view.dx));
        view.dy = Math.max(-maxY, Math.min(maxY, view.dy));
        camera.position.set(cameraX() + view.dx, cameraY() + view.dy, 0);
        camera.update();
    }

    void update(float dt) {
        state.update(dt);
        state.apply(skeleton);
        skeleton.update(dt);
        skeleton.updateWorldTransform(Skeleton.Physics.update);
    }

    void draw(PolygonSpriteBatch batch) {
        batch.setProjectionMatrix(camera.combined);
        batch.begin();
        renderer.draw(batch, skeleton);
        batch.end();
    }

    long textureBytes() {
        long sum = 0;
        for (com.badlogic.gdx.graphics.Texture texture : atlas.getTextures())
            sum += 4L * texture.getWidth() * texture.getHeight();
        return sum;
    }

    void transition(boolean returning) {
        String first = null;
        for (Animation a : skeleton.getData().getAnimations()) {
            String name = a.getName().toLowerCase(Locale.ROOT);
            if (!name.startsWith("guochang") && !name.startsWith("transition")) continue;
            boolean second = first != null;
            first = a.getName();
            if (!returning || second) break;
        }
        if (first != null && !first.equals(state.getCurrent(0).getAnimation().getName()))
            state.setAnimation(0, first, false);
    }

    void rewind(boolean cut) {
        view.reset();
        state.clearListeners();
        state.clearTracks();
        skeleton.setToSetupPose();
        skeleton.setTime(0);
        state.setAnimation(
                0, cut ? skeleton.getData().getAnimations().first().getName() : idle, !cut);
        update(0);
    }

    void dispose() {
        atlas.dispose();
    }
}

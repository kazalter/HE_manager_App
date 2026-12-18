package com.hemanager.motion;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.JsonValue;
import com.esotericsoftware.spine.*;
import com.esotericsoftware.spine.attachments.*;
import com.esotericsoftware.spine.utils.TwoColorPolygonBatch;

import org.json.JSONObject;

import java.util.Locale;

final class Rig {
    final Library.Scene scene;
    final Skeleton skeleton;
    final AnimationState state;
    final SkeletonRenderer renderer = new SkeletonRenderer();
    final OrthographicCamera camera = new OrthographicCamera();
    private final TextureAtlas atlas;
    private boolean tint;
    private int surfaceWidth, surfaceHeight, stageInset;
    private TwoColorPolygonBatch tinted;
    Framing.Box frame, interactive, composition;
    final Framing view = new Framing();
    final String idle;
    private final Bone[] collapsible;
    com.badlogic.gdx.graphics.Texture prop;

    Rig(Library.Scene scene, TextureAtlas atlas, JsonValue json, boolean cut) throws Exception {
        this.scene = scene;
        this.atlas = atlas;
        try {
            renderer.setPremultipliedAlpha(scene.pma);
            SkeletonData data = new SkeletonJson(atlas).readSkeletonData(json);
            if (data.getAnimations().size == 0) throw new IllegalArgumentException("缺少动画");
            skeleton = new Skeleton(data);
            for (Slot slot : skeleton.getSlots()) if (slot.getDarkColor() != null) tint = true;
            collapsible = collapsedParents(skeleton);
            state = new AnimationState(new AnimationStateData(data));
            JSONObject ui = scene.data.optJSONObject("ui");
            if (ui != null && ui.optDouble("scale", 1) < 0) skeleton.setScaleX(-1);
            String first = data.getAnimations().first().getName();
            for (Animation anim : data.getAnimations()) {
                String n = anim.getName().toLowerCase(Locale.ROOT);
                if (n.startsWith("idle")
                        && (!first.regionMatches(true, 0, "idle", 0, 4)
                                || Rules.clipOrder(n, first) < 0)) first = anim.getName();
                if (n.equals("idle")) break;
            }
            idle = first;
            state.setAnimation(0, cut ? data.getAnimations().first().getName() : idle, !cut);
            update(0);
            bounds(ui, cut);
            if (scene.prop != null) {
                prop =
                        new com.badlogic.gdx.graphics.Texture(
                                new com.badlogic.gdx.files.FileHandle(scene.prop));
                prop.setFilter(
                        com.badlogic.gdx.graphics.Texture.TextureFilter.Linear,
                        com.badlogic.gdx.graphics.Texture.TextureFilter.Linear);
            }
        } catch (Exception | OutOfMemoryError e) {
            dispose();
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
        // A source mask is authoritative, otherwise use the prefab's authored viewport.
        composition = frame != null ? frame : Framing.choose(new Framing.Box(0, 0, 0, 0), ui, true);
        SkeletonData data = skeleton.getData();
        if (frame == null) {
            boolean linked = cut || scene.data.has("scenes");
            Framing.Box exported =
                    new Framing.Box(data.getX(), data.getY(), data.getWidth(), data.getHeight());
            frame = Framing.choose(exported, ui, linked);
            if (!linked && composition != null && composition.equals(frame)) {
                Bone face = skeleton.findBone("head");
                if (face == null) face = skeleton.findBone("face");
                if (skeleton.getScaleX() < 0)
                    exported =
                            new Framing.Box(
                                    -exported.x() - exported.w(),
                                    exported.y(),
                                    exported.w(),
                                    exported.h());
                var actions = scene.data.optJSONArray("actions");
                frame =
                        Framing.illustration(
                                frame,
                                composition,
                                exported,
                                actions != null && actions.length() > 0,
                                face != null && face.isActive() ? face.getWorldY() : Float.NaN);
            }
        }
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
        if (Framing.excessive(frame, composition)) {
            frame = Framing.refine(frame, composition, visibleContent());
        }
    }

    // Collect actual base-layer extents once at load, without changing slot visibility.
    // A remote additive effect or a fully transparent mesh must not define the viewport.
    private Framing.Box visibleContent() {
        Framing.Box result = null;
        float[] vertices = new float[8];
        for (Slot slot : skeleton.getDrawOrder()) {
            if (!slot.getBone().isActive() || slot.getData().getBlendMode() != BlendMode.normal)
                continue;
            Attachment item = slot.getAttachment();
            int size;
            if (item instanceof MeshAttachment mesh) {
                if (slot.getColor().a * mesh.getColor().a < .05f) continue;
                size = mesh.getWorldVerticesLength();
                if (vertices.length < size) vertices = new float[size];
                mesh.computeWorldVertices(slot, 0, size, vertices, 0, 2);
            } else if (item instanceof RegionAttachment region) {
                if (slot.getColor().a * region.getColor().a < .05f) continue;
                size = 8;
                region.computeWorldVertices(slot, vertices, 0, 2);
            } else continue;
            float l = Float.POSITIVE_INFINITY, r = -l, b = l, t = -l;
            for (int i = 0; i < size; i += 2) {
                l = Math.min(l, vertices[i]);
                r = Math.max(r, vertices[i]);
                b = Math.min(b, vertices[i + 1]);
                t = Math.max(t, vertices[i + 1]);
            }
            Framing.Box box = new Framing.Box(l, b, r - l, t - b);
            // Only exceptionally tall exports may include whole detached scenery.
            if (frame.h() > 3 * composition.h() && !Framing.intersects(box, composition)) continue;
            if (box.valid()) result = result == null ? box : Framing.include(result, box);
        }
        return result;
    }

    private float cameraX() {
        return frame.x() + frame.w() / 2;
    }

    private float cameraY() {
        return frame.y() + frame.h() / 2;
    }

    void resize(int w, int h) {
        fitCamera(w, h);
        camera.update();
    }

    void fitCamera(int w, int h) {
        if (w <= 0 || h <= 0) return;
        Framing.Box region =
                switch (view.mode) {
                    case FIT -> interactive == null ? frame : interactive;
                    case ORIGINAL -> composition == null ? frame : composition;
                    case FILL -> frame;
                };
        float fit = Math.max(region.w() / w, region.h() / h);
        float unit = view.unit(region, w, h);
        camera.viewportWidth = w * unit;
        camera.viewportHeight = h * unit;
        float maxX = (frame.w() + camera.viewportWidth) * .45f;
        float maxY = (frame.h() + camera.viewportHeight) * .45f;
        view.dx = Math.max(-maxX, Math.min(maxX, view.dx));
        view.dy = Math.max(-maxY, Math.min(maxY, view.dy));
        float cx =
                Math.max(
                        region.x() + region.w() - fit * w / 2,
                        Math.min(cameraX(), region.x() + fit * w / 2));
        float cy =
                Math.max(
                        region.y() + region.h() - fit * h / 2,
                        Math.min(cameraY(), region.y() + fit * h / 2));
        if (view.mode != Framing.Mode.FIT) {
            cx = region.x() + region.w() / 2;
            cy = region.y() + region.h() / 2;
        }
        camera.position.set(cx + view.dx, cy + view.dy, 0);
        surfaceWidth = w;
        surfaceHeight = h;
        stageInset =
                h > w && scene.data.has("scenes") && view.mode != Framing.Mode.FILL
                        ? Framing.stageInset(region, camera.viewportHeight, h)
                        : 0;
    }

    // Some clips hide a whole role using (0,0) scale. A constrained descendant
    // would invert a singular parent transform and propagate NaNs through the mesh.
    private static Bone[] collapsedParents(Skeleton skeleton) {
        java.util.Set<Bone> parents = new java.util.HashSet<>(), result = new java.util.HashSet<>();
        for (IkConstraint c : skeleton.getIkConstraints())
            for (Bone b : c.getBones())
                for (Bone p = b.getParent(); p != null; p = p.getParent()) parents.add(p);
        for (TransformConstraint c : skeleton.getTransformConstraints())
            for (Bone b : c.getBones())
                for (Bone p = b.getParent(); p != null; p = p.getParent()) parents.add(p);
        if (!parents.isEmpty())
            for (Animation clip : skeleton.getData().getAnimations())
                for (Animation.Timeline line : clip.getTimelines())
                    if (line instanceof Animation.ScaleTimeline scale) {
                        Bone b = skeleton.getBones().get(scale.getBoneIndex());
                        if (!parents.contains(b)) continue;
                        float[] frames = line.getFrames();
                        for (int i = 0; i < frames.length; i += line.getFrameEntries())
                            if (frames[i + 1] == 0 && frames[i + 2] == 0) {
                                result.add(b);
                                break;
                            }
                    }
        return result.toArray(new Bone[0]);
    }

    void update(float dt) {
        state.update(dt);
        state.apply(skeleton);
        for (Bone b : collapsible)
            if (b.getScaleX() == 0 && b.getScaleY() == 0) b.setScale(.00001f);
        skeleton.update(dt);
        skeleton.updateWorldTransform(Skeleton.Physics.update);
    }

    boolean twoColor() {
        return tint;
    }

    void draw(PolygonSpriteBatch batch) {
        draw(batch, false);
    }

    void draw(PolygonSpriteBatch batch, boolean baseline) {
        if (stageInset == 0) {
            drawLayer(batch, baseline);
            return;
        }
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glScissor(0, stageInset, surfaceWidth, surfaceHeight - 2 * stageInset);
        try {
            drawLayer(batch, baseline);
        } finally {
            Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        }
    }

    // The phone overlay owns its own scissor rectangle.
    void drawLayer(PolygonSpriteBatch batch, boolean baseline) {
        if (!tint || baseline) {
            drawSingle(batch);
            return;
        }
        // The Spine renderer only sends dark vertex colors through this overload.
        if (tinted == null) {
            tinted = new TwoColorPolygonBatch(8192);
            tinted.setPremultipliedAlpha(scene.pma);
        }
        tinted.setProjectionMatrix(camera.combined);
        tinted.begin();
        renderer.draw(tinted, skeleton);
        tinted.end();
    }

    private void drawSingle(PolygonSpriteBatch batch) {
        batch.setProjectionMatrix(camera.combined);
        batch.begin();
        renderer.draw(batch, skeleton);
        batch.end();
    }

    long textureBytes() {
        long sum = prop == null ? 0 : 4L * prop.getWidth() * prop.getHeight();
        for (com.badlogic.gdx.graphics.Texture texture : atlas.getTextures())
            sum += AtlasTexture.bytes(texture);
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

    // Most transitions are centred. Some cuts are completely transparent until
    // the last second. Probe only slot alpha curves at load time, never mesh data
    // or framebuffer pixels in a production frame.
    float handoffFraction() {
        Animation animation = state.getCurrent(0).getAnimation();
        boolean animated = false;
        for (Animation.Timeline t : animation.getTimelines())
            if (t instanceof Animation.RGBATimeline || t instanceof Animation.AlphaTimeline) {
                animated = true;
                break;
            }
        if (!animated) return .5f;
        try {
            if (cutAlpha(animation, .5f) > .02f) return .5f;
            float best = .02f, fraction = .5f;
            for (int i = 1; i < 40; i++) {
                float f = i / 40f;
                float opacity = cutAlpha(animation, f);
                if (opacity > best) {
                    best = opacity;
                    fraction = f;
                }
            }
            return fraction;
        } finally {
            skeleton.setSlotsToSetupPose();
        }
    }

    private float cutAlpha(Animation animation, float fraction) {
        skeleton.setSlotsToSetupPose();
        float t = animation.getDuration() * fraction;
        for (Animation.Timeline line : animation.getTimelines())
            if (line instanceof Animation.RGBATimeline || line instanceof Animation.AlphaTimeline)
                line.apply(
                        skeleton,
                        -1,
                        t,
                        null,
                        1,
                        Animation.MixBlend.setup,
                        Animation.MixDirection.in);
        float opacity = 0;
        for (Slot slot : skeleton.getSlots())
            if (slot.getBone().isActive() && slot.getAttachment() != null)
                opacity = Math.max(opacity, slot.getColor().a);
        return opacity;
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
        if (prop != null) prop.dispose();
        if (tinted != null) tinted.dispose();
        atlas.dispose();
    }
}

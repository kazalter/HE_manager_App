package com.hemanager.motion;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.esotericsoftware.spine.Animation;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** QA only. Last operation on a sweep rig. Pixel RGB is composited, A is diagnostic only. */
final class VisualProbe {
    private final Rig rig;
    private final PolygonSpriteBatch batch;
    private final FileHandle dir;
    private final JSONArray frames = new JSONArray();
    private final FrameBuffer buffer;

    VisualProbe(File root, Rig rig, PolygonSpriteBatch batch, int width, int height) {
        this.rig = rig;
        this.batch = batch;
        dir = new FileHandle(new File(root, rig.scene.id));
        buffer = new FrameBuffer(Pixmap.Format.RGBA8888, width, height, false);
    }

    int capture(boolean cut) throws Exception {
        try {
            buffer.begin();
            rig.resize(buffer.getWidth(), buffer.getHeight());
            if (cut) {
                for (boolean returning : new boolean[] {false, true}) {
                    rig.rewind(true);
                    rig.transition(returning);
                    var entry = rig.state.getCurrent(0);
                    float time = entry.getAnimationEnd() * rig.handoffFraction();
                    entry.setTrackTime(time);
                    rig.update(0);
                    write(
                            returning ? "back" : "forward",
                            entry.getAnimation().getName(),
                            time,
                            true);
                }
            } else {
                pose("idle", rig.idle, .25f);
                Set<String> names = new LinkedHashSet<>();
                String tap = null;
                for (Animation a : rig.skeleton.getData().getAnimations()) {
                    String name = a.getName();
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (lower.equals("in") || lower.startsWith("idle") && !name.equals(rig.idle))
                        names.add(name);
                    if (tap == null && lower.matches("(click|touch|tap).*")) tap = name;
                    if (rig.twoColor()) names.add(name);
                }
                if (tap != null) names.add(tap);
                for (String name : names) {
                    if (name.equals(rig.idle)) continue;
                    pose(
                            name.equalsIgnoreCase("in")
                                    ? "intro"
                                    : name.toLowerCase(Locale.ROOT).startsWith("idle")
                                            ? "alternate"
                                            : "clip",
                            name,
                            .5f);
                }
            }
            var camera = rig.camera;
            JSONObject data =
                    new JSONObject()
                            .put("id", rig.scene.id)
                            .put("frames", frames)
                            .put("pma", rig.scene.pma)
                            .put("tint", rig.twoColor())
                            .put("cx", camera.position.x)
                            .put("cy", camera.position.y)
                            .put("vw", camera.viewportWidth)
                            .put("vh", camera.viewportHeight)
                            .put("bytes", rig.textureBytes());
            dir.child("frames.json").writeString(data.toString(), false, "UTF-8");
            return frames.length();
        } finally {
            buffer.end();
            buffer.dispose();
        }
    }

    private void pose(String kind, String name, float fraction) throws Exception {
        rig.rewind(false);
        int track = kind.equals("clip") || kind.equals("intro") ? 1 : 0;
        var entry = rig.state.setAnimation(track, name, false);
        float time = fraction * entry.getAnimationEnd();
        entry.setTrackTime(time);
        rig.update(0);
        write(kind, name, time, false);
        if (rig.twoColor()) write("single", name, time, false);
    }

    private void write(String kind, String name, float seconds, boolean cut) throws Exception {
        if (cut) Gdx.gl.glClearColor(.6f, .6f, .6f, 0);
        else Gdx.gl.glClearColor(.039f, .047f, .067f, 0);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        if (kind.equals("single")) rig.drawSingle(batch);
        else rig.draw(batch);
        Pixmap pixels = Pixmap.createFromFrameBuffer(0, 0, buffer.getWidth(), buffer.getHeight());
        String file = frames.length() + ".png";
        try {
            PixmapIO.writePNG(dir.child(file), pixels, 1, true);
        } finally {
            pixels.dispose();
        }
        frames.put(
                new JSONObject()
                        .put("file", file)
                        .put("kind", kind)
                        .put("clip", name)
                        .put("seconds", seconds));
    }
}

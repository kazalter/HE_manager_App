package com.hemanager.motion;

import static org.junit.Assert.*;

import com.badlogic.gdx.*;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.graphics.glutils.GLOnlyTextureData;
import com.badlogic.gdx.math.Vector3;
import com.esotericsoftware.spine.*;

import org.json.*;
import org.junit.*;

import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.*;

/**
 * Optional local asset pass. The real runtime computes every pose, GL calls are stubbed. Only
 * motion-sweep.py measures actual pixels. No library data belongs in source control.
 */
public class CatalogTest {
    private static <T> T stub(Class<T> type) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class[] {type},
                        (p, m, args) -> {
                            if (m.getReturnType() == boolean.class) return false;
                            if (m.getReturnType() == int.class) return 1;
                            if (m.getReturnType() == float.class) return 0f;
                            return null;
                        }));
    }

    @Test
    public void installedScenes() throws Exception {
        String source = System.getenv("HE_MOTION_AUDIT");
        Assume.assumeTrue(source != null);
        File root = new File(source, "skins");
        File audit = new File("../build/motion-audit");
        File output = new File("../build/motion-v3");
        assertTrue(output.isDirectory() || output.mkdirs());
        assertTrue(root.isDirectory());
        Gdx.gl = Gdx.gl20 = stub(GL20.class);
        Gdx.graphics = stub(Graphics.class);
        int count = 0;
        List<String> invalid = new ArrayList<>();
        try (PrintWriter out = new PrintWriter(new File(output, "frames.csv"), "UTF-8")) {
            out.println(
                    "id,cut,pma,bytes,x,y,w,h,clips,visible,landscape,portrait,outside,missing,idleX,idleY,idleW,idleH");
            File[] folders = root.listFiles();
            Arrays.sort(folders);
            for (File f : folders) {
                String filter = System.getenv("HE_MOTION_FILTER");
                if (filter != null && !f.getName().contains(filter)) continue;
                File atlas = new File(f, "character.atlas");
                if (!atlas.isFile()) continue;
                String id = f.getName();
                JSONObject json =
                        new JSONObject(
                                new String(
                                        Files.readAllBytes(
                                                new File(audit, "scenes/" + id + ".json").toPath()),
                                        "UTF-8"));
                boolean cut = json.getBoolean("cut");
                AtlasPages pages;
                try (FileReader in = new FileReader(atlas)) {
                    pages = new AtlasPages(in);
                }
                File skeleton = new File(f, "character.json");
                Library.Scene scene = new Library.Scene(id, atlas, skeleton, json, pages.pma);
                FileHandle handle = new FileHandle(atlas);
                var data = new TextureAtlas.TextureAtlasData(handle, handle.parent(), false);
                assertEquals(id, pages.names.size(), data.getPages().size);
                for (var page : data.getPages()) {
                    assertTrue(id, page.textureFile.exists());
                    assertEquals(id, page.pma, pages.pma);
                    // Use real PNG dimensions without decoding 23 GiB of artwork.
                    int w, h;
                    try (DataInputStream in = new DataInputStream(page.textureFile.read())) {
                        in.readFully(new byte[16]);
                        w = in.readInt();
                        h = in.readInt();
                    }
                    page.texture =
                            new AtlasTexture(
                                    page,
                                    new GLOnlyTextureData(
                                            w,
                                            h,
                                            0,
                                            GL20.GL_RGBA,
                                            GL20.GL_RGBA,
                                            GL20.GL_UNSIGNED_BYTE));
                    assertEquals(id, 4L * w * h, AtlasTexture.bytes(page.texture));
                    assertEquals(id, (int) page.width, page.texture.getWidth());
                    assertEquals(id, (int) page.height, page.texture.getHeight());
                }
                TextureAtlas packed = AtlasTexture.pack(data);
                assertEquals(data.getRegions().size, packed.getRegions().size);
                for (int i = 0; i < data.getRegions().size; i++) {
                    var raw = data.getRegions().get(i);
                    var region = packed.getRegions().get(i);
                    assertEquals(id, raw.left / raw.page.width, region.getU(), .001f);
                    assertEquals(id, raw.top / raw.page.height, region.getV(), .001f);
                    assertTrue(
                            id
                                    + "/"
                                    + raw.name
                                    + " "
                                    + raw.degrees
                                    + " "
                                    + raw.rotate
                                    + " "
                                    + region.getU2()
                                    + " "
                                    + region.getV2(),
                            region.getU2() <= 1.001f && region.getV2() <= 1.001f);
                }
                Rig rig = new Rig(scene, packed, SkeletonReader.read(skeleton), cut);
                assertTrue(id, rig.frame.valid());
                if (cut) {
                    for (boolean back : new boolean[] {false, true}) {
                        rig.rewind(true);
                        rig.transition(back);
                        float phase = rig.handoffFraction();
                        assertTrue(id, phase > 0 && phase < 1);
                        if (phase != .5f)
                            System.out.println("shift " + id + " " + back + " " + phase);
                    }
                    rig.rewind(true);
                }
                TouchPlan plan = new TouchPlan(rig, new PlaybackTest(), (key, change) -> {});
                StringBuilder missing = new StringBuilder();
                JSONArray actions = json.getJSONArray("actions");
                for (int i = 0; i < actions.length(); i++) {
                    JSONObject action = actions.getJSONObject(i);
                    String name = action.optString("name");
                    if (!name.isEmpty()
                            && rig.skeleton.getData().findAnimation(name) == null
                            && !action.has("switch")
                            && !action.has("random")
                            && !action.has("order"))
                        missing.append(action.optString("id")).append('|');
                }
                int landscape = count(rig, plan, 3200, 2136),
                        portrait = count(rig, plan, 2136, 3200);
                assertEquals(id + " tablet landscape", plan.visibleCount(), landscape);
                assertEquals(id + " tablet portrait", plan.visibleCount(), portrait);
                assertEquals(
                        id + " phone landscape", plan.visibleCount(), count(rig, plan, 2400, 1080));
                assertEquals(
                        id + " phone portrait", plan.visibleCount(), count(rig, plan, 1080, 2400));
                var origin = new com.badlogic.gdx.math.Vector2();
                var span = new com.badlogic.gdx.math.Vector2();
                rig.skeleton.getBounds(origin, span, new com.badlogic.gdx.utils.FloatArray());
                for (Animation a : rig.skeleton.getData().getAnimations()) {
                    rig.rewind(cut);
                    rig.state.setAnimation(cut || a.getName().startsWith("idle") ? 0 : 1, a, false);
                    for (int i = 0; i < 3; i++) {
                        rig.update(i == 0 ? 0 : a.getDuration() / 2);
                        for (Bone bone : rig.skeleton.getBones())
                            if (bone.isActive()
                                    && (!Float.isFinite(bone.getWorldX())
                                            || !Float.isFinite(bone.getWorldY()))) {
                                invalid.add(
                                        id
                                                + " "
                                                + a.getName()
                                                + " part="
                                                + i
                                                + " "
                                                + bone.getData().getName()
                                                + " parent="
                                                + (bone.getParent() == null
                                                        ? "root"
                                                        : bone.getParent().getData().getName()));
                                break;
                            }
                    }
                }
                Framing.Box box = rig.frame;
                out.println(
                        id
                                + ","
                                + cut
                                + ","
                                + pages.pma
                                + ","
                                + rig.textureBytes()
                                + ","
                                + box.x()
                                + ","
                                + box.y()
                                + ","
                                + box.w()
                                + ","
                                + box.h()
                                + ","
                                + rig.skeleton.getData().getAnimations().size
                                + ","
                                + plan.visibleCount()
                                + ","
                                + landscape
                                + ","
                                + portrait
                                + ","
                                + (plan.visibleCount() - Math.min(landscape, portrait))
                                + ","
                                + missing
                                + ","
                                + origin.x
                                + ","
                                + origin.y
                                + ","
                                + span.x
                                + ","
                                + span.y);
                out.flush();
                rig.dispose();
                count++;
            }
        } finally {
            Gdx.gl = Gdx.gl20 = null;
            Gdx.graphics = null;
        }
        assertTrue(count > 0);
        assertTrue(invalid.toString(), invalid.isEmpty());
    }

    private int count(Rig rig, TouchPlan plan, int w, int h) {
        rig.fitCamera(w, h);
        rig.camera.update(false);
        int inside = 0;
        for (JSONObject a : plan.zones()) {
            JSONArray rects = a.optJSONArray("rects");
            for (int j = 0; j < rects.length(); j++) {
                JSONArray r = rects.optJSONArray(j);
                Vector3 pos =
                        rig.camera.project(
                                new Vector3((float) r.optDouble(0), (float) r.optDouble(1), 0),
                                0,
                                0,
                                w,
                                h);
                if (pos.x >= 0 && pos.x < w && pos.y >= 0 && pos.y < h) {
                    // Quantize to physical touch pixels. Y is top-down on the host.
                    // Use an independent inverse of the centred orthographic projection.
                    for (float quality : new float[] {1f, .75f}) {
                        int px = Math.round(Math.round(pos.x) * quality);
                        int py = Math.round(Math.round(h - pos.y) * quality);
                        float x =
                                rig.camera.position.x
                                        + (px / (quality * w) - .5f) * rig.camera.viewportWidth;
                        float y =
                                rig.camera.position.y
                                        - (py / (quality * h) - .5f) * rig.camera.viewportHeight;
                        assertTrue(
                                rig.scene.id + "/" + a.optString("id") + " at " + w + "x" + h,
                                Rules.hit(r, x, y));
                    }
                    inside++;
                    break;
                }
            }
        }
        return inside;
    }
}

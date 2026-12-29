package com.hemanager.viewer;

import static com.hemanager.viewer.Playback.*;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.math.*;
import com.esotericsoftware.spine.*;
import com.esotericsoftware.spine.attachments.*;
import com.esotericsoftware.spine.utils.TwoColorPolygonBatch;
import com.hemanager.motion.*;

import org.json.*;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

final class GuestRig {
    static final String PREFIX = "bd2/spine/preview/guest/";

    static final class Files {
        File atlas, skeleton;
        boolean binary, pma;
        Map<String, File> pages = new HashMap<>();

        private static File fetch(
                Library client, String path, int mb, LoadProgress loading, double weight)
                throws Exception {
            if (loading == null) return client.resource(path, mb, null);
            var part = loading.part(weight);
            File file = client.resource(path, mb, null, part);
            part.finish();
            return file;
        }

        Files(Library client, JSONObject pose, LoadProgress loading) throws Exception {
            String atlasPath = path(pose.getString("atlas_url"), PREFIX);
            String skeletonPath = path(pose.getString("skeleton_url"), PREFIX);
            String folder = atlasPath.substring(0, atlasPath.lastIndexOf('/') + 1);
            if (!pose.getString("runtime").equals("4.2")
                    || !folder.equals(skeletonPath.substring(0, skeletonPath.lastIndexOf('/') + 1)))
                throw new IOException("需要 Spine 4.2 骨骼");
            atlas = fetch(client, atlasPath, 4, loading, 5);
            skeleton = fetch(client, skeletonPath, 48, loading, 25);
            binary = skeletonPath.endsWith(".skel");
            if (binary) {
                try (DataInputStream in = new DataInputStream(new FileInputStream(skeleton))) {
                    in.readLong();
                    int length = in.readUnsignedByte();
                    if (skeleton.length() < 64
                            || length < 6
                            || length > 16
                            || in.readInt() != 0x342e322e) throw new IOException("骨骼版本无效");
                }
            } else if (!skeletonPath.endsWith(".json")) throw new IOException("骨骼格式无效");
            AtlasPages names;
            try (Reader r = new InputStreamReader(new FileInputStream(atlas), "UTF-8")) {
                names = new AtlasPages(r);
            }
            pma = names.pma;
            long sum = 0;
            for (String name : names.names) {
                File page =
                        fetch(client, folder + safe(name), 48, loading, 50.0 / names.names.size());
                if ((sum += pixels(page)) > 64L << 20) throw new IOException("纹理占用超过 256 MiB");
                pages.put(name, page);
            }
        }
    }

    private TextureAtlas atlas;
    private final SkeletonRenderer renderer = new SkeletonRenderer();
    private TwoColorPolygonBatch batch;
    private final SkeletonData data;
    private final Skeleton skeleton;
    final AnimationState state;
    private final Matrix4 projection = new Matrix4();

    GuestRig(Files files) throws Exception {
        FileHandle file = new FileHandle(files.atlas);
        TextureAtlas.TextureAtlasData pages =
                new TextureAtlas.TextureAtlasData(file, file.parent(), false);
        try {
            for (var page : pages.getPages()) {
                File image = files.pages.get(page.textureFile.name());
                if (image == null) throw new IOException("缺少图集页面");
                page.texture =
                        new AtlasTexture(
                                page,
                                TextureData.Factory.loadFromFile(
                                        new FileHandle(image), page.format, page.useMipMaps));
            }
            atlas = AtlasTexture.pack(pages);
            FileHandle input = new FileHandle(files.skeleton);
            data =
                    files.binary
                            ? new SkeletonBinary(atlas).readSkeletonData(input)
                            : new SkeletonJson(atlas).readSkeletonData(input);
            if (data.getVersion() == null || !data.getVersion().startsWith("4.2."))
                throw new IOException("骨骼版本无效");
            skeleton = new Skeleton(data);
            state = new AnimationState(new AnimationStateData(data));
            batch = new TwoColorPolygonBatch(8192);
            batch.setPremultipliedAlpha(files.pma);
            renderer.setPremultipliedAlpha(files.pma);
        } catch (Exception | OutOfMemoryError e) {
            if (atlas == null) {
                for (var page : pages.getPages()) if (page.texture != null) page.texture.dispose();
            }
            dispose();
            throw e;
        }
    }

    void dispose() {
        if (atlas != null) atlas.dispose();
        if (batch != null) batch.dispose();
    }

    Bone bone(String key) {
        Bone b = skeleton.findBone(key);
        return b != null && b.isActive() ? b : null;
    }

    void skin(String name) {
        state.clearTrack(1);
        state.clearTrack(2);
        skeleton.setSkin(name.isEmpty() ? data.getDefaultSkin() : data.findSkin(name));
        skeleton.setToSetupPose();
        advance(0);
    }

    void pose(String idle, String entrance, String skin) {
        state.clearTracks();
        skin(skin);
        if (!entrance.isEmpty()) {
            state.setAnimation(0, entrance, false);
            state.addAnimation(0, idle, true, 0);
        } else state.setAnimation(0, idle, true);
        advance(0);
    }

    String name(String raw, boolean versioned) {
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (versioned && data.findAnimation(s + "_v3") != null) return s + "_v3";
        return data.findAnimation(s) != null ? s : "";
    }

    float play(String name, int track, boolean fade) {
        if (name.isEmpty()) return 0;
        var entry = state.setAnimation(track, name, track == 2);
        if (fade && track == 1) state.addEmptyAnimation(track, .08f, 0);
        return entry.getAnimation().getDuration();
    }

    boolean done(int track) {
        var entry = state.getCurrent(track);
        return entry == null || entry.isComplete() || clip(track).equals("<empty>");
    }

    String clip(int track) {
        var entry = state.getCurrent(track);
        return entry == null ? "" : entry.getAnimation().getName();
    }

    void clear(int track) {
        if (state.getCurrent(track) != null) state.setEmptyAnimation(track, .06f);
    }

    void advance(float dt) {
        state.update(dt);
        state.apply(skeleton);
        skeleton.update(dt);
        skeleton.updateWorldTransform(Skeleton.Physics.update);
    }

    void solve() {
        skeleton.updateWorldTransform(Skeleton.Physics.pose);
    }

    void draw(float x, float y, float width, float height) {
        batch.setProjectionMatrix(projection.setToOrtho2D(x, y, width, height));
        batch.begin();
        renderer.draw(batch, skeleton);
        batch.end();
    }

    private static final Pattern BACKGROUND =
            Pattern.compile(
                    "(^|[ _().-])(bg|black|bk|fr|background|sky|floor|wall)[0-9]*($|["
                        + " _().-])|^hit_cut_bg",
                    Pattern.CASE_INSENSITIVE);

    static float median(List<Float> set) {
        if (set.isEmpty()) return 0;
        Collections.sort(set);
        return set.get(set.size() / 2);
    }

    Rectangle frame(List<Vector2> centers, List<Vector2> targets) {
        List<Float> sizes = new ArrayList<>(), pieces = new ArrayList<>();
        List<Rectangle> boxes = new ArrayList<>();
        for (Slot slot : skeleton.getSlots()) {
            if (!slot.getBone().isActive()
                    || slot.getColor().a < .04f
                    || BACKGROUND.matcher(slot.getData().getName()).find()) continue;
            float[] v;
            if (slot.getAttachment() instanceof MeshAttachment m
                    && m.getColor().a * slot.getColor().a >= .04f) {
                v = new float[m.getWorldVerticesLength()];
                m.computeWorldVertices(slot, 0, v.length, v, 0, 2);
            } else if (slot.getAttachment() instanceof RegionAttachment r
                    && r.getColor().a * slot.getColor().a >= .04f) {
                v = new float[8];
                r.computeWorldVertices(slot, v, 0, 2);
            } else continue;
            if (v.length < 6) continue;
            Rectangle box = new Rectangle(v[0], v[1], 0, 0);
            for (int i = 2; i < v.length; i += 2) box.merge(v[i], v[i + 1]);
            float length = Math.max(box.width, box.height);
            if (!(box.width > 0 && box.height > 0 && length < 1e7f)) continue;
            boxes.add(box);
            sizes.add(length);
            if (length >= 90 && length <= 1800) pieces.add(length);
        }
        float extent =
                pieces.isEmpty() ? median(sizes) : Math.min(630, Math.max(315, median(pieces)));
        List<Float> xs = new ArrayList<>(), ys = new ArrayList<>();
        for (Vector2 p : centers)
            if (p.len() < extent * 5) {
                xs.add(p.x);
                ys.add(p.y);
            }
        Vector2 anchor = new Vector2(median(xs), median(ys));
        Rectangle focus = null;
        for (Rectangle b : boxes)
            if (Math.max(b.width, b.height) <= extent * 7
                    && b.getCenter(new Vector2()).dst(anchor) <= extent * 2.5)
                focus = focus == null ? new Rectangle(b) : focus.merge(b);
        if (focus == null) return new Rectangle(anchor.x - 900, anchor.y - 900, 1800, 1800);
        float span = Math.max(focus.width, focus.height);
        Rectangle reach = expand(new Rectangle(focus), span * .65f);
        targets.addAll(centers);
        for (Vector2 p : targets) if (reach.contains(p)) focus.merge(p);
        return expand(focus, span * .035f);
    }

    private static Rectangle expand(Rectangle b, float margin) {
        return b.set(b.x - margin, b.y - margin, b.width + 2 * margin, b.height + 2 * margin);
    }
}

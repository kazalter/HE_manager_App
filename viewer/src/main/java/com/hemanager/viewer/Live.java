package com.hemanager.viewer;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import com.badlogic.gdx.Gdx;

import org.json.*;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;

final class Live extends Playback {
    private static native long create(
            AssetManager assets, String[] names, byte[][] data, int[] textures, int w, int h);

    private static native byte[] draw(
            long id,
            float dt,
            int width,
            int height,
            float density,
            float zoom,
            float dx,
            float dy,
            boolean update,
            boolean hints);

    private static native boolean touch(long id, int phase, float x, float y, float distance);

    private static native boolean sensors(long id, boolean enabled, float x, float y, float z);

    private static native void destroy(long id);

    private long handle;
    private final Map<String, byte[]> data = new LinkedHashMap<>();
    private final Map<String, SceneAudio.Clip> voices = new HashMap<>();
    private final List<File> pages = new ArrayList<>();
    private int[] textures;
    private String folder;

    Live(InteractiveActivity owner) {
        super(owner);
    }

    // Cubism 5-r.5 requires decimal numbers terminated by a comma or newline.
    static byte[] decimal(String json) {
        StringBuilder out = new StringBuilder(json.length() + 256);
        int end = json.length();
        for (int i = 0; i < end; ) {
            char c = json.charAt(i++);
            if (c == '"') {
                out.append(c);
                while (i < end) {
                    char ch = json.charAt(i++);
                    out.append(ch);
                    if (ch == '"') break;
                    if (ch == '\\' && i < end) out.append(json.charAt(i++));
                }
            } else if (c == '-' || c >= '0' && c <= '9') {
                int a = i - 1;
                boolean exponent = false;
                while (i < end && "0123456789.-+eE".indexOf(json.charAt(i)) >= 0) {
                    char ch = json.charAt(i++);
                    if (ch == 'E' || ch == 'e') exponent = true;
                }
                if (exponent) {
                    BigDecimal n = new BigDecimal(json.substring(a, i));
                    if (Math.abs((long) n.scale()) > 320) throw new IllegalArgumentException();
                    out.append(n.toPlainString());
                } else out.append(json, a, i);
                if (i == end || json.charAt(i) != ',') out.append('\n');
            } else out.append(c);
        }
        return bytes(out.toString());
    }

    static byte[] motion(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        JSONArray rows = root.getJSONArray("Curves");
        JSONObject meta = root.getJSONObject("Meta");
        if (rows.length() != meta.getInt("CurveCount") || meta.getDouble("Duration") < 0)
            throw new IOException("动作曲线无效");
        meta.remove("Curves");
        JSONArray sorted = new JSONArray();
        for (String target : new String[] {"Model", "Parameter", "PartOpacity"})
            for (int i = 0; i < rows.length(); i++)
                if (target.equals(rows.getJSONObject(i).optString("Target")))
                    sorted.put(rows.get(i));
        if (sorted.length() != rows.length()) throw new IOException("未知动作曲线");
        return decimal(root.put("Curves", sorted).toString().replace("\\/", "/"));
    }

    void prepare() throws Exception {
        String url = path(source.getString("url"), "l2d/models/");
        if (!url.endsWith(".model3.json") || url.split("/").length < 5)
            throw new IOException("模型路径无效");
        folder = url.substring(0, url.lastIndexOf('/') + 1);
        String stem = url.substring(folder.length(), url.length() - ".model3.json".length());
        String model = client.document(url, 2);
        JSONObject files = new JSONObject(model).getJSONObject("FileReferences");
        data.put(":model", decimal(model));
        data.put(":saved", bytes(client.history().getString("azur.state." + key, "{}")));
        Map<String, String> refs = new LinkedHashMap<>();
        refs.put(":moc", files.getString("Moc"));
        if (files.has("Physics")) refs.put(":physics", files.getString("Physics"));
        if (files.has("Pose")) refs.put(":pose", files.getString("Pose"));
        refs.put(":controller", stem + ".l2d.json");
        refs.put(":interaction", stem + ".interaction.json");
        refs.put(":fades", stem + ".fades.json");
        refs.put(":voices", stem + ".voices.json");
        JSONObject groups = files.getJSONObject("Motions");
        Map<String, String> sounds = new HashMap<>();
        for (Iterator<String> it = groups.keys(); it.hasNext(); ) {
            JSONArray motions = groups.getJSONArray(it.next());
            for (int i = 0; i < motions.length(); i++) {
                JSONObject m = motions.getJSONObject(i);
                String name = safe(m.getString("File"));
                refs.put(name, name);
                sounds.put(
                        name.substring(name.lastIndexOf('/') + 1).replace(".motion3.json", ""),
                        m.optString("Sound"));
            }
        }
        JSONArray textures = files.getJSONArray("Textures");
        if (textures.length() < 1 || textures.length() > 32 || refs.size() > 1024)
            throw new IOException("模型文件数量无效");
        loading.configured();
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            Map<String, Future<byte[]>> jobs = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : refs.entrySet()) {
                String id = e.getKey(), name = e.getValue();
                jobs.put(
                        id,
                        pool.submit(
                                () -> {
                                    var part = loading.part(30.0 / refs.size());
                                    byte[] raw;
                                    try {
                                        File file =
                                                client.resource(
                                                        folder + safe(name), 48, null, part);
                                        raw = read(new FileInputStream(file));
                                    } catch (IOException missing) {
                                        if (Arrays.asList(
                                                                ":controller",
                                                                ":interaction",
                                                                ":fades",
                                                                ":voices")
                                                        .contains(id)
                                                && missing.getMessage() != null
                                                && missing.getMessage().endsWith("404")) {
                                            part.finish();
                                            return null;
                                        }
                                        throw missing;
                                    }
                                    part.finish();
                                    if (!id.startsWith(":")) return motion(text(raw));
                                    if (id.equals(":physics") || id.equals(":pose"))
                                        return decimal(text(raw));
                                    return raw;
                                }));
            }
            long sum = 0;
            for (int i = 0; i < textures.length(); i++) {
                var part = loading.part(50.0 / textures.length());
                File page = client.resource(folder + safe(textures.getString(i)), 48, null, part);
                if ((sum += pixels(page)) > 64L << 20) throw new IOException("纹理占用超过 256 MiB");
                pages.add(page);
                part.finish();
            }
            for (Map.Entry<String, Future<byte[]>> e : jobs.entrySet()) {
                byte[] value = e.getValue().get();
                if (value != null) data.put(e.getKey(), value);
            }
        } finally {
            pool.shutdownNow();
        }
        JSONObject lines =
                data.containsKey(":voices")
                        ? new JSONObject(text(data.remove(":voices")))
                        : new JSONObject();
        for (String clip : sounds.keySet()) {
            JSONObject row = obj(lines, clip);
            String file = row.optString("file");
            if (file.isEmpty()) file = sounds.get(clip);
            if (file.isEmpty()) continue;
            try {
                voices.put(
                        clip,
                        new SceneAudio.Clip(
                                folder + safe(file), row.optString("subtitle"), null, false));
                hasText |= !row.optString("subtitle").isEmpty();
            } catch (IOException ignored) {
            }
        }
        hasVoice = !voices.isEmpty();
    }

    void install() throws Exception {
        System.loadLibrary("heviewer");
        textures = new int[pages.size()];
        GLES20.glGenTextures(textures.length, textures, 0);
        for (int i = 0; i < textures.length; i++) {
            Bitmap page = BitmapFactory.decodeFile(pages.get(i).getPath());
            if (page == null) throw new IOException("无法读取贴图");
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[i]);
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MIN_FILTER,
                    GLES20.GL_LINEAR_MIPMAP_LINEAR);
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(
                    GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            try {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, page, 0);
                // Cubism resets the minification filter to trilinear on each drawable.
                // Missing mip levels turn even magnified textures black on OpenGL ES.
                GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
                if (GLES20.glGetError() != GLES20.GL_NO_ERROR) throw new IOException("模型纹理上传失败");
            } finally {
                page.recycle();
            }
        }
        handle =
                create(
                        owner.getAssets(),
                        data.keySet().toArray(new String[0]),
                        data.values().toArray(new byte[0][]),
                        textures,
                        Gdx.graphics.getWidth(),
                        Gdx.graphics.getHeight());
        hasSensor = sensors(handle, false, 0, 0, 0);
        data.clear();
        audio.prepare(voices.values());
    }

    private boolean pressed;

    @Override
    boolean tracking() {
        return pressed;
    }

    boolean touch(int phase, float x, float y, float distance) {
        pressed = phase == 0 || phase == 1;
        return touch(handle, phase, x, y, distance);
    }

    void sensor(boolean enabled, float[] v, float dt) {
        sensors(handle, enabled, v[0], v[1], v[2]);
    }

    void render(float delta, boolean report) throws Exception {
        byte[] raw =
                draw(
                        handle,
                        delta,
                        Gdx.graphics.getWidth(),
                        Gdx.graphics.getHeight(),
                        density,
                        zoom,
                        dx,
                        dy,
                        report,
                        owner.hints);
        if (raw == null) return;
        JSONObject frame = new JSONObject(text(raw));
        if (frame.has("saved"))
            client.history()
                    .edit()
                    .putString("azur.state." + key, frame.getJSONObject("saved").toString())
                    .apply();
        SceneAudio.Clip cue = voices.get(frame.optString("cue"));
        if (cue != null) audio.single(cue);
        List<Dot> dots = new ArrayList<>();
        JSONArray rows = frame.getJSONArray("points");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray a = rows.getJSONArray(i);
            Dot dot = new Dot((float) a.getDouble(0), (float) a.getDouble(1), a.getString(2), 0);
            dot.gate = a.getJSONArray(3);
            dots.add(dot);
        }
        owner.markers(dots, frame.optString("clip"), "");
    }

    void dispose() {
        if (handle != 0) {
            destroy(handle);
            handle = 0;
        }
        if (textures != null) {
            GLES20.glDeleteTextures(textures.length, textures, 0);
            textures = null;
        }
    }
}

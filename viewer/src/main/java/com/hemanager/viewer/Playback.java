package com.hemanager.viewer;

import android.graphics.BitmapFactory;
import android.net.Uri;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Matrix4;
import com.hemanager.motion.Library;
import com.hemanager.motion.LoadProgress;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

abstract class Playback {
    final InteractiveActivity owner;
    final Library client;
    final SceneAudio audio;
    final JSONObject source;
    final float density;
    final String key;
    float w, h, zoom = 1, dx, dy;
    boolean hasSensor, hasVoice, hasText;
    volatile boolean ready;
    final LoadProgress loading;

    Playback(InteractiveActivity activity) {
        owner = activity;
        loading = new LoadProgress(percent -> owner.showLoading(this, percent));
        client = activity.client;
        audio = activity.audio;
        source = activity.item.optJSONObject("source");
        key = activity.item.optString("id");
        density = activity.getResources().getDisplayMetrics().density;
    }

    // HE Manager exports native scene switches as either JSON booleans or 0/1.
    static boolean flag(JSONObject row, String key) {
        return row.optBoolean(key) || row.optInt(key, 0) == 1;
    }

    static JSONObject obj(JSONObject row, String key) {
        JSONObject value = row.optJSONObject(key);
        return value == null ? new JSONObject() : value;
    }

    static JSONArray list(JSONObject row, String key) {
        JSONArray value = row.optJSONArray(key);
        return value == null ? new JSONArray() : value;
    }

    static String safe(String path) throws IOException {
        for (String part : path.split("/", -1)) {
            if (part.isEmpty()
                    || part.equals(".")
                    || part.equals("..")
                    || part.matches("(?s).*[\\\\:%?#\\p{Cntrl}].*"))
                throw new IOException("资源路径无效");
        }
        return path;
    }

    static String path(String url, String prefix) throws IOException {
        if (!url.startsWith("/" + prefix)) throw new IOException("资源地址无效");
        return safe(Uri.decode(url.substring(1)));
    }

    static byte[] read(InputStream stream) throws IOException {
        try (InputStream in = stream;
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] block = new byte[32768];
            for (int n; (n = in.read(block)) != -1; ) out.write(block, 0, n);
            return out.toByteArray();
        }
    }

    static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    static long pixels(File file) throws IOException {
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), info);
        if (!"image/png".equals(info.outMimeType)
                || info.outWidth <= 0
                || info.outHeight <= 0
                || info.outWidth > 8192
                || info.outHeight > 8192) throw new IOException("贴图格式或尺寸无效");
        return (long) info.outWidth * info.outHeight;
    }

    void viewport() {
        w = Gdx.graphics.getWidth() / density;
        h = Gdx.graphics.getHeight() / density;
    }

    void camera(float x, float y, float toX, float toY, float scale) {
        float next = Math.max(.35f, Math.min(8, zoom * scale));
        dx = toX - w / 2 - (x - w / 2 - dx) * next / zoom;
        dy = toY - h / 2 - (y - h / 2 - dy) * next / zoom;
        zoom = next;
        dx = Math.max(-w * zoom, Math.min(w * zoom, dx));
        dy = Math.max(-h * zoom, Math.min(h * zoom, dy));
    }

    void reset() {
        zoom = 1;
        dx = dy = 0;
    }

    void cancel() {
        if (ready) touch(3, 0, 0, 0);
    }

    boolean tracking() {
        return false;
    }

    void sensor(boolean enabled, float[] values, float dt) {}

    boolean touch(int phase, float x, float y, float distance) {
        return false;
    }

    abstract void prepare() throws Exception; // worker

    abstract void install() throws Exception; // GL thread

    abstract void render(float dt, boolean report) throws Exception;

    abstract void dispose();

    static final class Dot extends com.hemanager.motion.HintLayer.Marker {
        Dot(float x, float y, String type, float progress) {
            super(x, y, type, progress);
        }
    }

    static final class Still extends Playback {
        File page;
        Texture image;
        SpriteBatch batch;

        Still(InteractiveActivity owner) {
            super(owner);
        }

        void prepare() throws Exception {
            if (!Library.valid(key)) throw new IOException();
            var imageLoad = loading.part(90);
            page =
                    client.resource(
                            "l2d/models/crosscore/" + key + "/files/character.png", 48, null, imageLoad);
            imageLoad.finish();
            if (pixels(page) > 64L << 20) throw new IOException("图片过大");
        }

        void install() {
            image = new Texture(new FileHandle(page));
            image.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            batch = new SpriteBatch();
            String[] saved = client.history().getString("still." + key, "1,0,0").split(",");
            zoom = Float.parseFloat(saved[0]);
            dx = Float.parseFloat(saved[1]);
            dy = Float.parseFloat(saved[2]);
        }

        void save() {
            client.history().edit().putString("still." + key, zoom + "," + dx + "," + dy).apply();
        }

        @Override
        void reset() {
            super.reset();
            save();
        }

        void render(float dt, boolean report) {
            float scale = zoom * Math.min(w / image.getWidth(), h / image.getHeight());
            float a = image.getWidth() * scale, b = image.getHeight() * scale;
            batch.setProjectionMatrix(new Matrix4().setToOrtho2D(0, 0, w, h));
            batch.begin();
            batch.draw(image, (w - a) / 2 + dx, (h - b) / 2 - dy, a, b);
            batch.end();
        }

        void dispose() {
            if (image != null) image.dispose();
            if (batch != null) batch.dispose();
        }
    }
}

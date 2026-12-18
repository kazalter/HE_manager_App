package com.hemanager.motion;

import android.content.Context;
import android.util.Base64;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** All paths are relative to one authenticated origin. Tokens live only in memory. */
public final class Library {
    private static final String ROOT = "l2d/models/crosscore/";
    private final OkHttpClient http =
            new OkHttpClient.Builder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .callTimeout(60, TimeUnit.SECONDS)
                    .build();
    private final HttpUrl base;
    private final File cache;
    private volatile String token = "";
    private volatile boolean closed;

    public Library(Context context, String server, String account) throws Exception {
        base = HttpUrl.get(server.trim().replaceAll("/+$", "") + "/");
        if (!base.username().isEmpty()
                || !base.password().isEmpty()
                || base.query() != null
                || base.fragment() != null) throw new IOException("请使用 HE 服务地址");
        byte[] hash =
                MessageDigest.getInstance("SHA-256")
                        .digest((base + "\n" + account).getBytes(StandardCharsets.UTF_8));
        cache =
                new File(
                        context.getCacheDir(),
                        "motion/" + Base64.encodeToString(hash, Base64.NO_WRAP | Base64.URL_SAFE));
    }

    private Request.Builder request(String path) {
        if (closed) throw new IllegalStateException("会话已关闭");
        Request.Builder builder =
                new Request.Builder().url(base.newBuilder().addPathSegments(path).build());
        if (!token.isEmpty()) builder.header("Authorization", "Bearer " + token);
        return builder;
    }

    private Response execute(Request.Builder builder) throws IOException {
        Response r = http.newCall(builder.build()).execute();
        if (r.isSuccessful() && r.body() != null) return r;
        r.close();
        throw new IOException(r.code() == 401 ? "请重新登录" : "HE 请求失败 HTTP " + r.code());
    }

    public void login(String user, String password) throws Exception {
        JSONObject body = new JSONObject().put("username", user).put("password", password);
        try (Response r =
                execute(
                        request("auth/login")
                                .post(
                                        RequestBody.create(
                                                body.toString(),
                                                MediaType.get("application/json"))))) {
            token = new JSONObject(r.body().string()).getString("access_token");
        }
    }

    public JSONArray catalog() throws Exception {
        try (Response r = execute(request(ROOT + "catalog"))) {
            return new JSONObject(r.body().string()).getJSONArray("skins");
        }
    }

    static void checkId(String id) throws IOException {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,180}")) throw new IOException("无效装束编号");
    }

    private File file(String id, String name, boolean audio) throws Exception {
        checkId(id);
        if (!name.matches("[\\p{L}\\p{N}_ -][\\p{L}\\p{N}_. -]{0,210}") || name.contains(".."))
            throw new IOException("无效素材名");
        String part = audio ? "voice/" : "";
        File folder = new File(cache, id + "/" + part);
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
            throw new IOException("无法创建缓存");
        File path = new File(folder, name);
        long age = System.currentTimeMillis() - path.lastModified();
        if (path.isFile() && path.length() > 0 && age >= 0 && age < TimeUnit.HOURS.toMillis(1))
            return path;
        File tmp = File.createTempFile("part", ".tmp", folder);
        try {
            try (Response r = execute(request(ROOT + id + "/files/" + part + name));
                    InputStream in = r.body().byteStream();
                    FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                long size = 0;
                for (int n; (n = in.read(buf)) != -1; ) {
                    if ((size += n) > 128L * 1024 * 1024) throw new IOException("素材过大");
                    out.write(buf, 0, n);
                }
                if (size == 0) throw new IOException("空素材");
            }
            if (!tmp.renameTo(path)) throw new IOException("无法保存缓存");
            return path;
        } finally {
            tmp.delete();
        }
    }

    static final class Scene {
        final String id;
        final File atlas, json;
        File mask, frame;
        final JSONObject data;
        final boolean pma;

        Scene(String id, File atlas, File json, JSONObject data, boolean pma) {
            this.id = id;
            this.atlas = atlas;
            this.json = json;
            this.data = data;
            this.pma = pma;
        }
    }

    Scene load(String id) throws Exception {
        checkId(id);
        JSONObject data;
        try (Response r = execute(request(ROOT + id + "/scene"))) {
            data = new JSONObject(r.body().string());
        }
        File atlas = file(id, "character.atlas", false);
        List<String> pages = new ArrayList<>();
        boolean pma = false, next = true;
        try (java.io.BufferedReader in =
                new java.io.BufferedReader(new java.io.FileReader(atlas))) {
            for (String line; (line = in.readLine()) != null; ) {
                line = line.trim();
                if (line.isEmpty()) {
                    next = true;
                    continue;
                }
                if (next) {
                    if (!line.endsWith(".png") || pages.size() >= 12)
                        throw new IOException("图集页格式异常");
                    pages.add(line);
                    next = false;
                }
                if (line.replace(" ", "").equals("pma:true")) pma = true;
            }
        }
        if (pages.isEmpty()) throw new IOException("图集为空");
        for (String page : pages) file(id, page, false);
        Scene scene = new Scene(id, atlas, file(id, "character.json", false), data, pma);
        JSONArray actions = data.optJSONArray("actions");
        for (int i = 0; actions != null && i < actions.length(); i++) {
            JSONObject prop = actions.getJSONObject(i).optJSONObject("object");
            if (prop != null && prop.has("layer")) {
                try {
                    scene.mask = file(id, "interaction-phone_mask.png", false);
                    scene.frame = file(id, "interaction-phone.png", false);
                } catch (IOException missing) {
                    scene.mask = null;
                }
                break;
            }
        }
        return scene;
    }

    File voice(String id, String file) throws Exception {
        return file(id, file, true);
    }

    public void cancel() {
        closed = true;
        token = "";
        http.dispatcher().cancelAll();
        http.connectionPool().evictAll();
    }
}

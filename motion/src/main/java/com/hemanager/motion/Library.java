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
import java.util.concurrent.TimeUnit;

/**
 * All paths are relative to one authenticated origin. Optional session persistence is isolated in
 * SessionVault.
 */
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
    private final String account;
    private final Context context;
    private volatile JSONObject backgrounds, backgroundNames;
    private volatile java.util.Map<String, String> installedNames =
            java.util.Collections.emptyMap();
    private volatile java.util.Map<String, String> revisions = java.util.Collections.emptyMap();

    interface Progress {
        void report(String label);
    }

    public static Library restore(Context context) throws Exception {
        JSONObject payload = SessionVault.open(context);
        if (payload == null) return null;
        Library lib = new Library(context, payload.getString("api"), payload.getString("account"));
        lib.token = payload.getString("access");
        return lib;
    }

    public void remember(boolean persist) throws Exception {
        if (!persist) SessionVault.clear(context);
        else if (!closed && !token.isEmpty())
            SessionVault.save(context, base.toString(), account, token);
    }

    public static void forget(Context context) {
        SessionVault.clear(context);
    }

    public android.content.SharedPreferences history() {
        return context.getSharedPreferences("library-" + cache.getName(), Context.MODE_PRIVATE);
    }

    private static final Object JOURNAL = new Object();

    public void setFavorite(String id, boolean enabled) {
        synchronized (JOURNAL) {
            android.content.SharedPreferences prefs = history();
            long at = Math.max(System.currentTimeMillis(), prefs.getLong("starAt." + id, 0) + 1);
            prefs.edit().putBoolean("star." + id, enabled).putLong("starAt." + id, at).apply();
        }
    }

    public void language(String code) {
        if (!"ja-JP".equals(code) && !"ko-KR".equals(code)) return;
        synchronized (JOURNAL) {
            long stamp =
                    Math.max(System.currentTimeMillis(), history().getLong("languageAt", 0) + 1);
            history().edit().putString("language", code).putLong("languageAt", stamp).apply();
        }
    }

    public void watched(String id, String scene) {
        synchronized (JOURNAL) {
            long now = System.currentTimeMillis();
            history()
                    .edit()
                    .putLong("seen." + id, now)
                    .putLong("seenAt." + id, now)
                    .putString("last." + id, scene)
                    .apply();
        }
    }

    public boolean syncViewer() throws Exception {
        android.content.SharedPreferences prefs = history();
        java.util.Map<String, ?> snapshot = prefs.getAll();
        JSONObject body = ViewerJournal.batch(snapshot);
        try (Response response =
                execute(
                        request("users/me/viewer/sync")
                                .post(
                                        RequestBody.create(
                                                body.toString(),
                                                MediaType.get("application/json"))))) {
            JSONObject result = new JSONObject(response.body().string());
            JSONObject stars = result.getJSONObject("stars");
            JSONObject seen = result.getJSONObject("history");
            JSONObject scenes = result.getJSONObject("scenes");
            synchronized (JOURNAL) {
                // Don't acknowledge a change made while this request was in flight.
                if (closed || !snapshot.equals(prefs.getAll())) return false;
                android.content.SharedPreferences.Editor out = prefs.edit();
                if (!Boolean.TRUE.equals(snapshot.get("viewer.migrated"))) {
                    // Keep an account-local, immutable copy for upgrade recovery.
                    java.util.Set<String> backup = new java.util.HashSet<>();
                    for (String field : snapshot.keySet()) {
                        if (field.startsWith("star.") && Boolean.TRUE.equals(snapshot.get(field))) {
                            backup.add(field.substring(5));
                        }
                    }
                    out.putStringSet("viewer.originalStars", backup);
                }
                for (String field : snapshot.keySet()) {
                    if (field.startsWith("star.")
                            || field.startsWith("starAt.")
                            || field.startsWith("seen.")
                            || field.startsWith("seenAt.")
                            || field.startsWith("last.")) out.remove(field);
                }
                for (java.util.Iterator<String> it = stars.keys(); it.hasNext(); ) {
                    String id = ViewerJournal.local(it.next());
                    if (id != null) out.putBoolean("star." + id, true);
                }
                for (java.util.Iterator<String> it = seen.keys(); it.hasNext(); ) {
                    String key = it.next(), id = ViewerJournal.local(key);
                    if (id == null) continue;
                    out.putLong("seen." + id, seen.getLong(key));
                    String scene = scenes.optString(key);
                    if (valid(scene)) out.putString("last." + id, scene);
                }
                String language = result.optString("language");
                if ("ja-JP".equals(language) || "ko-KR".equals(language))
                    out.putString("language", language).remove("languageAt");
                out.putBoolean("viewer.migrated", true).apply();
                return true;
            }
        }
    }

    public File cover(String id) throws IOException {
        checkId(id);
        return new File(cache, id + "/preview/cover-v3.png");
    }

    private static long visit(File root, boolean remove) {
        long bytes = 0;
        if (root.isDirectory()) {
            File[] children = root.listFiles();
            if (children != null) for (File child : children) bytes += visit(child, remove);
        } else bytes = root.length();
        if (remove && !root.delete() && root.exists() && !root.isDirectory()) return 0;
        return bytes;
    }

    public long cacheBytes() {
        return visit(cache, false);
    }

    public long outfitBytes(String id) {
        if (!valid(id)) return 0;
        return visit(new File(cache, id), false);
    }

    public void clearOutfit(String id) {
        if (valid(id)) visit(new File(cache, id), true);
    }

    public void clearCache() {
        visit(cache, true);
    }

    public static final class Expired extends IOException {
        Expired() {
            super("请重新登录");
        }
    }

    private volatile String token = "";
    private volatile boolean closed, expired;

    public boolean expired() {
        return expired;
    }

    public Library(Context context, String server, String account) throws Exception {
        this.context = context.getApplicationContext();
        this.account = account;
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
        return execute(builder, false);
    }

    private Response execute(Request.Builder builder, boolean largeFile) throws IOException {
        okhttp3.Call call = http.newCall(builder.build());
        if (largeFile) call.timeout().timeout(5, TimeUnit.MINUTES);
        Response r = call.execute();
        if (r.isSuccessful() && r.body() != null) return r;
        r.close();
        if (r.code() == 401) {
            expired = !token.isEmpty();
            throw new Expired();
        }
        throw new IOException("HE 请求失败 HTTP " + r.code());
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

    /** Only decoded paths below the three viewer asset roots may carry this session. */
    static void checkAsset(String path) throws IOException {
        if (!(path.startsWith("l2d/models/")
                || path.equals("bd2/spine/viewer")
                || path.startsWith("bd2/spine/char/")
                || path.startsWith("bd2/spine/cutscene/")
                || path.startsWith("bd2/spine/preview/release/standing/")
                || path.startsWith("bd2/spine/preview/release/cutscene/")
                || path.startsWith("bd2/spine/preview/cutscene/")
                || path.startsWith("bd2/spine/preview/guest/")
                || path.startsWith("bd2/spine/preview/guest-subtitles/")
                || path.startsWith("bd2/spine/preview/guest-audio/")))
            throw new IOException("资源路径无效");
        for (String part : path.split("/", -1)) {
            if (part.isEmpty()
                    || part.equals(".")
                    || part.equals("..")
                    || part.matches("(?s).*[\\\\:%?#\\p{Cntrl}].*"))
                throw new IOException("资源路径无效");
        }
    }

    public String document(String path, int mb) throws Exception {
        checkAsset(path);
        try (Response response = execute(request(path));
                InputStream in = response.body().byteStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) >= 0; ) {
                if (out.size() + n > (mb << 20)) throw new IOException("配置过大");
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        }
    }

    public interface TransferProgress {
        void report(long received, long total);
    }

    public File resource(String path, int mb, String digest) throws Exception {
        return resource(path, mb, digest, null);
    }

    public File resource(String path, int mb, String digest, TransferProgress progress)
            throws Exception {
        checkAsset(path);
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(path.getBytes(StandardCharsets.UTF_8));
        File folder = new File(cache, ".interactive");
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
            throw new IOException("无法创建缓存");
        File file = new File(folder, PreviewPack.digest(sha));
        if (fresh(file) && file.length() <= (mb << 20)) return file;
        File tmp = File.createTempFile("part", ".tmp", folder);
        try {
            sha.reset();
            try (Response response = execute(request(path), true);
                    InputStream in = response.body().byteStream();
                    FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                long size = 0, total = response.body().contentLength();
                for (int n; (n = in.read(buf)) >= 0; ) {
                    if (Thread.currentThread().isInterrupted())
                        throw new java.io.InterruptedIOException();
                    if ((size += n) > (mb << 20)) throw new IOException("素材过大");
                    if (digest != null) sha.update(buf, 0, n);
                    out.write(buf, 0, n);
                    if (progress != null && total > 0) progress.report(size, total);
                }
                if (size == 0 || digest != null && !digest.equals(PreviewPack.digest(sha)))
                    throw new IOException("素材校验失败");
            }
            if (closed || !tmp.renameTo(file)) throw new IOException("无法保存缓存");
            return file;
        } finally {
            tmp.delete();
        }
    }

    public String web(String route) {
        return webAddress(base, route);
    }

    static String webAddress(HttpUrl server, String route) {
        // HE Manager exposes the API directly on 8010 and the web frontend on 8011.
        HttpUrl.Builder url = server.newBuilder();
        if (server.port() == 8010) url.port(8011);
        return url.fragment(route).build().toString();
    }

    public JSONArray catalog() throws Exception {
        try (Response r = execute(request(ROOT + "catalog"))) {
            JSONObject result = new JSONObject(r.body().string());
            JSONArray rows = result.getJSONArray("skins");
            java.util.Map<String, String> next = new java.util.HashMap<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || !row.optBoolean("installed") || !valid(row.optString("id")))
                    continue;
                String digest = row.optString("preview");
                if (digest.matches("[a-f0-9]{64}")) next.put(row.optString("id"), digest);
            }
            // Readers on the three thumbnail workers must never see a half-built index.
            loadNames();
            backgroundNames = result.optJSONObject("backgroundNames");
            backgrounds = result.optJSONObject("backgrounds");
            revisions = next;
            return rows;
        }
    }

    private static void verifyImage(File tmp, int side) throws IOException {
        android.graphics.BitmapFactory.Options info = new android.graphics.BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(tmp.getPath(), info);

        if (info.outWidth <= 0
                || info.outHeight <= 0
                || info.outWidth > side
                || info.outHeight > side
                || !"image/jpeg".equals(info.outMimeType)) throw new IOException("预览尺寸无效");
    }

    public int importPreviews(InputStream in, JSONArray rows) throws Exception {
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (dynamic(row)) ids.add(row.optString("id"));
        }
        int count =
                PreviewPack.install(
                        in,
                        cache,
                        ids,
                        (file, side) -> {
                            if (closed || expired) throw new IOException("会话已关闭");
                            verifyImage(file, side);
                        });
        loadNames();
        return count;
    }

    private void loadNames() {
        java.util.Map<String, String> names = new java.util.TreeMap<>();
        File dir = new File(cache, ".imported");
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                if (!name.endsWith(".label") || file.length() > 150) continue;
                String key = name.substring(0, name.length() - 6);
                if (!PreviewPack.isMenu(key)) continue;
                try (java.io.DataInputStream in =
                        new java.io.DataInputStream(new java.io.FileInputStream(file))) {
                    names.put(key, in.readUTF());
                } catch (IOException ignored) {
                    // Optional label. A broken sidecar must not affect the gallery.
                }
            }
        }
        installedNames = names;
    }

    java.util.List<String> menuBackdrops() {
        java.util.Set<String> keys = new java.util.TreeSet<>(installedNames.keySet());
        keys.addAll(PreviewPack.backgrounds(backgrounds));
        java.util.List<String> menus = new java.util.ArrayList<>();
        for (String key : keys) if (PreviewPack.isMenu(key) && hasBackdrop(key)) menus.add(key);
        return menus;
    }

    String menuName(String key) {
        String name =
                remoteBackground(key)
                        ? PreviewPack.label(backgroundNames, key)
                        : installedNames.get(key);
        return name == null || name.isEmpty() ? "菜单背景 " + key.substring(5) : name;
    }

    private File imported(String group, String key) {
        return new File(cache, ".imported/" + group + "-" + key + ".jpg");
    }

    private boolean remoteBackground(String key) {
        JSONObject bg = backgrounds;
        return PreviewPack.isBackdrop(key)
                && bg != null
                && bg.optString(key).matches("[a-f0-9]{64}");
    }

    public boolean hasBackdrop(String key) {
        return PreviewPack.isBackdrop(key)
                && (remoteBackground(key) || imported("backgrounds", key).isFile());
    }

    public int previewCount() {
        return revisions.size();
    }

    public boolean hasRemoteCover(String id) {
        return revisions.containsKey(id);
    }

    private volatile JSONObject interactiveCovers = new JSONObject();

    public void refreshCovers() throws Exception {
        interactiveCovers = new JSONObject(document("l2d/models/.he-viewer-covers/index.json", 2));
    }

    public File thumbnail(String id) throws Exception {
        if (ViewerJournal.interactive(id))
            return image("interactive", id, interactiveCovers.optString(id), 512 * 1024);
        checkId(id);
        String rev = revisions.get(id);
        if (rev != null) {
            try {
                return image("covers", id, rev, 512 * 1024);
            } catch (Expired expired) {
                throw expired;
            } catch (IOException ignored) {
                // A missing preview should not prevent use of a previously viewed outfit.
            }
        }
        File local = imported("covers", id);
        return local.isFile() ? local : cover(id);
    }

    File backdrop(String key) throws Exception {
        if (!hasBackdrop(key)) throw new IOException("未提供该背景");
        File local = imported("backgrounds", key);
        JSONObject current = backgrounds;
        String digest = current == null ? "" : current.optString(key);
        if (!digest.matches("[a-f0-9]{64}")) return local;
        try {
            return image("backgrounds", key, digest, 2 * 1024 * 1024);
        } catch (Expired expired) {
            throw expired;
        } catch (IOException failure) {
            if (local.isFile() && !closed && !expired) return local;
            throw failure;
        }
    }

    // Only the authenticated catalog can opt in to previews. No addresses or file
    // paths come from its metadata. Keep thumbnails outside playable cache entries.
    private File image(String group, String id, String revision, int limit) throws Exception {
        if (closed || expired || !revision.matches("[a-f0-9]{64}")) throw new IOException("预览不可用");
        File dir = new File(cache, ".previews");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("预览目录不可用");
        File path = new File(dir, revision + ".jpg");
        if (path.isFile() && path.length() > 0 && path.length() <= limit) return path;
        File tmp = File.createTempFile("tile", ".tmp", dir);
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (Response r =
                            execute(
                                    request(
                                            group.equals("interactive")
                                                    ? "l2d/models/.he-viewer-covers/"
                                                            + revision
                                                            + ".jpg"
                                                    : ROOT + "previews/" + group + "/" + id));
                    InputStream input = r.body().byteStream();
                    FileOutputStream output = new FileOutputStream(tmp)) {
                int size = 0;
                byte[] buf = new byte[16384];
                for (int n; (n = input.read(buf)) != -1; ) {
                    if ((size += n) > limit || Thread.currentThread().isInterrupted())
                        throw new IOException("预览中断");
                    hash.update(buf, 0, n);
                    output.write(buf, 0, n);
                }
            }
            String actual = PreviewPack.digest(hash);
            if (!revision.equals(actual)) throw new IOException("预览已更新");
            verifyImage(tmp, group.equals("backgrounds") ? 2048 : 640);
            if (closed || expired || !tmp.renameTo(path)) throw new IOException("无法保存预览");
            return path;
        } finally {
            tmp.delete();
        }
    }

    public static boolean valid(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,180}");
    }

    public static boolean dynamic(JSONObject row) {
        return row != null
                && row.optBoolean("installed")
                && !row.optBoolean("still")
                && valid(row.optString("id"));
    }

    public static String resolve(JSONArray rows, String id, String scene) {
        JSONObject source = null, target = null;
        if (!valid(id) || scene != null && !valid(scene)) return null;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (!dynamic(row)) continue;
            if (id.equals(row.optString("id"))) source = row;
            if (scene != null && scene.equals(row.optString("id"))) target = row;
        }
        if (source == null) return null;
        if (scene == null || scene.equals(id)) return id;
        JSONArray list = source.optJSONArray("scenes");
        if (target != null && list != null)
            for (int j = 0; j < list.length(); j++)
                if (scene.equals(list.optString(j))) return scene;
        return null;
    }

    static void checkId(String id) throws IOException {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,180}")) throw new IOException("无效装束编号");
    }

    private File file(String id, String name, boolean audio) throws Exception {
        return file(id, name, audio, null);
    }

    private File file(String id, String name, boolean audio, Progress progress) throws Exception {
        checkId(id);
        if (!validFile(name)) throw new IOException("无效素材名");
        String part = audio ? "voice/" : "";
        File folder = new File(cache, id + "/" + part);
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory())
            throw new IOException("无法创建缓存");
        File path = new File(folder, name);
        if (fresh(path)) return path;
        return transfer(id, name, audio, progress, part, folder, path);
    }

    private static boolean fresh(File path) {
        long age = System.currentTimeMillis() - path.lastModified();
        return path.isFile() && path.length() > 0 && age >= 0 && age < TimeUnit.HOURS.toMillis(1);
    }

    private static boolean validFile(String name) {
        return name.matches("[\\p{L}\\p{N}_ -][\\p{L}\\p{N}_. -]{0,210}") && !name.contains("..");
    }

    AudioSource stream(String id, String name) throws IOException {
        checkId(id);
        if (!validFile(name)) throw new IOException("无效音轨");
        // Do not probe the server again when a non-Range host already supplied a full file.
        if (fresh(new File(cache, id + "/voice/" + name))) return null;
        return new AudioSource(http, request(ROOT + id + "/files/voice/" + name).build());
    }

    private File transfer(
            String id,
            String name,
            boolean audio,
            Progress progress,
            String part,
            File folder,
            File path)
            throws Exception {
        File tmp = File.createTempFile("part", ".tmp", folder);
        try {
            try (Response r = execute(request(ROOT + id + "/files/" + part + name), audio);
                    InputStream in = r.body().byteStream();
                    FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                long size = 0, last = android.os.SystemClock.elapsedRealtime();
                long total = r.body().contentLength();
                for (int n; (n = in.read(buf)) != -1; ) {
                    if ((size += n) > (audio ? 512L : 128L) * 1024 * 1024)
                        throw new IOException("素材过大");
                    out.write(buf, 0, n);
                    if (Thread.currentThread().isInterrupted())
                        throw new java.io.InterruptedIOException();
                    if (progress != null
                            && android.os.SystemClock.elapsedRealtime() - last >= 250) {
                        last = android.os.SystemClock.elapsedRealtime();
                        progress.report(
                                (name.endsWith("json") ? "骨骼" : "图集")
                                        + "  "
                                        + (total > 0
                                                ? size * 100 / total + "%"
                                                : size / 1024 + " KiB"));
                    }
                }
                if (size == 0 || total >= 0 && size != total) throw new IOException("素材下载不完整");
            }
            if (closed || !tmp.renameTo(path)) throw new IOException("无法保存缓存");
            return path;
        } finally {
            tmp.delete();
        }
    }

    static final class Scene {
        final String id;
        final File atlas, json;
        File mask, frame, prop;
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

    Scene load(String id, Progress progress) throws Exception {
        checkId(id);
        JSONObject data;
        try (Response r = execute(request(ROOT + id + "/scene"))) {
            data = new JSONObject(r.body().string());
        }
        File atlas = file(id, "character.atlas", false);
        AtlasPages pages;
        try (java.io.FileReader in = new java.io.FileReader(atlas)) {
            pages = new AtlasPages(in);
        }
        for (String page : pages.names) file(id, page, false, progress);
        Scene scene =
                new Scene(id, atlas, file(id, "character.json", false, progress), data, pages.pma);
        JSONArray actions = data.optJSONArray("actions");
        for (int i = 0; actions != null && i < actions.length(); i++) {
            JSONObject prop = actions.getJSONObject(i).optJSONObject("object");
            if (prop != null && !prop.has("layer") && scene.prop == null) {
                try {
                    scene.prop = file(id, "interaction-prop.png", false);
                } catch (IOException missing) {
                    break;
                }
            }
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

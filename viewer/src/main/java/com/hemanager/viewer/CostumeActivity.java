package com.hemanager.viewer;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.widget.*;

import com.hemanager.motion.AtlasPages;
import com.hemanager.motion.Library;
import com.hemanager.motion.LoadProgress;

import org.json.JSONObject;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Native, account-scoped downloads. WebGL can read only the files in the current scene. */
public final class CostumeActivity extends Activity {
    private record Request(Library client, JSONObject item) {}

    private static Request pending;

    static void open(Activity owner, Library client, JSONObject item) {
        pending = new Request(client, item);
        owner.startActivity(new Intent(owner, CostumeActivity.class));
    }

    private static final String BASE = "https://costume.invalid/";
    private Request request;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView stage;
    private TextView status, title;
    private int attempt;
    private boolean ready, failed;

    private TextView text(String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(0xffe7f0ff);
        view.setTextSize(15);
        int padding = Math.round(14 * getResources().getDisplayMetrics().density);
        view.setPadding(padding, padding, padding, padding);
        view.setBackgroundColor(0xb0101b29);
        return view;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        request = pending;
        pending = null;
        if (request == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xff0b111b);
        stage = new WebView(this);
        stage.setBackgroundColor(Color.TRANSPARENT);
        stage.getSettings().setJavaScriptEnabled(true);
        stage.getSettings().setAllowFileAccess(false);
        stage.getSettings().setAllowContentAccess(false);
        stage.getSettings().setBlockNetworkLoads(true);
        stage.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        root.addView(stage);
        status = text("");
        status.setOnClickListener(
                v -> {
                    if (failed) load();
                });
        root.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        LinearLayout bar = new LinearLayout(this);
        TextView back = text("‹ 图鉴");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        JSONObject item = request.item;
        title = text(item.optString("character") + " · " + item.optString("name"));
        title.setSingleLine(true);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView rotate = text("旋转");
        rotate.setOnClickListener(
                v ->
                        setRequestedOrientation(
                                getRequestedOrientation()
                                                == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                        : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
        bar.addView(rotate);
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        setContentView(root);
        load();
    }

    private void fail(int ticket) {
        if (ticket != attempt) return;
        failed = true;
        status.setVisibility(View.VISIBLE);
        status.setText("无法播放此模型 · 点此重试");
    }

    private void load() {
        int ticket = ++attempt;
        ready = failed = false;
        title.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        int section = request.item.optInt("section");
        String label = Games.SECTIONS[section];
        String mode = Games.MODES[section];
        status.setText(getString(R.string.costume_loading, label, 0));
        stage.setVisibility(View.INVISIBLE);
        LoadProgress progress =
                new LoadProgress(
                        percent ->
                                runOnUiThread(
                                        () -> {
                                            if (ticket == attempt && !failed && !ready)
                                                status.setText(
                                                        getString(
                                                                R.string.costume_loading,
                                                                label,
                                                                percent));
                                        }));
        worker.execute(
                () -> {
                    try {
                        Assets assets =
                                new Assets(
                                        request.client,
                                        request.item.getJSONObject("source"),
                                        mode,
                                        progress);
                        runOnUiThread(
                                () -> {
                                    if (ticket != attempt) return;
                                    stage.setWebViewClient(assets);
                                    stage.setWebChromeClient(
                                            new WebChromeClient() {
                                                @Override
                                                public void onReceivedTitle(
                                                        WebView view, String result) {
                                                    if (ticket != attempt || failed) return;
                                                    if ("failed".equals(result)) fail(ticket);
                                                    if ("ready".equals(result) && !ready) {
                                                        ready = true;
                                                        title.setVisibility(View.INVISIBLE);
                                                        status.setVisibility(View.GONE);
                                                        request.client.watched(
                                                                request.item.optString("id"), mode);
                                                    }
                                                }
                                            });
                                    stage.setVisibility(View.VISIBLE);
                                    stage.loadUrl(BASE + "index.html");
                                    stage.postDelayed(
                                            () -> {
                                                if (!ready) fail(ticket);
                                            },
                                            20000);
                                });
                    } catch (Exception ex) {
                        runOnUiThread(() -> fail(ticket));
                    }
                });
    }

    @Override
    protected void onPause() {
        if (stage != null) stage.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (stage != null) stage.onResume();
    }

    @Override
    protected void onDestroy() {
        attempt++;
        worker.shutdownNow();
        if (stage != null) {
            ((ViewGroup) stage.getParent()).removeView(stage);
            stage.destroy();
        }
        super.onDestroy();
    }

    private final class Assets extends WebViewClient {
        private final Map<String, File> files = new HashMap<>();
        private final byte[] config;
        private final String runtime;

        Assets(Library client, JSONObject source, String mode, LoadProgress progress)
                throws Exception {
            runtime = source.getString("runtime");
            if (!runtime.equals("4.1") && !runtime.equals("4.2")) throw new IOException();
            boolean skill = mode.equals("cutscene");
            String prefix =
                    runtime.equals("4.2")
                            ? "bd2/spine/preview/release/" + mode + "/"
                            : "bd2/spine/" + (skill ? "cutscene/" : "char/");
            String atlasPath = Playback.path(source.getString("atlas_url"), prefix);
            String modelPath = Playback.path(source.getString("skeleton_url"), prefix);
            String folder = atlasPath.substring(0, atlasPath.lastIndexOf('/') + 1);
            boolean json = modelPath.endsWith(".json");
            if (!folder.equals(modelPath.substring(0, modelPath.lastIndexOf('/') + 1))
                    || !atlasPath.endsWith(".atlas")
                    || !(json || modelPath.endsWith(".skel"))) throw new IOException();
            JSONObject options =
                    new JSONObject()
                            .put("skill", skill)
                            .put("json", json)
                            .put("strict", "r18".equals(source.optString("edition")))
                            .put("aliases", source.optJSONObject("animation_aliases"));
            if (skill && !source.isNull("timeline_url")) {
                String timeline =
                        Playback.path(
                                source.getString("timeline_url"),
                                runtime.equals("4.2") ? prefix : "bd2/spine/preview/cutscene/");
                try {
                    options.put("timeline", new JSONObject(client.document(timeline, 4)));
                } catch (IOException | org.json.JSONException ignored) {
                    /* legacy cut clips */
                }
            }
            progress.configured();
            File atlas = GuestRig.Files.fetch(client, atlasPath, 4, progress, 5);
            files.put("model.atlas", atlas);
            AtlasPages pages;
            try (Reader in = new InputStreamReader(new FileInputStream(atlas), "UTF-8")) {
                pages = new AtlasPages(in);
            }
            options.put("pma", pages.pma);
            config = Playback.bytes("window.costume=" + options);
            files.put(
                    json ? "model.json" : "model.skel",
                    GuestRig.Files.fetch(client, modelPath, 48, progress, 25));
            long pixels = 0;
            for (String name : pages.names) {
                File file =
                        GuestRig.Files.fetch(
                                client,
                                folder + Playback.safe(name),
                                48,
                                progress,
                                50.0 / pages.names.size());
                if ((pixels += Playback.pixels(file)) > 64L << 20) throw new IOException();
                files.put(name, file);
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            String url = req.getUrl().toString();
            if (url.startsWith(BASE)) {
                String name = req.getUrl().getLastPathSegment();
                if (name == null) return missing();
                try {
                    String mime =
                            name.endsWith(".html")
                                    ? "text/html"
                                    : name.endsWith(".js")
                                            ? "application/javascript"
                                            : name.endsWith(".png")
                                                    ? "image/png"
                                                    : name.endsWith(".atlas")
                                                            ? "text/plain"
                                                            : "application/octet-stream";
                    InputStream in;
                    if (name.equals("config.js")) in = new ByteArrayInputStream(config);
                    else if (name.equals("runtime.js"))
                        in =
                                getAssets()
                                        .open(
                                                "Costume/"
                                                        + (runtime.equals("4.1")
                                                                ? "spine41.js"
                                                                : "spine42.js"));
                    else if (name.equals("index.html") || name.equals("player.js"))
                        in = getAssets().open("Costume/" + name);
                    else if (files.containsKey(name)) in = new FileInputStream(files.get(name));
                    else return missing();
                    return new WebResourceResponse(mime, null, in);
                } catch (IOException ignored) {
                }
            }
            return missing();
        }

        private WebResourceResponse missing() {
            return new WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    404,
                    "Not Found",
                    Collections.emptyMap(),
                    new ByteArrayInputStream(new byte[0]));
        }
    }
}

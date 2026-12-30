package com.hemanager.motion;

import android.os.SystemClock;
import android.util.Log;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData;
import com.badlogic.gdx.utils.JsonValue;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;

/** Prepare one scene at a time. The GL thread uploads at most one atlas page per frame. */
final class RigLoader {
    // A transition and its target share one percentage, even when one rig is in memory.
    enum Step {
        OUTFIT("正在载入装束", 0, 100),
        SWITCH("正在切换场景", 0, 100),
        TARGET("正在切换场景", 0, 75),
        BRIDGE("正在切换场景", 75, 100),
        LENS("正在载入透镜", 0, 100);

        final String title;
        final int start, end;

        Step(String title, int start, int end) {
            this.title = title;
            this.start = start;
            this.end = end;
        }

        String label(int percent) {
            return title + " · " + (start + (end - start) * percent / 100) + "%";
        }
    }

    interface Failure {
        void accept(Exception error);
    }

    interface Callback {
        void ready(Rig rig);
    }

    private final Library library;
    private final ExecutorService io;
    private final MotionActivity owner;
    private final java.util.LinkedHashMap<String, Rig> recent = new java.util.LinkedHashMap<>();
    private final boolean sync;
    private final long budget;
    private long retained;
    private java.util.concurrent.Future<?> pendingTask;

    static long cacheBudget(long available, long threshold, boolean low) {
        // Reserve headroom for a target atlas, a cut and decode buffers under pressure.
        long mib = 1024L * 1024;
        long headroom = Math.max(0, available - threshold);
        return low || headroom < 256 * mib ? 0 : Math.min(128 * mib, headroom / 8);
    }

    long retainedBytes() {
        return retained;
    }

    private volatile Pending prepared;
    private volatile boolean closed;
    private volatile int generation;

    private static final class Pending {
        final Library.Scene scene;
        final TextureAtlasData pages;
        final ArrayList<TextureData> sources = new ArrayList<>();
        final JsonValue json;
        final Callback callback;
        final Failure failed;
        final boolean cut;
        final LoadProgress progress;
        int next;

        Pending(Library.Scene scene, boolean cut, Callback callback, Failure failed, LoadProgress progress)
                throws java.io.IOException {
            this.failed = failed;
            this.progress = progress;
            this.scene = scene;
            this.cut = cut;
            this.callback = callback;
            FileHandle atlas = new FileHandle(scene.atlas);
            pages = new TextureAtlasData(atlas, atlas.parent(), false);
            json = SkeletonReader.read(scene.json);
            try {
                for (TextureAtlasData.Page page : pages.getPages()) {
                    if (Thread.currentThread().isInterrupted())
                        throw new java.util.concurrent.CancellationException();
                    TextureData data =
                            TextureData.Factory.loadFromFile(
                                    page.textureFile, page.format, page.useMipMaps);
                    sources.add(data);
                    if (!data.isPrepared()) data.prepare();
                }
            } catch (RuntimeException | OutOfMemoryError e) {
                free();
                throw e;
            }
        }

        void free() {
            for (TextureData data : sources) if (data.isPrepared()) data.consumePixmap().dispose();
            for (TextureAtlasData.Page page : pages.getPages())
                if (page.texture != null) page.texture.dispose();
        }
    }

    RigLoader(MotionActivity owner, Library library, ExecutorService io) {
        this.owner = owner;
        this.library = library;
        this.io = io;
        sync = owner.mode().equals("sync");
        android.app.ActivityManager am =
                (android.app.ActivityManager)
                        owner.getSystemService(android.content.Context.ACTIVITY_SERVICE);
        var memory = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(memory);
        budget =
                cacheBudget(
                        memory.availMem,
                        memory.threshold,
                        memory.lowMemory
                                || sync
                                || owner.mode().equals("async")
                                || am.isLowRamDevice());
        Log.i("HEMotion", "cache budget=" + budget);
    }

    // Only keep previously displayed scenes during this one playback session.
    // A small LRU bounds inactive atlas memory and removes re-uploads on A/B swaps.
    void recycle(Rig rig) {
        rig.state.clearListeners();
        long bytes = rig.textureBytes();
        if (bytes > budget) {
            rig.dispose();
            return;
        }
        Rig old = recent.put(rig.scene.id, rig);
        if (old != null) {
            retained -= old.textureBytes();
            old.dispose();
        }
        retained += bytes;
        while (retained > budget) {
            Rig first = recent.remove(recent.keySet().iterator().next());
            retained -= first.textureBytes();
            first.dispose();
        }
    }

    void trim() {
        if (retained > 0) Log.i("HEMotion", "trim atlasBytes=" + retained);
        for (Rig rig : recent.values()) rig.dispose();
        retained = 0;
        recent.clear();
    }

    synchronized void request(String id, Step step, Callback callback, Failure failed) {
        if (closed || io.isShutdown()) return;
        int ticket = ++generation;
        if (pendingTask != null) pendingTask.cancel(true);
        pendingTask = null;
        boolean cut = step == Step.BRIDGE;
        if (prepared != null) {
            prepared.free();
            prepared = null;
        }
        Rig hit = recent.remove(id);
        if (hit != null) {
            retained -= hit.textureBytes();
            hit.rewind(cut);
            owner.progress("");
            callback.ready(hit);
            return;
        }
        owner.progress(step.label(0));
        LoadProgress progress =
                new LoadProgress(
                        percent -> {
                            synchronized (RigLoader.this) {
                                if (!closed && generation == ticket)
                                    owner.progress(step.label(percent));
                            }
                        });
        pendingTask =
                io.submit(
                        () -> {
                            try {
                                long start = SystemClock.elapsedRealtime();
                                Library.Scene scene = library.load(id, progress);
                                if (closed
                                        || ticket != generation
                                        || Thread.currentThread().isInterrupted()) return;
                                long fetched = SystemClock.elapsedRealtime();
                                if (sync) {
                                    // QA reference: same files and rig, synchronous GL-thread
                                    // loading.
                                    owner.postRunnable(
                                            () -> {
                                                if (closed || ticket != generation) return;
                                                try {
                                                    long gl = SystemClock.elapsedRealtime();
                                                    JsonValue json =
                                                            SkeletonReader.read(scene.json);
                                                    callback.ready(
                                                            new Rig(
                                                                    scene,
                                                                    syncAtlas(scene),
                                                                    json,
                                                                    cut));
                                                    Log.i(
                                                            "HEMotion",
                                                            "syncGlMs="
                                                                    + (SystemClock.elapsedRealtime()
                                                                            - gl));
                                                } catch (Exception e) {
                                                    failed.accept(e);
                                                }
                                            });
                                    return;
                                }
                                Pending next = new Pending(scene, cut, callback, failed, progress);
                                progress.part(5).finish();
                                long decoded = 0;
                                for (TextureData data : next.sources)
                                    decoded += 4L * data.getWidth() * data.getHeight();
                                Log.i("HEMotion", "decodedBytes=" + decoded);
                                Log.i(
                                        "HEMotion",
                                        "fetchMs="
                                                + (fetched - start)
                                                + " prepareMs="
                                                + (SystemClock.elapsedRealtime() - fetched));
                                synchronized (this) {
                                    if (closed || ticket != generation) next.free();
                                    else prepared = next;
                                }
                            } catch (Exception | OutOfMemoryError problem) {
                                Exception e =
                                        problem instanceof Exception error
                                                ? error
                                                : new java.io.IOException("内存不足");
                                owner.postRunnable(
                                        () -> {
                                            if (!closed && generation == ticket) {
                                                owner.progress("");
                                                failed.accept(e);
                                            }
                                        });
                            }
                        });
    }

    private static TextureAtlas syncAtlas(Library.Scene scene) {
        FileHandle file = new FileHandle(scene.atlas);
        TextureAtlasData atlas = new TextureAtlasData(file, file.parent(), false);
        try {
            for (var page : atlas.getPages())
                page.texture =
                        new AtlasTexture(
                                page,
                                TextureData.Factory.loadFromFile(
                                        page.textureFile, page.format, page.useMipMaps));
            return AtlasTexture.pack(atlas);
        } catch (RuntimeException | OutOfMemoryError e) {
            for (var page : atlas.getPages()) if (page.texture != null) page.texture.dispose();
            throw e;
        }
    }

    void pump() throws Exception {
        Pending p = prepared;
        if (p == null) return;
        try {
            if (p.next < p.sources.size()) {
                TextureAtlasData.Page page = p.pages.getPages().get(p.next);
                long gl = System.nanoTime();
                page.texture = new AtlasTexture(page, p.sources.get(p.next++));
                page.texture.setFilter(page.minFilter, page.magFilter);
                page.texture.setWrap(page.uWrap, page.vWrap);
                p.progress.part(4.0 / p.sources.size()).finish();
                Log.i("HEMotion", "uploadUs=" + (System.nanoTime() - gl) / 1000);
                return;
            }
            prepared = null;
            TextureAtlas atlas = AtlasTexture.pack(p.pages);
            long start = SystemClock.elapsedRealtime();
            Rig rig = new Rig(p.scene, atlas, p.json, p.cut);
            Log.i(
                    "HEMotion",
                    "rig setupMs="
                            + (SystemClock.elapsedRealtime() - start)
                            + " bones="
                            + rig.skeleton.getBones().size
                            + " slots="
                            + rig.skeleton.getSlots().size
                            + " pma="
                            + rig.scene.pma
                            + " viewport="
                            + rig.frame.w()
                            + "x"
                            + rig.frame.h()
                            + " center="
                            + (rig.frame.x() + rig.frame.w() / 2)
                            + ","
                            + (rig.frame.y() + rig.frame.h() / 2));
            owner.progress("");
            p.callback.ready(rig);
        } catch (Exception | OutOfMemoryError problem) {
            Exception e =
                    problem instanceof Exception error ? error : new java.io.IOException("内存不足");
            if (prepared == p) {
                prepared = null;
                p.free();
            }
            owner.progress("");
            p.failed.accept(e);
        }
    }

    synchronized void dispose() {
        closed = true;
        if (pendingTask != null) pendingTask.cancel(true);
        trim();
        if (prepared != null) {
            prepared.free();
            prepared = null;
        }
    }
}

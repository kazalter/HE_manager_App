package com.hemanager.viewer;

import static com.hemanager.viewer.Playback.*;

import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.hemanager.motion.Library;

import org.json.*;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/**
 * Playback has one voice and one effects channel. Resolve subtitles only after decoding succeeds.
 */
final class SceneAudio {
    record Clip(String path, String subtitle, String digest, boolean loop) {}

    private final Library client;
    private final InteractiveActivity owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decode = Executors.newFixedThreadPool(2);
    private final ExecutorService preload = Executors.newSingleThreadExecutor();
    private Future<?> warming;
    private final MediaPlayer[] active = new MediaPlayer[2];
    private final int[] ticket = new int[2];
    private boolean paused, muted, closed, holding;
    private long frozen, skipped;
    volatile String language;
    JSONObject data = new JSONObject(), subtitles = new JSONObject();
    private String caption = "";

    SceneAudio(InteractiveActivity activity) {
        owner = activity;
        client = activity.client;
        language = client.history().getString("language", "ja-JP");
        muted = client.history().getBoolean("interactive-muted", false);
    }

    private static void append(
            List<Clip> out, JSONObject subtitles, String hash, boolean voice, boolean loop) {
        if (!hash.matches("[0-9a-f]{64}")) return;
        for (Clip clip : out) if (hash.equals(clip.digest)) return;
        out.add(
                new Clip(
                        "bd2/spine/preview/guest-audio/" + hash + ".ogg",
                        voice ? subtitles.optString(hash) : "",
                        hash,
                        loop));
    }

    static List<Clip> resolve(
            JSONObject events,
            JSONObject subtitles,
            String name,
            boolean voice,
            String language,
            boolean held,
            boolean repeating) {
        List<Clip> result = new ArrayList<>();
        if (name.isEmpty()) return result;
        JSONObject entry = obj(events, name);
        if (voice) {
            for (String code :
                    language.equals("ja-JP")
                            ? new String[] {"ja-JP", "ko-KR"}
                            : new String[] {"ko-KR", "ja-JP"}) {
                JSONObject other =
                        obj(
                                events,
                                "event:/Voices/" + name + (code.equals("ja-JP") ? "_JP" : "_KR"));
                boolean loop =
                        held && (repeating || flag(entry.has("loop") ? entry : other, "loop"));
                int start = result.size();
                for (String hash :
                        new String[] {
                            obj(entry, "languages").optString(code),
                            obj(other, "languages").optString(code),
                            other.optString("file")
                        }) {
                    append(result, subtitles, hash, true, loop);
                    if (result.size() > start) break;
                }
                if (code.equals("ko-KR"))
                    append(
                            result,
                            subtitles,
                            entry.optString("file"),
                            true,
                            held && (repeating || flag(entry, "loop")));
            }
        } else {
            for (String hash :
                    new String[] {
                        obj(entry, "languages").optString(language),
                        obj(entry, "languages").optString("ko-KR"),
                        entry.optString("file")
                    }) {
                append(result, subtitles, hash, false, held && (repeating || flag(entry, "loop")));
                if (!result.isEmpty()) break;
            }
        }
        return result;
    }

    private List<Clip> cues(JSONObject p, String phase, int index, int channel, boolean repeat) {
        JSONObject row = obj(obj(data, "points"), p.optInt("group") + ":" + p.optInt("id"));
        String kind = channel == 0 ? "Voice" : "FX";
        boolean auto =
                phase.startsWith("longPress") && flag(row, "isLongPress" + kind + "AutoIndex");
        int offset = auto ? 0 : index;
        String name = list(row, phase + kind + "Name").optString(offset, "");
        if (name.isEmpty()) return Collections.emptyList();
        if (auto) name += String.format(Locale.US, "_%02d", index + 1);
        boolean loop = phase.equals("longPressLoop");
        boolean repeating =
                loop
                        && list(row, "isLoopLongPressLoop" + (channel == 0 ? "Voice" : "Fx"))
                                        .optInt(offset)
                                == 1;
        boolean byAnimation = loop && flag(obj(p, "hold"), "repeatAudioOnLoop");
        if (repeat && !(repeating && byAnimation)) return Collections.emptyList();
        boolean held =
                !byAnimation && (loop || flag(p, "drag") && phase.equals("sound") && index == 0);
        return resolve(
                obj(data, "events"), subtitles, name, channel == 0, language, held, repeating);
    }

    void play(JSONObject point, String phase, int index, boolean repeat) {
        if (index < 0) return;
        boolean loop = phase.equals("longPressLoop");
        List<Clip> voice = cues(point, phase, index, 0, repeat),
                fx = cues(point, phase, index, 1, repeat);
        if (voice.isEmpty() && fx.isEmpty()) {
            if (loop && flag(point, "stopPreviousAudioOnLoop") && !repeat) stop();
            return;
        }
        play(voice, fx, loop, repeat);
    }

    void gauge(JSONObject row) {
        JSONObject events = obj(data, "events");
        play(
                resolve(
                        events,
                        subtitles,
                        row.optString("VoiceSoundEventName"),
                        true,
                        language,
                        false,
                        false),
                resolve(
                        events,
                        subtitles,
                        row.optString("SFXSoundEventName"),
                        false,
                        language,
                        false,
                        false),
                false,
                false);
    }

    void single(Clip clip) {
        play(Collections.singletonList(clip), Collections.emptyList(), false, false);
    }

    void warm(List<JSONObject> points) {
        List<Clip> queue = new ArrayList<>();
        for (JSONObject p : points) {
            int count =
                    Math.max(
                            1,
                            Math.max(
                                    list(p, "destinations").length(),
                                    list(p, "animations").length() + 1));
            for (String phase :
                    new String[] {
                        "sound", "soundMotion", "longPressLoop", "longPressSuccess", "longPressFail"
                    })
                for (int i = 0; i < count; i++)
                    for (int c = 0; c < 2; c++) {
                        List<Clip> options = cues(p, phase, i, c, false);
                        if (!options.isEmpty()) queue.add(options.get(0));
                    }
        }
        prepare(queue);
    }

    synchronized void prepare(Collection<Clip> queue) {
        if (closed) return;
        if (warming != null) warming.cancel(true);
        warming =
                preload.submit(
                        () -> {
                            Set<String> seen = new HashSet<>();
                            for (Clip c : queue) {
                                if (Thread.currentThread().isInterrupted()) return;
                                if (seen.add(c.path))
                                    try {
                                        client.resource(c.path, 32, c.digest);
                                    } catch (Exception ignored) {
                                    }
                            }
                        });
    }

    private long time() {
        return (paused ? frozen : SystemClock.elapsedRealtime()) - skipped;
    }

    private void play(List<Clip> voice, List<Clip> fx, boolean loop, boolean repeat) {
        if (voice.isEmpty() && fx.isEmpty()) return;
        main.post(
                () -> {
                    if (closed || repeat && !holding) return;
                    if (!repeat) {
                        stopNow();
                        holding = loop;
                        for (Clip clip : voice) holding |= clip.loop;
                        for (Clip clip : fx) holding |= clip.loop;
                    }
                    long start = time();
                    if (!voice.isEmpty()) start(0, voice, start);
                    if (!fx.isEmpty()) start(1, fx, start);
                });
    }

    private void start(int channel, List<Clip> options, long start) {
        clear(channel);
        int generation = ticket[channel];
        decode.submit(
                () -> {
                    for (Clip c : options) {
                        if (Thread.currentThread().isInterrupted()) return;
                        MediaPlayer player = new MediaPlayer();
                        try {
                            File file = client.resource(c.path, 32, c.digest);
                            player.setDataSource(file.getPath());
                            player.prepare();
                            player.setLooping(c.loop);
                            main.post(
                                    () -> {
                                        int elapsed = (int) Math.max(0, time() - start);
                                        int duration = player.getDuration();
                                        if (closed
                                                || generation != ticket[channel]
                                                || duration <= 0
                                                || !c.loop && elapsed >= duration) {
                                            player.release();
                                            return;
                                        }
                                        active[channel] = player;
                                        player.setOnCompletionListener(
                                                p -> {
                                                    if (active[channel] == p) clear(channel);
                                                });
                                        player.setOnErrorListener(
                                                (p, what, extra) -> {
                                                    if (active[channel] == p) clear(channel);
                                                    return true;
                                                });
                                        if (elapsed > 60) player.seekTo(elapsed % duration);
                                        player.setVolume(muted ? 0 : 1, muted ? 0 : 1);
                                        if (!paused) player.start();
                                        if (channel == 0) {
                                            caption = c.subtitle;
                                            captions();
                                        }
                                    });
                            return;
                        } catch (Exception ignored) {
                            player.release();
                        }
                    }
                    main.post(
                            () -> {
                                if (!closed && ticket[channel] == generation)
                                    owner.notice("部分互动声音未能载入");
                            });
                });
    }

    void captions() {
        String line = owner.captions ? caption : "";
        owner.caption.setText(line);
        owner.caption.setVisibility(
                line.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        if (owner.getPackageName().endsWith(".qa") && !line.isEmpty())
            android.util.Log.d("HEStage", "subtitle displayed");
    }

    void mute(boolean value) {
        muted = value;
        for (MediaPlayer p : active) if (p != null) p.setVolume(muted ? 0 : 1, muted ? 0 : 1);
    }

    void pause(boolean value) {
        if (paused == value) return;
        if (value) frozen = SystemClock.elapsedRealtime();
        else skipped += SystemClock.elapsedRealtime() - frozen;
        paused = value;
        for (MediaPlayer p : active)
            if (p != null) {
                if (value) p.pause();
                else p.start();
            }
    }

    private void clear(int channel) {
        ticket[channel]++;
        if (active[channel] != null) active[channel].release();
        active[channel] = null;
        if (channel == 0) {
            caption = "";
            captions();
        }
    }

    private void stopNow() {
        clear(0);
        clear(1);
        holding = false;
    }

    void stop() {
        main.post(this::stopNow);
    }

    void endLoop() {
        main.post(
                () -> {
                    if (holding) stopNow();
                });
    }

    synchronized void close() {
        closed = true;
        stopNow();
        decode.shutdownNow();
        preload.shutdownNow();
    }
}

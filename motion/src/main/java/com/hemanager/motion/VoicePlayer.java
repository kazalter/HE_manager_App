package com.hemanager.motion;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.concurrent.ExecutorService;

/**
 * Main-thread audio focus, seek and subtitle clock. File transfers never touch a released player.
 */
final class VoicePlayer {
    interface Host {
        void caption(String text);

        void audioNotice(String text);

        void track(String scene, boolean playing, int position, int duration);
    }

    private final Host host;
    private final Context context;
    private final android.content.BroadcastReceiver noisy =
            new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context c, android.content.Intent event) {
                    if (!AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(event.getAction())) return;
                    if (manual) pause(true);
                    else stop();
                }
            };
    private final Library library;
    private final ExecutorService io;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager manager;
    private MediaPlayer player;
    private AudioSource source;
    private int generation;
    private String manualScene;
    private java.util.concurrent.Future<?> transfer;
    private boolean ready, paused, manual, focus, foreground;
    private long last;
    private float captionLeft, speed = 1, volume = 1;
    private final AudioManager.OnAudioFocusChangeListener listener =
            change -> {
                if (change < 0) main.post(this::stop);
            };

    VoicePlayer(Context context, Host host, Library library, ExecutorService io) {
        this.host = host;
        this.context = context;
        this.library = library;
        this.io = io;
        manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
    }

    void foreground(boolean value) {
        if (foreground == value) return;
        foreground = value;
        if (value) {
            var filter = new android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (android.os.Build.VERSION.SDK_INT >= 33)
                context.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(noisy, filter);
        } else {
            context.unregisterReceiver(noisy);
            stop();
        }
    }

    void options(float speed, float volume) {
        this.speed = speed;
        this.volume = volume;
        if (ready && player != null) {
            player.setVolume(volume, volume);
            if (!paused) applySpeed();
        }
    }

    private void applySpeed() {
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
        } catch (RuntimeException unsupported) {
            Log.w("HEMotion", "Audio speed unsupported");
        }
    }

    void stop() {
        generation++;
        main.removeCallbacks(clock);
        if (transfer != null) {
            transfer.cancel(true);
            transfer = null;
        }
        ready = false;
        paused = false;
        if (source != null) {
            source.close();
            source = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        if (focus) {
            manager.abandonAudioFocus(listener);
            focus = false;
        }
        if (manual) host.track(null, false, 0, 0);
        manualScene = null;
        manual = false;
        captionLeft = 0;
        host.caption("");
    }

    void pause(boolean value) {
        paused = value;
        last = SystemClock.elapsedRealtime();
        if (!ready || player == null) return;
        if (value) player.pause();
        else {
            applySpeed();
            player.start();
        }
        updateTrack();
    }

    boolean paused() {
        return paused;
    }

    void skip(int delta) {
        if (ready && player != null)
            seek(Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition() + delta)));
    }

    void seek(int millis) {
        if (ready && player != null) player.seekTo(millis);
    }

    private void updateTrack() {
        if (ready && manual)
            host.track(
                    manualScene,
                    !paused,
                    player.getCurrentPosition(),
                    Math.max(1, player.getDuration()));
    }

    private final Runnable clock =
            new Runnable() {
                public void run() {
                    long now = SystemClock.elapsedRealtime();
                    if (!paused && captionLeft > 0) {
                        captionLeft -= (now - last) * speed;
                        if (captionLeft <= 0) host.caption("");
                    }
                    last = now;
                    updateTrack();
                    if (ready && manual || captionLeft > 0) main.postDelayed(this, 200);
                }
            };

    private void caption(String text) {
        host.caption(text);
        captionLeft = text.isEmpty() ? 0 : Math.max(3500, 160 * text.length());
        last = SystemClock.elapsedRealtime();
        main.removeCallbacks(clock);
        clock.run();
    }

    void play(String id, String file, String text, boolean track) {
        if (!foreground || io.isShutdown()) return;
        stop();
        int ticket = generation;
        manual = track;
        manualScene = track ? id : null;
        if (file.isEmpty() || !track && volume == 0) {
            caption(text);
            return;
        }
        if (track) host.audioNotice("正在准备音轨…");
        transfer =
                io.submit(
                        () -> {
                            try {
                                AudioSource stream = track ? library.stream(id, file) : null;
                                boolean ranged = stream != null && stream.open();
                                if (Thread.currentThread().isInterrupted()) {
                                    if (stream != null) stream.close();
                                    return;
                                }
                                File local = ranged ? null : library.voice(id, file);
                                main.post(
                                        () -> {
                                            if (ticket != generation || !foreground) {
                                                if (stream != null) stream.close();
                                                return;
                                            }
                                            try {
                                                player = new MediaPlayer();
                                                if (ranged) {
                                                    source = stream;
                                                    player.setDataSource(source);
                                                } else player.setDataSource(local.getPath());
                                                player.setOnPreparedListener(
                                                        mp -> {
                                                            if (mp != player || !foreground) return;
                                                            focus =
                                                                    manager.requestAudioFocus(
                                                                                    listener,
                                                                                    AudioManager
                                                                                            .STREAM_MUSIC,
                                                                                    track
                                                                                            ? AudioManager
                                                                                                    .AUDIOFOCUS_GAIN
                                                                                            : AudioManager
                                                                                                    .AUDIOFOCUS_GAIN_TRANSIENT)
                                                                            == AudioManager
                                                                                    .AUDIOFOCUS_REQUEST_GRANTED;
                                                            if (!focus) {
                                                                unavailable(ticket, text);
                                                                return;
                                                            }
                                                            ready = true;
                                                            mp.setVolume(volume, volume);
                                                            if (!paused) {
                                                                applySpeed();
                                                                mp.start();
                                                            }
                                                            // Real audio has start/end callbacks.
                                                            // Only text-only cues
                                                            // use an estimated reading time. Long
                                                            // manual lines are summaries.
                                                            if (manual) caption(text);
                                                            else host.caption(text);
                                                            Log.i(
                                                                    "HEMotion",
                                                                    "voice ready manual=" + manual);
                                                        });
                                                player.setOnSeekCompleteListener(
                                                        mp -> {
                                                            if (mp == player) updateTrack();
                                                        });
                                                player.setOnCompletionListener(
                                                        mp -> {
                                                            if (mp == player) {
                                                                if (manual) stop();
                                                                else {
                                                                    host.caption("");
                                                                    ready = false;
                                                                    player.release();
                                                                    player = null;
                                                                    if (focus)
                                                                        manager.abandonAudioFocus(
                                                                                listener);
                                                                    focus = false;
                                                                }
                                                            }
                                                        });
                                                player.setOnErrorListener(
                                                        (mp, what, extra) -> {
                                                            unavailable(ticket, text);
                                                            return true;
                                                        });
                                                player.prepareAsync();
                                            } catch (Exception failure) {
                                                unavailable(ticket, text);
                                            }
                                        });
                            } catch (Exception failure) {
                                main.post(() -> unavailable(ticket, text));
                            }
                        });
    }

    private void unavailable(int ticket, String text) {
        if (ticket != generation) return;
        stop();
        if (text.isEmpty()) host.audioNotice("音轨暂不可用");
        else caption(text);
    }
}

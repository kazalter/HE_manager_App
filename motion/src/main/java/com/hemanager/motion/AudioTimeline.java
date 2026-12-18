package com.hemanager.motion;

import com.esotericsoftware.spine.Animation;
import com.esotericsoftware.spine.AnimationState.TrackEntry;

/** A long camera clip is authored on top of the short idle. Audio owns its playhead. */
final class AudioTimeline {
    record Sample(String scene, int positionMs, int durationMs, float rate, long atNanos) {
        float seconds(long now) {
            // Limit prediction if the host stops reporting samples (buffering or suspension).
            long elapsed = Math.min(250000000L, Math.max(0L, now - atNanos));
            return Math.min(durationMs / 1000f, positionMs / 1000f + elapsed * 1e-9f * rate);
        }
    }

    private final Animation clip;
    private TrackEntry entry;

    AudioTimeline(Rig rig) {
        var actions = rig.scene.data.optJSONArray("actions");
        clip =
                actions == null || actions.length() == 0
                        ? rig.skeleton.getData().findAnimation("camera")
                        : null;
    }

    static boolean matches(float length, int durationMs) {
        return length >= 60 && Math.abs(length * 1000 - durationMs) <= 3000;
    }

    // Use a separate track so blinking and other idle loops continue. Never read a
    // path from a Spine audio event. The authenticated scene supplies the media.
    void apply(Rig rig, Sample sample, long now, TouchPlan.Output out) {
        if (clip == null) return;
        if (sample == null
                || !rig.scene.id.equals(sample.scene())
                || !matches(clip.getDuration(), sample.durationMs())) {
            if (entry != null) {
                if (rig.state.getCurrent(2) == entry) rig.state.setEmptyAnimation(2, .15f);
                entry = null;
                out.trace("camera ended");
            }
            return;
        }
        float position = Math.min(clip.getDuration(), sample.seconds(now));
        if (entry == null || rig.state.getCurrent(2) != entry) {
            entry = rig.state.setAnimation(2, clip, false);
            entry.setTimeScale(0);
            entry.setMixDuration(0);
            out.trace("camera linked durationMs=" + sample.durationMs());
        } else if (Math.abs(entry.getTrackTime() - position) > 1f) {
            out.trace("camera seekMs=" + Math.round(position * 1000));
        }
        entry.setTrackTime(position);
    }
}

package com.hemanager.motion;

import static org.junit.Assert.*;

import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.utils.JsonReader;

import org.json.JSONObject;
import org.junit.Test;

public class AudioTimelineTest {
    @Test
    public void transportIsBoundedAndFollowsTheAudioClock() {
        var sample = new AudioTimeline.Sample("a", 2000, 120000, 2f, 0);
        assertEquals(2.2f, sample.seconds(100000000L), .0001f);
        assertEquals(2.5f, sample.seconds(5000000000L), .0001f);
        assertTrue(AudioTimeline.matches(119.5f, 120000));
        assertFalse(AudioTimeline.matches(119.5f, 30000));
        assertFalse(AudioTimeline.matches(3f, 3000));
    }

    @Test
    public void pauseSeekAndDetachKeepAnIndependentIdle() throws Exception {
        var json =
                new JsonReader()
                        .parse(
                                """
{"skeleton":{"width":100,"height":100},"bones":[{"name":"root"}],
 "animations":{"idle":{},"camera":{"bones":{"root":{"translate":[{"x":0},{"time":120,"x":120}]}}}}}
""");
        var rig =
                new Rig(
                        new Library.Scene("scene", null, null, new JSONObject(), true),
                        new TextureAtlas(),
                        json,
                        false);
        var overlay = new AudioTimeline(rig);
        PlaybackTest host = new PlaybackTest();
        var paused = new AudioTimeline.Sample("scene", 66000, 120000, 0, 0);
        overlay.apply(rig, paused, 5000000000L, host);
        rig.update(.1f);
        assertEquals(66f, rig.skeleton.getRootBone().getWorldX(), .01f);
        overlay.apply(rig, new AudioTimeline.Sample("scene", 15000, 120000, 1, 0), 0, host);
        rig.update(.01f);
        assertEquals(15f, rig.skeleton.getRootBone().getWorldX(), .01f);
        overlay.apply(rig, new AudioTimeline.Sample("other", 0, 120000, 1, 0), 0, host);
        rig.update(.3f);
        rig.update(.3f);
        assertEquals(0f, rig.skeleton.getRootBone().getWorldX(), .01f);
        assertEquals("idle", rig.state.getCurrent(0).getAnimation().getName());
        rig.dispose();
    }
}

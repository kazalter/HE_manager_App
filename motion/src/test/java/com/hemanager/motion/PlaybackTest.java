package com.hemanager.motion;

import static org.junit.Assert.*;

import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.utils.JsonReader;

import org.json.*;
import org.junit.Test;

import java.util.*;

public class PlaybackTest implements TouchPlan.Output {
    private int opens;
    private long clock;

    public long inputNanos() {
        return clock;
    }

    private final List<String> speech = new ArrayList<>();

    public void speak(String id, String file, String text) {
        speech.add(text);
    }

    public void clearVoice() {}

    public void panel(Challenge.Frame state) {}

    public void trace(String message) {
        if (message.startsWith("panel open")) opens++;
    }

    public int viewWidth() {
        return 1000;
    }

    public int pixelWidth() {
        return 1000;
    }

    public int pixelHeight() {
        return 1000;
    }

    public int touchSlop() {
        return 10;
    }

    public String replayStep(String id, int step) {
        return null;
    }

    private TouchPlan scene(String actions) throws Exception {
        JSONObject data =
                new JSONObject()
                        .put("actions", new JSONArray(actions))
                        .put("model", "78030_skin_crimsoneyes03b_spine");
        Library.Scene scene = new Library.Scene("test", null, null, data, false);
        var json =
                new JsonReader()
                        .parse(
                                """
{"skeleton":{"width":100,"height":100},"bones":[{"name":"root"}],
 "events":{"SpineUI":{},"TriggerIndex_3":{},"unused":{}},
 "animations":{"idle":{},"in":{},
   "panel":{"events":[{"name":"SpineUI"}]},
   "linked":{"events":[{"time":0.1,"name":"TriggerIndex_3"},{"time":1,"name":"unused"}]},
   "selector":{"events":[{"time":0.1,"name":"TriggerIndex_3"},{"time":0.4,"name":"TriggerIndex_3"},{"time":0.8,"name":"TriggerIndex_3"},{"time":1,"name":"unused"}]},
   "body":{"events":[{"time":1,"name":"TriggerIndex_3"}]},
   "step":{"bones":{"root":{"rotate":[{"value":0},{"time":1,"value":90}]}}}}}
""");
        Rig rig = new Rig(scene, new TextureAtlas(), json, false);
        return new TouchPlan(rig, this, (id, sw) -> fail("unexpected scene change"));
    }

    private void run(TouchPlan p, int ticks) {
        for (int i = 0; i < ticks; i++) p.tick(.025f);
    }

    @Test
    public void roundTripRestoresSelectorWithoutReplayingItsLinkedAction() throws Exception {
        String first =
                "[{id:'2',type:7,name:'selector',clicks:[0.3,0.7,1],audio:[{text:'select'}]},"
                    + "{id:'3',type:7,trackIndex:30,name:'step',clicks:[0.2,0.6,1],audio:[{text:'apply'}]}]";
        String second = "[{id:'4',type:7,name:'step',clicks:[0.1,0.5,1]}]";
        JSONObject forward = new JSONObject("{map:{30:'4'}}");
        JSONObject back = new JSONObject("{map:{4:'3'}}");
        TouchPlan a = scene(first);
        for (int i = 1; i <= 3; i++) {
            assertTrue(a.trigger(2, false));
            run(a, 50);
            TouchPlan b = scene(second);
            b.resume(a, forward);
            assertEquals(new int[] {10, 50, 0}[i - 1], b.progress(4));
            a = scene(first);
            a.resume(b, back);
            run(a, 30);
            assertEquals(new int[] {30, 70, 0}[i - 1], a.progress(2));
            assertEquals(new int[] {20, 60, 0}[i - 1], a.progress(3));
            assertEquals(i * 2, speech.size());
        }
    }

    @Test
    public void explicitResetAndUnmappedSwitchDiscardInactiveSteps() throws Exception {
        String first =
                "[{id:'2',type:7,name:'step',clicks:[0.3,1]},"
                        + "{id:'3',type:7,name:'step',clicks:[0.6,1]}]";
        String second =
                "[{id:'4',type:7,name:'step',clicks:[0.2,1]},"
                        + "{id:'5',name:'idle',reset7:[2]},"
                        + "{id:'6',reset7:[2],switch:{target:'a',map:{4:'3'}}}]";
        JSONObject forward = new JSONObject("{map:{3:'4'}}");
        JSONObject back = new JSONObject("{map:{4:'3'}}");
        for (String mode : Arrays.asList("reset", "clear", "mapped", "menu")) {
            TouchPlan a = scene(first);
            assertTrue(a.trigger(2, true));
            assertTrue(a.trigger(3, true));
            run(a, 40);
            TouchPlan b = scene(second);
            b.resume(a, forward);
            if (mode.equals("reset")) assertTrue(b.trigger(5, true));
            a = scene(first);
            if (mode.equals("clear")) a.resume(b, new JSONObject());
            else if (mode.equals("menu")) a.resume(b, b.prepareTransition("a"));
            else if (mode.equals("mapped")) a.resume(b, new JSONObject("{map:{4:'3',6:'2'}}"));
            else a.resume(b, back);
            assertEquals(0, a.progress(2));
            assertEquals(mode.equals("clear") ? 0 : 60, a.progress(3));
        }
    }

    @Test
    public void stepContinuationDoesNotEmitEarlyCuesAgain() throws Exception {
        TouchPlan p =
                scene(
                        "[{id:'2',type:7,name:'linked',clicks:[0.3,0.7,1],"
                            + "audio:[{text:'one'},{text:'two'}]},"
                            + "{id:'3',name:'step',type:7,clicks:[0.2,1],audio:[{text:'event'}]}]");
        p.trigger(2, true);
        run(p, 28);
        assertEquals(30, p.progress(2));
        p.trigger(2, false);
        run(p, 24);
        assertEquals(70, p.progress(2));
        assertEquals(20, p.progress(3));
        p.trigger(2, false);
        run(p, 24);
        assertEquals(Arrays.asList("one", "event", "two"), speech);
    }

    @Test
    public void zeroAndFinalCuesFireOnce() throws Exception {
        TouchPlan p =
                scene(
                        "[{id:'1',name:'panel'},{id:'2',name:'body'},{id:'3',type:7,name:'step',clicks:[0.3,1]}]");
        p.trigger(1, true);
        run(p, 30);
        assertTrue(p.hasPanel());
        assertEquals(1, opens);
        p.press(-1);
        run(p, 3);
        assertFalse(p.hasPanel());
        p.trigger(2, true);
        run(p, 60);
        assertEquals(30, p.progress(3));
        assertEquals(1, opens);
    }

    @Test
    public void overlappingRotatedZonesAndStepTransfer() throws Exception {
        String source;
        try (Scanner in = new Scanner(getClass().getResourceAsStream("/motion-v1.json"), "UTF-8")) {
            source = in.useDelimiter("\\A").next();
        }
        JSONObject fixture = new JSONObject(source);
        assertEquals(1, fixture.getInt("version"));
        JSONObject scenes = fixture.getJSONObject("scenes");
        TouchPlan p = scene(scenes.getJSONArray("a").toString());
        int time = 0;
        JSONArray events = fixture.getJSONArray("events");
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            int at = e.getInt("atMs");
            run(p, (at - time) / 25);
            time = at;
            if (e.has("tap")) {
                JSONArray point = e.getJSONArray("tap");
                boolean hit = p.down(point.getInt(0), point.getInt(1), 0, 0, clock);
                assertEquals(e.getBoolean("hit"), hit);
                if (hit) p.up(0, 0);
            }
            if (e.has("trigger")) assertTrue(p.trigger(e.getInt("trigger"), false));
            if (e.has("enter")) {
                TouchPlan next = scene(scenes.getJSONArray(e.getString("enter")).toString());
                next.resume(p, e);
                p = next;
            }
            if (e.has("zones")) assertEquals(e.getInt("zones"), p.visibleCount());
            if (e.has("percent")) assertEquals(e.getInt("percent"), p.progress(e.getInt("action")));
            if (e.has("voices"))
                assertEquals(e.getJSONArray("voices").toString(), new JSONArray(speech).toString());
        }
    }

    @Test
    public void timeoutAndAutoFollowUseAnimationTime() throws Exception {
        TouchPlan p =
                scene(
                        "[{id:'2',name:'step',type:7,clicks:[0.2,1],timeout:300,nextClick:4},{id:'4',name:'idle',hidden:true,audio:[{text:'follow'}]}]");
        p.trigger(2, true);
        run(p, 12);
        assertEquals(20, p.progress(2));
        assertEquals("follow", speech.get(0));
        for (int i = 0; i < 50; i++) p.tick(0);
        assertEquals(20, p.progress(2));
        run(p, 35);
        assertEquals(0, p.progress(2));
    }

    @Test
    public void holdAndCancelLens() throws Exception {
        TouchPlan p =
                scene("[{id:'2',name:'',gesture:6,object:{layer:'lens'},rects:[[0,0,30,30,0]]}]");
        assertTrue(p.down(0, 0, 10, 20, clock));
        clock = 299999999;
        run(p, 24);
        assertFalse(p.lensActive());
        clock++;
        p.tick(.001f);
        assertTrue(p.lensActive());
        p.cancel();
        assertFalse(p.lensActive());
    }

    @Test
    public void zeroGestureWithDragMetadataIsStillATap() throws Exception {
        TouchPlan p =
                scene(
                        "[{id:'10',type:9,name:'step',gesture:0,drag:{stopTime:3},"
                                + "rects:[[0,0,20,20,0]],audio:[{text:'tap'}]}]");
        assertTrue(p.down(0, 0, 10, 10, clock));
        p.up(10, 10);
        assertEquals(Arrays.asList("tap"), speech);
        run(p, 10);
        assertEquals(-1, p.progress(10));
        run(p, 35);
        assertEquals(0, p.progress(10));
    }

    @Test
    public void repeatWindowIsBoundedAndResumesAutomatically() throws Exception {
        TouchPlan p =
                scene(
                        "[{id:'2',name:'step',actions:{stopPerc:0.4,stopLimit:0.6,stopTime:1,stopCount:1}}]");
        assertTrue(p.trigger(2, true));
        assertFalse(p.trigger(2, true));
        run(p, 22);
        assertTrue(p.busy());
        assertTrue(p.trigger(2, true));
        run(p, 2);
        assertFalse(p.trigger(2, true));
        run(p, 27);
        assertFalse(p.busy());
        assertTrue(p.trigger(2, true));
        run(p, 95);
        assertFalse(p.busy());
    }

    @Test
    public void dropDistanceIsMeasuredAtObjectCenter() throws Exception {
        JSONObject prop = new JSONObject("{targets:[[12,7,'hit']],radius:5}");
        assertEquals("hit", Rules.target(prop, 10, 6));
        assertEquals("", Rules.target(prop, 9, 3));
    }
}

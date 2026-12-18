package com.hemanager.motion;

import static org.junit.Assert.*;

import org.json.*;
import org.junit.Test;

public class RulesTest {
    @Test
    public void frameOrdinaryPortraitsWithoutOffscreenIdleMeshes() {
        assertTrue(Rules.useExportedBounds(4833.56f, 2497.24f));
        assertTrue(Rules.useExportedBounds(4354.41f, 4130.94f));
        assertFalse(Rules.useExportedBounds(92246.25f, 61691.95f));
        assertFalse(Rules.useExportedBounds(0, 0));
        assertFalse(Rules.useExportedBounds(Float.NaN, 800));
    }

    @Test
    public void bodyAndIndependentTracks() throws Exception {
        assertEquals(1, Rules.track(new JSONObject("{type:2,id:'8'}")));
        assertEquals(8, Rules.track(new JSONObject("{type:7,id:'8'}")));
        assertEquals(12, Rules.track(new JSONObject("{type:7,id:'8',trackIndex:12}")));
    }

    @Test
    public void rotatingAboutCenter() throws Exception {
        JSONArray r = new JSONArray("[20,50,40,10,90]");
        assertTrue(Rules.hit(r, 20, 65));
        assertFalse(Rules.hit(r, 30, 50));
    }

    @Test
    public void directionalDragAndReversal() {
        assertEquals(.2f, Rules.drag(1, -100, 0, 0, 2, .5f), .0001);
        assertEquals(.4f, Rules.drag(2, 100, 0, .2f, 2, .5f), .0001);
        assertEquals(.5f, Rules.drag(3, 0, -350, .3f, 2, .5f), .0001);
        assertEquals(.3f, Rules.drag(4, 0, -100, .5f, 2, .5f), .0001);
    }

    @Test
    public void gatingUsesTheReferredLayer() throws Exception {
        JSONArray noLayer = new JSONArray("[2,0]");
        assertTrue(Rules.condition(noLayer, false, 0));
        assertFalse(Rules.condition(noLayer, true, 0));
        assertTrue(Rules.condition(new JSONArray("[2,0.5]"), true, .5f));
        assertFalse(Rules.condition(new JSONArray("[2,0.5,0.75]"), true, .8f));
    }

    @Test
    public void defaultsForOlderScenes() throws Exception {
        assertEquals(17, Rules.track(new JSONObject("{id:'17',clicks:[0.3,1]}")));
        assertEquals(1, Rules.track(new JSONObject("{id:'17',clicks:[]}")));
        assertEquals(.3f, Rules.drag(6, 0, 300, .3f, 2, 1), .0001);
        assertEquals(1, Rules.drag(2, 1250, 0, .15f, 2, 3), .0001);
        assertEquals(.5f, Rules.drag(2, 250, 0, 0, 0, 0), .0001);
    }

    @Test
    public void linksRequireAnInstalledRelatedScene() throws Exception {
        JSONArray rows =
                new JSONArray(
                        "[{id:'a',installed:true,scenes:['a','b','c','d']},{id:'b',installed:true},{id:'c',installed:true,still:true},{id:'d'},{id:'e',installed:true}]");
        assertEquals("a", Library.resolve(rows, "a", null));
        assertEquals("b", Library.resolve(rows, "a", "b"));
        for (String id : new String[] {"c", "d", "e", "a/../b", "https://x", "x?token=x", ""})
            assertNull(Library.resolve(rows, "a", id));
        assertNull(Library.resolve(rows, "missing", "b"));
    }

    @Test
    public void clipsPreferPrimaryIdleAndNaturalNumericSuffixes() {
        assertTrue(Rules.clipOrder("Idle", "idle1") < 0);
        assertTrue(Rules.clipOrder("click2_1", "click10") < 0);
        assertTrue(Rules.clipOrder("click2_08", "click2_100") < 0);
        assertEquals(0, Rules.clipOrder("Tap01", "tap1"));
    }

    @Test
    public void rejectNonCatalogPaths() throws Exception {
        Library.checkId("a_01-2");
        assertThrows(java.io.IOException.class, () -> Library.checkId(".."));
        assertThrows(java.io.IOException.class, () -> Library.checkId("a/../b"));
    }
}

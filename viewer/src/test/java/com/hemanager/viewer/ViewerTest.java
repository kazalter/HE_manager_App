package com.hemanager.viewer;

import static com.hemanager.viewer.GuestRegion.*;

import static org.junit.Assert.*;

import com.badlogic.gdx.math.Vector2;

import org.json.*;
import org.junit.Test;

import java.io.*;

public class ViewerTest {
    @Test
    public void catalogsDeduplicateWithinGame() throws Exception {
        var azur = Games.parse(1, "[{id:'same',name:'A B'},{id:'same'},{id:'../bad'}]");
        assertEquals(1, azur.length());
        assertEquals("azur/same", azur.getJSONObject(0).getString("id"));
        var guest = Games.parse(2, "{characters:[{name:'角色',guests:[{id:'same',name:'装束'}]},{}]}");
        assertEquals("bd2/same", guest.getJSONObject(0).getString("id"));
        assertTrue(Games.matches(guest.getJSONObject(0), "装束 SAME 角色"));
        assertFalse(Games.matches(guest.getJSONObject(0), "装束 不存在"));
    }

    @Test
    public void costumeModesShareOneFavoriteAndIgnoreMissingSources() throws Exception {
        var rows =
                Games.parse(
                        2,
                        "{characters:[{name:'角色',costumes:["
                            + "{id:'a',name:'晨星',standing:{},cutscene:{}},{id:'a',standing:{}},"
                            + "{id:'b',standing:{},cutscene:null},{id:'../bad',cutscene:{}}]}]}");
        assertEquals(3, rows.length());
        assertEquals("bd2-costume/a", rows.getJSONObject(0).getString("id"));
        assertEquals("bd2-costume/a", rows.getJSONObject(1).getString("id"));
        assertEquals(1, rows.getJSONObject(0).getInt("section"));
        assertEquals(2, rows.getJSONObject(1).getInt("section"));
        assertTrue(Games.matches(rows.getJSONObject(1), "角色 晨星"));
    }

    @Test
    public void dragsStartEarlyWithoutChangingTapOrHoldTolerance() {
        assertEquals(2, slop(true, 0), 0);
        assertEquals(2, slop(true, 2), 0);
        assertEquals(7, slop(false, 0), 0);
        assertEquals(14, slop(false, 1), 0);
    }

    @Test
    public void overlapAndConstrainedRotatedDrag() throws Exception {
        Vector2[] box = polygon(new JSONArray("[[0,0],[-1,1],[0,2],[1,1]]"));
        assertTrue(contains(box, new Vector2(0, 1)));
        assertFalse(contains(box, new Vector2(1, 2)));
        assertEquals(new Vector2(1, 1), constrain(box, new Vector2(3, 1)));
        assertTrue(overlaps(box, polygon(new JSONArray("[[0,1],[3,1],[3,4]]"))));
        assertFalse(overlaps(box, polygon(new JSONArray("[[1,2],[4,2],[4,5]]"))));
    }

    @Test
    public void voiceFallbackUsesDecodedDigest() throws Exception {
        String ja = "a".repeat(64), ko = "b".repeat(64);
        JSONObject events =
                new JSONObject()
                        .put(
                                "line",
                                new JSONObject()
                                        .put("languages", new JSONObject().put("ja-JP", ja)))
                        .put(
                                "event:/Voices/line_KR",
                                new JSONObject().put("file", ko).put("loop", true));
        JSONObject captions = new JSONObject().put(ja, "日").put(ko, "韩");
        var first = SceneAudio.resolve(events, captions, "line", true, "ja-JP", true, false);
        assertEquals("日", first.get(0).subtitle());
        assertFalse(first.get(0).loop());
        assertEquals("韩", first.get(1).subtitle());
        assertTrue(first.get(1).loop());
        assertEquals(
                ko,
                SceneAudio.resolve(events, captions, "line", true, "ko-KR", false, false)
                        .get(0)
                        .digest());
        assertTrue(
                SceneAudio.resolve(events, captions, "missing", true, "ja-JP", false, false)
                        .isEmpty());
    }

    @Test
    public void exportedRulesWinAndScene23AddsBothDirections() throws Exception {
        JSONObject rules =
                new JSONObject(
                        Playback.text(
                                Playback.read(
                                        new FileInputStream("src/main/assets/GuestRules.json"))));
        JSONObject entry = rules.getJSONObject("illust_dating23");
        String first = entry.getJSONObject("updates").keys().next();
        JSONObject points =
                new JSONObject()
                        .put(
                                "points",
                                new JSONArray()
                                        .put(new JSONObject().put("key", first).put("depth", 500)));
        JSONArray rows = Guest.patched(points, rules, "illust_dating23");
        assertEquals(500, rows.getJSONObject(0).getInt("depth"));
        int mask = 0;
        for (int i = 0; i < rows.length(); i++) {
            var row = rows.getJSONObject(i);
            if (row.optInt("tool") == 14) mask |= 1 << row.getInt("group");
        }
        assertEquals(24, mask);
        assertEquals(rows.length(), Guest.patched(points, rules, "illust_dating23").length());
    }

    @Test
    public void normalizedMotionPreservesIdsAndGroupsCurves() throws Exception {
        String json =
                "{Meta:{Duration:2,CurveCount:3},Curves:[{Target:'PartOpacity'},"
                        + "{Target:'Parameter',Id:'2e-8',Segments:[0,1.5E-7]},{Target:'Model'}]}";
        String result = Playback.text(Live.motion(json));
        assertTrue(result.contains("0.00000015"));
        var curves = new JSONObject(result).getJSONArray("Curves");
        assertEquals("Model", curves.getJSONObject(0).getString("Target"));
        assertEquals("2e-8", curves.getJSONObject(1).getString("Id"));
        assertEquals("PartOpacity", curves.getJSONObject(2).getString("Target"));
        assertThrows(
                IOException.class, () -> Live.motion(json.replace("CurveCount:3", "CurveCount:2")));
        assertThrows(IllegalArgumentException.class, () -> Live.decimal("1e-1000000"));
    }

    @Test
    public void poseWithExplicitNullUsesTheSceneSkeleton() throws Exception {
        JSONObject group = new JSONObject();
        assertEquals("base", Guest.resolveSkeleton(group, "base"));
        assertEquals("base", Guest.resolveSkeleton(group.put("skeleton", JSONObject.NULL), "base"));
        assertEquals(
                "alternate", Guest.resolveSkeleton(group.put("skeleton", "alternate"), "base"));
    }

    @Test
    public void guestScoreSwitchesAcceptBothExportFormats() throws Exception {
        JSONObject row = new JSONObject();
        for (Object value : new Object[] {1, true, "1", "true"})
            assertTrue(Playback.flag(row.put("IsOn", value), "IsOn"));
        for (Object value : new Object[] {0, false, "0", "false", JSONObject.NULL})
            assertFalse(Playback.flag(row.put("IsOn", value), "IsOn"));
        assertFalse(Playback.flag(row, "unmapped"));
    }
}

package com.hemanager.motion;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.HashMap;

public class ViewerJournalTest {
    @Test
    public void migrateOnceAndKeepExplicitOfflineDeletes() throws Exception {
        HashMap<String, Object> data = new HashMap<>();
        data.put("star.alpha", true);
        data.put("star.beta", false);
        data.put("starAt.beta", 250L);
        data.put("seen.alpha", 100L);
        var first = ViewerJournal.batch(data);
        assertEquals("crosscore/alpha", first.getJSONArray("legacy").getString(0));
        assertEquals(2, first.getJSONArray("edits").length());
        data.put("viewer.migrated", true);
        var retry = ViewerJournal.batch(data);
        assertEquals(0, retry.getJSONArray("legacy").length());
        assertEquals(1, retry.getJSONArray("edits").length());
        assertFalse(retry.getJSONArray("edits").getJSONObject(0).getBoolean("star"));
        assertEquals("azur/alpha", ViewerJournal.local("azur/alpha"));
        assertNull(ViewerJournal.local("bd2/../alpha"));
        assertEquals("bd2-costume/001", ViewerJournal.local("bd2-costume/001"));
        data.clear();
        data.put("seen.bd2-costume/001", 400L);
        data.put("last.bd2-costume/001", "cutscene");
        var edit = ViewerJournal.batch(data).getJSONArray("edits").getJSONObject(0);
        assertEquals("cutscene", edit.getString("scene"));
        assertEquals("alpha", ViewerJournal.local("crosscore/alpha"));
    }

    @Test
    public void qualifiedKeysAndLanguageSurviveRetries() throws Exception {
        var data = new HashMap<String, Object>();
        data.put("viewer.migrated", true);
        data.put("star.azur/abc", true);
        data.put("starAt.azur/abc", 200L);
        data.put("seen.bd2/abc", 150L);
        data.put("seenAt.bd2/abc", 150L);
        data.put("languageAt", 250L);
        data.put("language", "ko-KR");
        var body = ViewerJournal.batch(data);
        assertEquals("ko-KR", body.getString("language"));
        assertEquals(250L, body.getLong("language_at"));
        var edits = body.getJSONArray("edits");
        assertEquals(2, edits.length());
        for (int i = 0; i < 2; i++) {
            var e = edits.getJSONObject(i);
            assertEquals(e.has("seen") ? "bd2/abc" : "azur/abc", e.getString("key"));
            if (e.has("seen")) assertEquals("", e.getString("scene"));
        }
    }

    @Test
    public void rejectCrossOriginAndTraversal() throws Exception {
        Library.checkAsset("l2d/models/a/b/b.model3.json");
        for (String path :
                new String[] {
                    "https://other",
                    "l2d/models/../test",
                    "bd2/spine/preview/guest/%2e%2e",
                    "l2d/models/a\\test",
                    "l2d/models/foo?x=1",
                    "users/me"
                }) {
            assertThrows(java.io.IOException.class, () -> Library.checkAsset(path));
        }
    }

    @Test
    public void webFallbackPreservesCustomOriginsAndUsesTheFrontendPort() {
        String route = "/live2d?game=azur";
        assertEquals(
                "http://host:8011/#" + route,
                Library.webAddress(okhttp3.HttpUrl.get("http://host:8010"), route));
        assertEquals(
                "https://host:9443/app/#" + route,
                Library.webAddress(okhttp3.HttpUrl.get("https://host:9443/app/"), route));
    }
}

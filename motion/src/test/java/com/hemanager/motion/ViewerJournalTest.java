package com.hemanager.motion;

import static org.junit.Assert.*;
import java.util.HashMap;
import org.junit.Test;

public class ViewerJournalTest {
    @Test public void migrateOnceAndKeepExplicitOfflineDeletes() throws Exception {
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
        assertNull(ViewerJournal.local("azur/alpha"));
        assertEquals("alpha", ViewerJournal.local("crosscore/alpha"));
    }
}

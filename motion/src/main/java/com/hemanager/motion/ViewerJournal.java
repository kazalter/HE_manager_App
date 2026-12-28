package com.hemanager.motion;

import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Transport only CrossCore keys. A missing local item is never a delete. */
final class ViewerJournal {
    static final String PREFIX = "crosscore/";

    static JSONObject batch(Map<String, ?> snapshot) throws JSONException {
        boolean first = !Boolean.TRUE.equals(snapshot.get("viewer.migrated"));
        JSONArray legacy = new JSONArray();
        JSONArray edits = new JSONArray();
        for (String field : snapshot.keySet()) {
            int dot = field.indexOf('.');
            if (dot < 0) continue;
            String id = field.substring(dot + 1);
            if (!Library.valid(id)) continue;
            String key = PREFIX + id;
            Object value = snapshot.get(field);
            if (first && field.startsWith("star.") && Boolean.TRUE.equals(value)
                    && !snapshot.containsKey("starAt." + id)) {
                legacy.put(key);
            } else if (field.startsWith("starAt.") && value instanceof Long at) {
                edits.put(new JSONObject().put("key", key).put("at", at)
                        .put("star", Boolean.TRUE.equals(snapshot.get("star." + id))));
            } else if (field.startsWith("seen.") && value instanceof Long at && at > 0
                    && (first || snapshot.containsKey("seenAt." + id))) {
                String scene = (String) snapshot.get("last." + id);
                edits.put(new JSONObject().put("key", key).put("at", at).put("seen", true)
                        .put("scene", Library.valid(scene) ? scene : id));
            }
        }
        return new JSONObject().put("legacy", legacy).put("edits", edits);
    }

    static String local(String key) {
        if (!key.startsWith(PREFIX)) return null;
        String id = key.substring(PREFIX.length());
        return Library.valid(id) ? id : null;
    }
}

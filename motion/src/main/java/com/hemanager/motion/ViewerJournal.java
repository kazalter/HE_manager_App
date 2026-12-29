package com.hemanager.motion;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;

/** Legacy CrossCore IDs stay unqualified on disk. A missing local item is never a delete. */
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
            String key = Library.valid(id) ? PREFIX + id : interactive(id) ? id : null;
            if (key == null) continue;
            Object value = snapshot.get(field);
            if (first
                    && field.startsWith("star.")
                    && Boolean.TRUE.equals(value)
                    && !snapshot.containsKey("starAt." + id)) {
                legacy.put(key);
            } else if (field.startsWith("starAt.") && value instanceof Long at) {
                edits.put(
                        new JSONObject()
                                .put("key", key)
                                .put("at", at)
                                .put("star", Boolean.TRUE.equals(snapshot.get("star." + id))));
            } else if (field.startsWith("seen.")
                    && value instanceof Long at
                    && at > 0
                    && (first || snapshot.containsKey("seenAt." + id))) {
                String scene = (String) snapshot.get("last." + id);
                edits.put(
                        new JSONObject()
                                .put("key", key)
                                .put("at", at)
                                .put("seen", true)
                                .put(
                                        "scene",
                                        id.startsWith("bd2-costume/")
                                                ? ("cutscene".equals(scene)
                                                        ? "cutscene"
                                                        : "standing")
                                                : interactive(id)
                                                        ? ""
                                                        : Library.valid(scene) ? scene : id));
            }
        }
        JSONObject body = new JSONObject().put("legacy", legacy).put("edits", edits);
        if (snapshot.get("languageAt") instanceof Long at)
            body.put("language_at", at).put("language", snapshot.get("language"));
        return body;
    }

    static boolean interactive(String id) {
        return (id.startsWith("bd2-costume/") || id.startsWith("bd2/") || id.startsWith("azur/"))
                && Library.valid(id.substring(id.indexOf('/') + 1));
    }

    static String local(String key) {
        if (interactive(key)) return key;
        if (!key.startsWith(PREFIX)) return null;
        String id = key.substring(PREFIX.length());
        return Library.valid(id) ? id : null;
    }
}

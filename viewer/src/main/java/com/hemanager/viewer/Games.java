package com.hemanager.viewer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import com.hemanager.motion.Library;

import org.json.*;

import java.util.*;

final class Games {
    static final String[] TITLES = {"交错战线", "碧蓝航线", "棕色尘埃 2"};
    static final String[] SECTIONS = {"有缘之客", "人物立绘", "人物动画"};
    static final String[] MODES = {"guest", "standing", "cutscene"};

    static final String[] SLUG = {"crosscore", "azur", "bd2"};

    static JSONArray load(Library client, int game) throws Exception {
        return parse(
                game,
                client.document(game == 1 ? "l2d/models/manifest.json" : "bd2/spine/viewer", 8));
    }

    static JSONArray parse(int game, String data) throws Exception {
        Set<String> seen = new HashSet<>();
        JSONArray result = new JSONArray();
        if (game == 1) {
            append(result, seen, game, "", new JSONArray(data));
        } else {
            JSONArray characters = new JSONObject(data).getJSONArray("characters");
            for (int i = 0; i < characters.length(); i++) {
                JSONObject row = characters.getJSONObject(i);
                String role = row.optString("name");
                append(result, seen, game, role, row.optJSONArray("guests"));
                JSONArray suits = row.optJSONArray("costumes");
                for (int j = 0; suits != null && j < suits.length(); j++) {
                    JSONObject suit = suits.optJSONObject(j);
                    if (suit == null || !Library.valid(suit.optString("id"))) continue;
                    String key = "bd2-costume/" + suit.getString("id");
                    for (int mode = 1; mode < MODES.length; mode++) {
                        JSONObject source = suit.optJSONObject(MODES[mode]);
                        if (source == null || !seen.add(MODES[mode] + "/" + key)) continue;
                        result.put(
                                new JSONObject()
                                        .put("id", key)
                                        .put("section", mode)
                                        .put("source", source)
                                        .put("name", suit.optString("name", suit.getString("id")))
                                        .put("character", role));
                    }
                }
            }
        }
        return result;
    }

    private static void append(
            JSONArray rows, Set<String> seen, int game, String role, JSONArray entries)
            throws Exception {
        for (int i = 0; entries != null && i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            String id = entry.optString("id");
            if (!Library.valid(id) || !seen.add(id)) continue;
            rows.put(
                    new JSONObject()
                            .put("id", SLUG[game] + "/" + id)
                            .put("source", entry)
                            .put("name", entry.optString("name", id))
                            .put("character", game == 1 ? id : role));
        }
    }

    static boolean matches(JSONObject row, String query) {
        String text =
                (row.optString("character")
                                + " "
                                + row.optString("name")
                                + " "
                                + row.optString("id"))
                        .toLowerCase(Locale.ROOT);
        for (String word : query.toLowerCase(Locale.ROOT).split("[\\s　]+"))
            if (!text.contains(word)) return false;
        return true;
    }

    static void web(Activity activity, Library client, int game) {
        try {
            activity.startActivity(
                    new Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(client.web("/live2d?game=" + SLUG[game]))));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(activity, "未找到浏览器", Toast.LENGTH_SHORT).show();
        }
    }
}

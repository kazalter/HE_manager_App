package com.hemanager.motion;

import org.json.JSONArray;
import org.json.JSONObject;

final class Rules {
    static String target(JSONObject prop, float x, float y) {
        JSONArray targets = prop.optJSONArray("targets");
        for (int i = 0; targets != null && i < targets.length(); i++) {
            JSONArray t = targets.optJSONArray(i);
            if (t != null
                    && Math.hypot(x - t.optDouble(0), y - t.optDouble(1))
                            < prop.optDouble("radius", 0)) return t.optString(2);
        }
        return "";
    }

    static boolean member(JSONArray ids, String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,180}")) return false;
        for (int i = 0; ids != null && i < ids.length(); i++)
            if (id.equals(ids.optString(i))) return true;
        return false;
    }

    static boolean useExportedBounds(float w, float h) {
        return w > 0 && h > 0 && Math.max(w, h) < 10000;
    }

    static int track(JSONObject a) {
        JSONArray clicks = a.optJSONArray("clicks");
        return a.optInt("type", clicks != null && clicks.length() > 0 ? 7 : 2) < 6
                ? 1
                : Math.min(512, Math.max(1, a.optInt("trackIndex", a.optInt("id", 1))));
    }

    static boolean hit(JSONArray rect, float x, float y) {
        double dx = x - rect.optDouble(0), dy = y - rect.optDouble(1);
        double angle = Math.toRadians(rect.optDouble(4, 0));
        double c = Math.cos(angle), s = Math.sin(angle);
        return Math.abs(c * dx + s * dy) <= rect.optDouble(2) * .5
                && Math.abs(c * dy - s * dx) <= rect.optDouble(3) * .5;
    }

    static float drag(int axis, float dx, float dy, float progress, float speed, float limit) {
        float d = axis == 1 ? -dx : axis == 2 ? dx : axis == 3 ? -dy : axis == 4 ? dy : 0;
        if (limit == 0) limit = 1;
        if (speed == 0) speed = 2;
        limit = Math.min(1, Math.max(.05f, limit));
        return Math.min(limit, Math.max(0, progress + d * speed / 1000));
    }

    static boolean condition(JSONArray ref, boolean exists, float value) {
        float min = (float) ref.optDouble(1);
        if (ref.length() > 2) return value >= min && value <= (float) ref.optDouble(2);
        return min == 0 ? !exists : exists && value >= min;
    }

    // Compare numeric runs without parsing potentially long export suffixes into integers.
    static int clipOrder(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = Character.toLowerCase(a.charAt(i)), y = Character.toLowerCase(b.charAt(j));
            if (x >= '0' && x <= '9' && y >= '0' && y <= '9') {
                int p = i, q = j;
                while (i < a.length() && a.charAt(i) >= '0' && a.charAt(i) <= '9') i++;
                while (j < b.length() && b.charAt(j) >= '0' && b.charAt(j) <= '9') j++;
                while (p < i - 1 && a.charAt(p) == '0') p++;
                while (q < j - 1 && b.charAt(q) == '0') q++;
                int cmp = Integer.compare(i - p, j - q);
                if (cmp == 0) cmp = a.substring(p, i).compareTo(b.substring(q, j));
                if (cmp != 0) return cmp;
            } else {
                if (x != y) return x - y;
                i++;
                j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }

    static String idleName(JSONObject idle) {
        return idle.optString("anim", "");
    }
}

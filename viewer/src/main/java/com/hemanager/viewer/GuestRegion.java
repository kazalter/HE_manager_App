package com.hemanager.viewer;

import com.badlogic.gdx.math.Vector2;
import com.esotericsoftware.spine.Bone;

import org.json.*;

final class GuestRegion {
    final String bone;
    final Vector2[] corners;

    GuestRegion(JSONObject row) {
        bone = row == null ? "" : row.optString("bone");
        corners = polygon(row == null ? null : row.optJSONArray("corners"));
    }

    static float slop(boolean drag, int holdMode) {
        return drag ? 2 : (holdMode != 0 ? 14 : 7);
    }

    static Vector2[] polygon(JSONArray array) {
        if (array == null || array.length() < 3 || array.length() > 64) return new Vector2[0];
        Vector2[] vertices = new Vector2[array.length()];
        for (int i = 0; i < vertices.length; i++) {
            JSONArray xy = array.optJSONArray(i);
            if (xy == null || xy.length() != 2) return new Vector2[0];
            vertices[i] = new Vector2((float) xy.optDouble(0), (float) xy.optDouble(1));
            if (!(vertices[i].len2() < Float.MAX_VALUE)) return new Vector2[0];
        }
        return vertices;
    }

    Vector2[] world(GuestRig rig) {
        return transform(rig.bone(bone), corners);
    }

    static Vector2[] transform(Bone bone, Vector2[] corners) {
        if (bone == null || corners.length == 0) return null;
        Vector2[] result = new Vector2[corners.length];
        for (int i = 0; i < corners.length; i++) result[i] = bone.localToWorld(corners[i].cpy());
        return result;
    }

    static Vector2 center(Vector2[] poly) {
        Vector2 p = new Vector2();
        for (Vector2 v : poly) p.add(v);
        return p.scl(1f / poly.length);
    }

    static boolean contains(Vector2[] poly, Vector2 p) {
        if (poly == null) return false;
        Vector2 a = poly[poly.length - 1];
        boolean hit = false;
        for (Vector2 b : poly) {
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x)
                hit = !hit;
            a = b;
        }
        return hit;
    }

    static boolean overlaps(Vector2[] a, Vector2[] b) {
        if (a == null || b == null) return false;
        for (Vector2[] poly : new Vector2[][] {a, b}) {
            Vector2 last = poly[poly.length - 1];
            for (Vector2 p : poly) {
                Vector2 edge = p.cpy().sub(last);
                float lo = Float.MAX_VALUE, hi = -lo, lo2 = lo, hi2 = hi;
                for (Vector2 v : a) {
                    float d = v.crs(edge);
                    lo = Math.min(lo, d);
                    hi = Math.max(hi, d);
                }
                for (Vector2 v : b) {
                    float d = v.crs(edge);
                    lo2 = Math.min(lo2, d);
                    hi2 = Math.max(hi2, d);
                }
                if (hi < lo2 || hi2 < lo) return false;
                last = p;
            }
        }
        return true;
    }

    static Vector2 constrain(Vector2[] zone, Vector2 desired) {
        if (zone == null || zone.length != 4) return null;
        Vector2 u = zone[3].cpy().sub(zone[0]),
                v = zone[1].cpy().sub(zone[0]),
                d = desired.cpy().sub(zone[0]);
        float determinant = u.crs(v);
        if (Math.abs(determinant) < 1e-6) return null;
        return zone[0].cpy()
                .mulAdd(u, Math.max(0, Math.min(1, d.crs(v) / determinant)))
                .mulAdd(v, Math.max(0, Math.min(1, u.crs(d) / determinant)));
    }
}

package com.hemanager.motion;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

final class Framing {
    record Box(float x, float y, float w, float h) {
        boolean valid() {
            return w > 0 && h > 0 && Float.isFinite(x + w) && Float.isFinite(y + h);
        }
    }

    static Box mask(List<Box> masks) {
        if (masks.size() != 4) return null;
        float left = Float.POSITIVE_INFINITY, right = -left, bottom = left, top = right;
        int wide = 0;
        for (Box m : masks) {
            if (!m.valid()) return null;
            if (m.w > m.h) {
                wide++;
                bottom = Math.min(bottom, m.y + m.h);
                top = Math.max(top, m.y);
            } else {
                left = Math.min(left, m.x + m.w);
                right = Math.max(right, m.x);
            }
        }
        if (wide != 2 || left >= right || bottom >= top) return null;
        for (Box m : masks) {
            if (m.w > m.h ? m.x >= left || m.x + m.w <= right : m.y >= bottom || m.y + m.h <= top)
                return null;
        }
        return new Box(left, bottom, right - left, top - bottom);
    }

    static Box choose(Box exported, JSONObject ui, boolean linked) {
        float signed = ui == null ? 0 : (float) ui.optDouble("scale", 0);
        float scale = Math.abs(signed);
        JSONArray pos = ui == null ? null : ui.optJSONArray("pos");
        if (pos != null
                && scale > 0
                && (linked
                        || !exported.valid()
                        || Math.max(exported.w, exported.h) * scale > 6000
                        || !Rules.useExportedBounds(exported.w, exported.h))) {
            Box prefab =
                    new Box(
                            (-1280 - (float) pos.optDouble(0)) / scale,
                            (-720 - (float) pos.optDouble(1)) / scale,
                            2560 / scale,
                            1440 / scale);
            if (prefab.valid()) return prefab;
        }
        if (!exported.valid() || !Rules.useExportedBounds(exported.w, exported.h)) return null;
        return signed < 0
                ? new Box(-exported.x - exported.w, exported.y, exported.w, exported.h)
                : exported;
    }

    // Camera offsets are in world units. Keep the original pinch focus under the moving midpoint.
    float zoom = 1, dx, dy;

    void reset() {
        zoom = 1;
        dx = dy = 0;
    }

    void move(float oldX, float oldY, float x, float y, float factor, float unit) {
        float next = Math.max(.4f, Math.min(8, zoom * factor));
        dx += (oldX - x * zoom / next) * unit;
        dy -= (oldY - y * zoom / next) * unit;
        zoom = next;
    }
}

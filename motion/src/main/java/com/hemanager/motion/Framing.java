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
                        || exported.w * scale > 4096 && exported.h * scale > 2304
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

    // Include initially enabled touch points without shrinking the scene where the
    // target aspect ratio already has enough spare space. Ignore distant helper nodes.
    static Box interactive(Box frame, List<JSONObject> zones) {
        float l = frame.x, b = frame.y, r = l + frame.w, t = b + frame.h;
        float margin = .025f * Math.min(frame.w, frame.h);
        for (JSONObject a : zones) {
            JSONArray rect = a.optJSONArray("rects").optJSONArray(0);
            if (rect == null) continue;
            float x = (float) rect.optDouble(0), y = (float) rect.optDouble(1);
            if (!(Math.abs(x - frame.x - frame.w / 2) <= frame.w
                    && Math.abs(y - frame.y - frame.h / 2) <= frame.h)) continue;
            if (x < frame.x) l = Math.min(l, x - margin);
            if (x > frame.x + frame.w) r = Math.max(r, x + margin);
            if (y < frame.y) b = Math.min(b, y - margin);
            if (y > frame.y + frame.h) t = Math.max(t, y + margin);
        }
        return new Box(l, b, r - l, t - b);
    }

    // Camera offsets are in world units. Keep the original pinch focus under the moving midpoint.
    enum Mode {
        FIT,
        FILL,
        ORIGINAL
    }

    Mode mode = Mode.FIT;
    float zoom = 1, dx, dy;

    float unit(Box box, int w, int h) {
        float x = box.w / w, y = box.h / h;
        return (mode == Mode.FILL ? Math.min(x, y) : Math.max(x, y)) / zoom;
    }

    // Store offsets as fractions of the original frame, independent of pixels and orientation.
    String encode(Box frame) {
        return mode.name() + "," + zoom + "," + dx / frame.w + "," + dy / frame.h;
    }

    void restore(Box frame, String state) {
        reset();
        if (state == null) return;
        try {
            String[] parts = state.split(",");
            if (parts.length != 4) return;
            float z = Float.parseFloat(parts[1]),
                    x = Float.parseFloat(parts[2]) * frame.w,
                    y = Float.parseFloat(parts[3]) * frame.h;
            if (z >= .4f && z <= 8 && Float.isFinite(x) && Float.isFinite(y)) {
                mode = Mode.valueOf(parts[0]);
                zoom = z;
                dx = x;
                dy = y;
            }
        } catch (IllegalArgumentException ignored) {
            reset();
        }
    }

    void reset() {
        mode = Mode.FIT;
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

package com.hemanager.motion;

import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.esotericsoftware.spine.Slot;

import org.json.*;

import java.util.*;

/** Handles temporary slot suppression without resetting animated attachment colours. */
final class Props {
    private final Map<String, Slot[]> bindings = new HashMap<>();
    private final Set<String> removed = new LinkedHashSet<>();
    private final List<Slot> hidden = new ArrayList<>();
    private final Rig rig;
    private final Texture image;
    private float[] alpha = new float[0];
    private JSONObject held;
    float x, y;

    Props(Rig rig, List<JSONObject> actions) {
        this.rig = rig;
        for (JSONObject a : actions) {
            JSONObject p = a.optJSONObject("object");
            if (p == null || p.has("layer")) continue;
            JSONArray names = p.optJSONArray("slots");
            Slot[] slots = new Slot[names == null ? 0 : names.length()];
            for (int i = 0; i < slots.length; i++)
                slots[i] = rig.skeleton.findSlot(names.optString(i));
            bindings.put(a.optString("id"), slots);
        }
        image = rig.prop;
    }

    private void update() {
        hidden.clear();
        for (String id : removed)
            for (Slot slot : bindings.get(id))
                if (slot != null && !hidden.contains(slot)) hidden.add(slot);
        if (alpha.length < hidden.size()) alpha = new float[hidden.size()];
    }

    boolean isRemoved(JSONObject a) {
        return removed.contains(a.optString("id"));
    }

    boolean holding() {
        return held != null;
    }

    void restore(JSONObject a) {
        removed.remove(a.optString("id"));
        update();
    }

    boolean begin(JSONObject a) {
        String id = a.optString("id");
        if (!bindings.containsKey(id) || image == null || removed.contains(id)) return false;
        held = a;
        JSONArray rect = object().optJSONArray("rect");
        x = (float) rect.optDouble(0);
        y = (float) rect.optDouble(1);
        removed.add(id);
        update();
        return true;
    }

    private JSONObject object() {
        return held.optJSONObject("object");
    }

    void move(float dx, float dy) {
        x += dx;
        y += dy;
    }

    String drop(boolean cancelled) {
        if (held == null) return "";
        String name = cancelled ? "" : Rules.target(object(), x, y);
        if (cancelled || !name.isEmpty()) restore(held);
        held = null;
        return name;
    }

    void hide() {
        for (int i = 0; i < hidden.size(); i++) {
            Slot slot = hidden.get(i);
            alpha[i] = slot.getColor().a;
            slot.getColor().a = 0;
        }
    }

    void restoreColors() {
        for (int i = 0; i < hidden.size(); i++) hidden.get(i).getColor().a = alpha[i];
    }

    void draw(PolygonSpriteBatch batch, ShapeRenderer shapes) {
        if (held == null) return;
        JSONArray rect = object().optJSONArray("rect");
        float w = (float) rect.optDouble(2), h = (float) rect.optDouble(3);
        batch.setProjectionMatrix(rig.camera.combined);
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        batch.begin();
        batch.draw(
                image,
                x - w / 2,
                y - h / 2,
                w / 2,
                h / 2,
                w,
                h,
                1,
                1,
                (float) rect.optDouble(4, 0),
                0,
                0,
                image.getWidth(),
                image.getHeight(),
                false,
                false);
        batch.end();
        JSONArray targets = object().optJSONArray("targets");
        shapes.setProjectionMatrix(rig.camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Line);
        shapes.setColor(.3f, 1, .7f, 1);
        for (int i = 0; targets != null && i < targets.length(); i++) {
            JSONArray t = targets.optJSONArray(i);
            shapes.circle(
                    (float) t.optDouble(0),
                    (float) t.optDouble(1),
                    (float) object().optDouble("radius"),
                    32);
        }
        shapes.end();
    }
}

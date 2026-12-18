package com.hemanager.motion;

import android.util.Log;

import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.esotericsoftware.spine.AnimationState;
import com.esotericsoftware.spine.AnimationState.TrackEntry;
import com.esotericsoftware.spine.Event;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;

/** The GL thread owns all Spine state. Input and deadlines share the animation clock. */
final class TouchPlan {
    interface Switch {
        void change(String id, JSONObject sw);
    }

    private final Rig rig;
    private final MotionActivity owner;
    private final Switch switcher;
    private final Map<String, JSONObject> byId = new HashMap<>();
    private final List<JSONObject> actions = new ArrayList<>();
    private final Map<String, Boolean> active = new HashMap<>();
    private final Set<String> clicked = new HashSet<>();
    private final Map<String, Integer> variants = new HashMap<>();
    private final List<Layer> layers = new ArrayList<>();
    private final List<String> events = new ArrayList<>();
    private float now, debounce, idleAt;
    private JSONObject pendingIdle, pressed;
    private int prevX, prevY;
    private float distance;
    private Layer drag;
    private float pressedAt;
    private int demoIndex;
    private float nextDemo = 1;
    int lensX, lensY;
    float lensWidth, lensHeight;
    JSONArray lensSlots;

    String overlay() {
        for (JSONObject a : actions) {
            JSONObject prop = a.optJSONObject("object");
            if (prop != null && prop.has("layer")) {
                lensSlots = prop.optJSONArray("slots");
                lensWidth = (float) prop.optJSONArray("rect").optDouble(2);
                lensHeight = (float) prop.optJSONArray("rect").optDouble(3);
                return prop.optString("layer");
            }
        }
        return "";
    }

    boolean lensActive() {
        return pressed != null && pressed.optInt("gesture") == 6 && now - pressedAt >= .3f;
    }

    void nextScene() {
        for (JSONObject a : actions) {
            if (a.optJSONObject("switch") != null && a.optJSONObject("switch").has("via")) {
                start(a, true, 0);
                return;
            }
        }
    }

    // QA uses the same hit test and gesture code as touch input.
    void replay() {
        if (now < nextDemo || layer(1) != null) return;
        String id;
        if (rig.scene.id.contains("ra05")) {
            String[] steps = {"5", "7", "11", "2", "2", "6", "6"};
            id = steps[demoIndex++ % steps.length];
        } else if (rig.scene.id.contains("skin131_ra")) id = "6";
        else if (rig.scene.id.contains("mareerouge06b")) {
            String[] steps = {"13", "20", "12", "11", "24"};
            id = steps[demoIndex++ % steps.length];
        } else return;
        nextDemo = now + 1.1f;
        JSONObject a = byId.get(id);
        if (a == null || !visible(a)) return;
        JSONArray p = a.optJSONArray("rects").optJSONArray(0);
        down((float) p.optDouble(0), (float) p.optDouble(1), 600, 600);
        if (drag != null) move(600, 420);
        up(600, drag == null ? 600 : 420);
    }

    JSONObject transition(String target) {
        for (JSONObject a : actions) {
            JSONObject sw = a.optJSONObject("switch");
            if (sw != null && target.equals(sw.optString("target"))) return sw;
        }
        JSONObject tip = rig.scene.data.optJSONObject("tipSwitch");
        return tip != null && target.equals(tip.optString("target")) ? tip : null;
    }

    void preview(String name) {
        if (rig.skeleton.getData().findAnimation(name) == null) return;
        try {
            JSONObject a = name.equals("in") ? rig.scene.data.optJSONObject("intro") : null;
            if (a == null) a = new JSONObject().put("id", "preview").put("name", name);
            start(a, true, 0);
        } catch (org.json.JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static class Layer {
        JSONObject a;
        TrackEntry entry;
        int track, step;
        float target, progress, since, deadline;
        int repeats;
        boolean hold, manual, finalStep;
    }

    TouchPlan(Rig rig, MotionActivity owner, Switch switcher) {
        this.rig = rig;
        this.owner = owner;
        this.switcher = switcher;
        JSONArray raw = rig.scene.data.optJSONArray("actions");
        for (int i = 0; raw != null && i < raw.length(); i++) {
            JSONObject a = raw.optJSONObject(i);
            if (a == null) continue;
            byId.put(a.optString("id"), a);
            actions.add(a);
        }
        rig.state.clearListeners();
        rig.state.addListener(
                new AnimationState.AnimationStateAdapter() {
                    @Override
                    public void event(TrackEntry entry, Event event) {
                        String name = event.getData().getName();
                        if (name.startsWith("TriggerIndex_") || name.startsWith("Triggerlndex_"))
                            events.add(name.substring(name.indexOf('_') + 1));
                        else if (name.equalsIgnoreCase("SpineUI")) owner.info("专属面板暂请在 HE 网页互动中打开");
                    }
                });
    }

    private Layer layer(int track) {
        for (int i = 0; i < layers.size(); i++)
            if (layers.get(i).track == track) return layers.get(i);
        return null;
    }

    private Layer ref(String id) {
        JSONObject a = byId.get(id);
        return a == null ? null : layer(Rules.track(a));
    }

    private boolean visible(JSONObject a) {
        String id = a.optString("id");
        if (active.containsKey(id) ? !active.get(id) : a.optBoolean("hidden")) return false;
        JSONArray c = a.optJSONArray("conditions");
        if (c != null) {
            Layer l = ref(c.optString(0));
            if (!Rules.condition(c, l != null, l == null ? 0 : l.progress)) return false;
        }
        JSONArray required = a.optJSONArray("needClicks");
        for (int i = 0; required != null && i < required.length(); i++)
            if (!clicked.contains(required.optString(i))) return false;
        JSONArray locks = a.optJSONArray("noClick");
        for (int i = 0; locks != null && i < locks.length(); i++) {
            Layer l = ref(locks.optString(i));
            if (l != null && l.progress > 0) return false;
        }
        return true;
    }

    private void activate(JSONObject a, boolean invert) {
        JSONObject flags = a.optJSONObject("activation");
        if (flags == null) return;
        for (Iterator<String> it = flags.keys(); it.hasNext(); ) {
            String key = it.next();
            active.put(key, (flags.optInt(key) == 1) != invert);
        }
    }

    private void remove(Layer l) {
        if (l == null) return;
        if (l.step > 0) activate(l.a, true);
        layers.remove(l);
        rig.state.setEmptyAnimation(l.track, l.step > 0 ? .1f : .35f);
    }

    // The HE schema maps source track numbers to destination action ids.
    private Map<String, Integer> snapshot() {
        Map<String, Integer> steps = new HashMap<>();
        for (Layer l : layers) if (l.step > 0) steps.put(String.valueOf(l.track), l.step);
        return steps;
    }

    private void inherit(Map<String, Integer> saved, JSONObject map) {
        if (map == null || saved == null) return;
        for (Iterator<String> it = map.keys(); it.hasNext(); ) {
            String from = it.next();
            Integer step = saved.get(from);
            JSONObject a = byId.get(map.optString(from));
            if (a == null) continue;
            if (step == null) {
                remove(layer(Rules.track(a)));
                continue;
            }
            JSONArray steps = a.optJSONArray("clicks");
            if (steps != null && step <= steps.length()) start(a, true, step);
        }
    }

    void resume(TouchPlan old, JSONObject change) {
        if (change == null) return;
        start(byId.get(change.optString("follow")), true, 0);
        if (old != null) inherit(old.snapshot(), change.optJSONObject("map"));
    }

    private String variant(JSONObject a) {
        String id = a.optString("id");
        JSONArray order = a.optJSONArray("order");
        if (order != null && order.length() > 0) {
            int n = (variants.containsKey(id) ? variants.get(id) + 1 : 0) % order.length();
            variants.put(id, n);
            return order.optString(n);
        }
        JSONArray random = a.optJSONArray("random");
        if (random != null) {
            double weight = 0;
            for (int i = 0; i < random.length(); i++) weight += random.optJSONArray(i).optDouble(1);
            weight *= Math.random();
            for (int i = 0; i < random.length(); i++) {
                JSONArray pair = random.optJSONArray(i);
                if ((weight -= pair.optDouble(1)) <= 0) {
                    variants.put(id, i);
                    return pair.optString(0);
                }
            }
        }
        return a.optString("name");
    }

    private void start(JSONObject a, boolean force, int restored) {
        if (a == null) return;
        String id = a.optString("id");
        int track = Rules.track(a);
        Layer old = layer(track);
        JSONArray steps = a.optJSONArray("clicks");
        boolean multi = steps != null && steps.length() > 0 && track > 1;
        JSONObject repeat = a.optJSONObject("actions");
        if (!force
                && (now < debounce
                        || !visible(a)
                        || (layer(1) != null
                                && repeat == null
                                && (track == 1
                                        || a.optInt("needIdle") == 1
                                        || a.optInt("guochange") == 1))
                        || (multi && old != null && !old.hold))) return;
        if (repeat != null && old != null) {
            if (!old.a.optString("id").equals(id)
                    || old.repeats <= 0
                    || old.progress < repeat.optDouble("stopPerc")
                    || old.progress > repeat.optDouble("stopLimit")) return;
            old.repeats--;
            old.progress = (float) repeat.optDouble("stopPerc");
            old.hold = false;
            old.target = 1;
            debounce = now + .5f;
            return;
        }
        JSONObject change = restored == 0 ? a.optJSONObject("switch") : null;
        if (change != null && change.optInt("ms") == 0) {
            switcher.change(change.optString("target"), change);
            return;
        }
        JSONArray reset = restored == 0 ? a.optJSONArray("reset7") : null;
        for (int i = 0; reset != null && i < reset.length(); i++) remove(ref(reset.optString(i)));
        old = layer(track);
        int step =
                multi
                        ? (restored > 0
                                ? restored
                                : (old == null ? 1 : old.step % steps.length() + 1))
                        : 0;
        String name = restored > 0 ? a.optString("name") : variant(a);
        if (restored == 0) {
            clicked.add(id);
            if (!name.isEmpty()) debounce = now + .5f;
            if (a.optJSONObject("idle") != null) {
                pendingIdle = a;
                idleAt = now + a.optJSONObject("idle").optInt("delay") / 1000f;
            }
            JSONArray audio = a.optJSONArray("audio");
            if (audio != null && audio.length() > 0) {
                int n = multi ? step - 1 : variants.containsKey(id) ? variants.get(id) : 0;
                JSONObject voice = audio.optJSONObject(n % audio.length());
                if (voice != null)
                    owner.speak(rig.scene.id, voice.optString("file"), voice.optString("text"));
            }
        }
        activate(a, step > 0 && step % 2 == 0);
        if (rig.skeleton.getData().findAnimation(name) != null) {
            Layer l = new Layer();
            l.a = a;
            l.track = track;
            l.step = step;
            l.since = now;
            l.target =
                    multi
                            ? (float) steps.optDouble(step - 1, 1)
                            : repeat == null ? 1 : (float) repeat.optDouble("stopPerc", 1);
            l.repeats = repeat == null ? 0 : repeat.optInt("stopCount", 3);
            l.finalStep = multi && step == steps.length();
            l.progress = restored > 0 ? l.target : step > 1 && old != null ? old.progress : 0;
            l.entry = rig.state.setAnimation(track, name, false);
            l.entry.setMixDuration(a.optInt("noFade") == 1 || restored > 0 ? 0 : .2f);
            l.entry.setTimeScale(0);
            pose(l);
            if (old != null) layers.remove(old);
            layers.add(l);
            if (restored > 0) hold(l);
            if (a.optJSONObject("drag") != null && !force) {
                l.manual = true;
                drag = l;
            }
            Log.i(
                    "HEMotion",
                    "play id=" + id + " clip=" + name + " track=" + track + " step=" + step);
        } else if (a.has("nextClick")) events.add(a.optString("nextClick"));
        if (change != null) switcher.change(change.optString("target"), change);
    }

    private void pose(Layer l) {
        l.entry.setTrackTime(l.progress * l.entry.getAnimationEnd());
    }

    private void hold(Layer l) {
        l.hold = true;
        int ms = l.a.optInt("timeout");
        l.deadline = ms > 0 && l.step > 0 ? now + ms / 1000f : Float.POSITIVE_INFINITY;
    }

    void tick(float dt) {
        now += dt;
        int n = events.size();
        for (int i = 0; i < n; i++) start(byId.get(events.get(i)), true, 0);
        if (n > 0) events.subList(0, n).clear();
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            if (l.manual) continue;
            if (l.hold) {
                if (now < l.deadline) continue;
                if (l.step > 0) {
                    l.target = 0;
                    l.finalStep = true;
                }
                l.hold = false;
            }
            float d = l.target - l.progress;
            if (Math.abs(d) < 1e-6f && now > l.since) {
                JSONObject repeat = l.a.optJSONObject("actions");
                if (repeat != null && l.target != 1) {
                    l.target = 1;
                    l.hold = true;
                    l.deadline = now + (float) repeat.optDouble("stopTime");
                    continue;
                }
                if (l.step > 0 && !l.finalStep) hold(l);
                else {
                    if (l.a.has("nextClick")) events.add(l.a.optString("nextClick"));
                    if (l.step > 0
                            || l.track == 1
                            || l.a.has("drag")
                            || l.a.optInt("noFade") == 1
                            || l.a.optInt("guochange") == 1) remove(l);
                    else hold(l);
                }
                continue;
            }
            l.progress +=
                    Math.signum(d)
                            * Math.min(
                                    Math.abs(d), dt / Math.max(.001f, l.entry.getAnimationEnd()));
            pose(l);
        }
        if (pendingIdle == null || now < idleAt) return;
        JSONObject idle = pendingIdle.optJSONObject("idle");
        Map<String, Integer> saved = snapshot();
        JSONArray keep = idle.optJSONArray("keep");
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            boolean retain = l.track == Rules.track(pendingIdle);
            for (int j = 0; keep != null && j < keep.length(); j++)
                if (ref(keep.optString(j)) == l) retain = true;
            if (!retain) remove(l);
        }
        String name = Rules.idleName(idle);
        if (rig.skeleton.getData().findAnimation(name) != null)
            rig.state.setAnimation(0, name, true);
        inherit(saved, pendingIdle.optJSONObject("inherit"));
        Log.i("HEMotion", "idle=" + name);
        pendingIdle = null;
    }

    boolean busy() {
        return layer(1) != null;
    }

    boolean hasPanel() {
        return false;
    }

    boolean fallback() {
        return false;
    }

    boolean down(float x, float y, int px, int py) {
        pressedAt = now;
        lensX = prevX = px;
        lensY = prevY = py;
        distance = 0;
        pressed = null;
        drag = null;
        for (int i = actions.size() - 1; i >= 0; i--) {
            JSONObject a = actions.get(i);
            JSONArray zones = a.optJSONArray("rects");
            if (zones == null || !visible(a)) continue;
            for (int j = 0; j < zones.length(); j++) {
                if (!Rules.hit(zones.optJSONArray(j), x, y)) continue;
                pressed = a;
                if (a.optJSONObject("drag") != null && a.optInt("gesture") != 0) {
                    Layer l = layer(Rules.track(a));
                    if (l != null && l.a == a && l.hold && l.deadline == Float.POSITIVE_INFINITY) {
                        drag = l;
                        l.hold = false;
                        l.manual = true;
                    } else if (l == null) start(a, false, 0);
                }
                return true;
            }
        }
        return false;
    }

    void move(int x, int y) {
        int dx = x - prevX, dy = y - prevY;
        lensX = prevX = x;
        lensY = prevY = y;
        distance += Math.abs(dx) + Math.abs(dy);
        if (drag == null || !layers.contains(drag)) return;
        JSONObject cfg = drag.a.optJSONObject("drag");
        drag.progress =
                Rules.drag(
                        drag.a.optInt("gesture"),
                        dx,
                        dy,
                        drag.progress,
                        (float) cfg.optDouble("speed", 2),
                        (float) cfg.optDouble("limitPerc", 1));
        pose(drag);
    }

    void up(int x, int y) {
        move(x, y);
        if (drag != null) {
            JSONObject d = drag.a.optJSONObject("drag");
            float split = (float) d.optDouble("splitPerc", 1);
            float stop = (float) d.optDouble("stopTime", -1);
            Log.i("HEMotion", "drag progress=" + drag.progress + " split=" + split);
            drag.manual = false;
            drag.hold = true;
            drag.deadline = stop < 0 ? Float.POSITIVE_INFINITY : now + stop;
            drag.target = split != 1 && drag.progress > split - .01f ? 1 : 0;
            drag = null;
        } else if (distance < 24 && pressed != null && pressed.optJSONObject("drag") == null) {
            if (pressed.optInt("gesture") == 6) {
                pressed = null;
                return;
            }
            if (pressed.has("object")) owner.info("道具互动暂请在 HE 网页中打开");
            else start(pressed, false, 0);
        }
        pressed = null;
    }

    void cancel() {
        if (drag != null) remove(drag);
        drag = null;
        pressed = null;
    }

    void draw(ShapeRenderer shapes) {
        shapes.setProjectionMatrix(rig.camera.combined);
        shapes.begin(ShapeRenderer.ShapeType.Line);
        for (int k = 0; k < actions.size(); k++) {
            JSONObject a = actions.get(k);
            if (!visible(a)) continue;
            if (a.has("switch")) shapes.setColor(.3f, 1, .7f, 1);
            else if (a.optInt("gesture") > 0) shapes.setColor(1, .8f, .3f, 1);
            else shapes.setColor(.45f, .82f, 1, 1);
            JSONArray rects = a.optJSONArray("rects");
            for (int i = 0; rects != null && i < rects.length(); i++) {
                JSONArray p = rects.optJSONArray(i);
                float w = (float) p.optDouble(2), h = (float) p.optDouble(3);
                shapes.rect(
                        (float) p.optDouble(0) - w / 2,
                        (float) p.optDouble(1) - h / 2,
                        w / 2,
                        h / 2,
                        w,
                        h,
                        1,
                        1,
                        (float) p.optDouble(4, 0));
            }
        }
        shapes.end();
    }
}

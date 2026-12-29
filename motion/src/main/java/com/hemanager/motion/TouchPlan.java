package com.hemanager.motion;

import com.badlogic.gdx.math.Vector3;
import com.esotericsoftware.spine.Animation;
import com.esotericsoftware.spine.AnimationState.TrackEntry;
import com.esotericsoftware.spine.Bone;
import com.esotericsoftware.spine.Event;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.*;

/** The GL thread owns all Spine state. Input and deadlines share the animation clock. */
final class TouchPlan implements Challenge.Player {
    interface Switch {
        void change(String id, JSONObject sw);
    }

    private final Rig rig;

    interface Output {
        void speak(String id, String file, String text);

        void clearVoice();

        void panel(Challenge.Frame state);

        void trace(String message);

        default void hit(String scene, String action) {}

        int viewWidth();

        int pixelWidth();

        int pixelHeight();

        int touchSlop();

        default void flash(float x, float y) {}

        default int radiusPixels() {
            return 0;
        }

        // Gesture deadlines are measured in real time even at 0.5x or 2x playback.
        default long inputNanos() {
            return System.nanoTime();
        }

        String replayStep(String id, int step);
    }

    private final Output owner;
    private final Switch switcher;
    private final Map<String, JSONObject> byId = new HashMap<>();
    private final List<JSONObject> actions = new ArrayList<>();
    private final Map<String, Boolean> active = new HashMap<>();
    private final Set<String> clicked = new HashSet<>();
    private final Map<String, Integer> variants = new HashMap<>();
    private final List<Layer> layers = new ArrayList<>();
    // Action IDs belong to the whole outfit. Keep only step numbers, never old rigs or entries.
    private final Map<String, Integer> inactiveSteps = new HashMap<>();
    private final List<String> events = new ArrayList<>();
    private final List<String> taps = new ArrayList<>();
    private final Random random = new Random();
    private final Map<String, Integer> voices = new HashMap<>();
    private final Challenge.Kind kind;
    private Challenge game;
    private float panelAt;
    private boolean exiting;
    private int tapIndex;
    private String follow;
    private float followAt;
    final Props props;
    private boolean lensHeld;
    private float now, idleAt;
    private JSONObject buffered;
    private JSONObject pendingIdle, pressed;
    private int prevX, prevY;
    private float distance;
    private Layer drag;
    private long pressedAt;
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
        return lensHeld;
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
        String id = owner.replayStep(rig.scene.id, demoIndex++);
        if (id == null) return;
        nextDemo = now + 1.1f;
        JSONObject a = byId.get(id);
        if (a == null || !visible(a)) return;
        JSONArray p = a.optJSONArray("rects").optJSONArray(0);
        down((float) p.optDouble(0), (float) p.optDouble(1), 600, 600, owner.inputNanos());
        if (drag != null) move(600, 420);
        up(600, drag == null ? 600 : 420);
    }

    JSONObject prepareTransition(String target) {
        for (JSONObject a : actions) {
            JSONObject sw = a.optJSONObject("switch");
            if (sw != null && target.equals(sw.optString("target")) && visible(a)) {
                // The scene menu and retry route skip play(), including the switch's resets.
                resetSteps(a);
                return sw;
            }
        }
        JSONObject tip = rig.scene.data.optJSONObject("tipSwitch");
        return tip != null && target.equals(tip.optString("target")) ? tip : null;
    }

    void preview(String name) {
        if (rig.skeleton.getData().findAnimation(name) == null) return;
        try {
            JSONObject a = name.equals("in") ? rig.scene.data.optJSONObject("intro") : null;
            if (name.equals("in")) {
                for (int i = layers.size() - 1; i >= 0; i--)
                    if (layers.get(i).a.optInt("inIgnore") == 0) remove(layers.get(i));
                events.clear();
                follow = null;
                pendingIdle = null;
            } else {
                for (JSONObject item : actions)
                    if (item.optBoolean("subAction") && item.optString("name").equals(name)) {
                        a = item;
                        break;
                    }
            }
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
        boolean hold, manual, finalStep, ignorePanel;
        float last = -1;
        Event[] cues;
    }

    TouchPlan(Rig rig, Output owner, Switch switcher) {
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
        kind = Challenge.Kind.of(rig.scene.data.optString("model", rig.scene.id));
        props = new Props(rig, actions);
        infer();
        rig.interactive = Framing.interactive(rig.frame, zones());
    }

    private boolean exists(String name) {
        return !name.isEmpty() && rig.skeleton.getData().findAnimation(name) != null;
    }

    private void infer() {
        for (JSONObject a : actions)
            if (a.optJSONArray("rects") != null && a.optJSONArray("rects").length() > 0) return;
        Framing.Box f = rig.frame;
        float size = Math.min(f.w(), f.h()) * .26f;
        JSONObject tip = rig.scene.data.optJSONObject("tipSwitch");
        boolean inferred = false;
        for (Bone b : rig.skeleton.getBones()) {
            String marker = b.getData().getName().toLowerCase(Locale.ROOT);
            if (!marker.matches("tip_?[0-9]+")) continue;
            float x = b.getWorldX(), y = b.getWorldY();
            if (x < f.x() || x > f.x() + f.w() || y < f.y() || y > f.y() + f.h()) continue;
            String id = marker.replaceFirst("^tip_?", "");
            boolean change = tip != null && id.equals(tip.optString("tip"));
            String name = "";
            for (Animation clip : rig.skeleton.getData().getAnimations()) {
                String n = clip.getName();
                if (n.matches("(?i)(click|tap|touch)_?" + id)) {
                    name = n;
                    break;
                }
                if (n.matches("(?i)(click|tap|touch)_?" + id + "_[0-9]+")
                        && (name.isEmpty() || Rules.clipOrder(n, name) < 0)) name = n;
            }
            if (!change && name.isEmpty()) continue;
            x = Math.max(f.x() + size / 2, Math.min(x, f.x() + f.w() - size / 2));
            y = Math.max(f.y() + size / 2, Math.min(y, f.y() + f.h() - size / 2));
            try {
                JSONArray r = new JSONArray().put(x).put(y).put(size).put(size).put(0);
                JSONObject a =
                        new JSONObject()
                                .put("id", "tip" + id)
                                .put("name", change ? "guochang" : name)
                                .put("rects", new JSONArray().put(r));
                if (change) a.put("switch", tip);
                else if (!taps.contains(name)) taps.add(name);
                actions.add(a);
                inferred = true;
            } catch (org.json.JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        if (!inferred) {
            for (Animation clip : rig.skeleton.getData().getAnimations())
                if (clip.getName().matches("(?i)(click|touch|tap).*")) taps.add(clip.getName());
            Collections.sort(taps, Rules::clipOrder);
        }
    }

    private boolean entering() {
        Layer body = layer(1);
        return body != null && body.entry.getAnimation().getName().equals("in");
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
        if (entering()) return false;
        String id = a.optString("id");
        if (active.containsKey(id) ? !active.get(id) : a.optBoolean("hidden")) return false;
        return allowed(a, false);
    }

    private boolean allowed(JSONObject a, boolean force) {
        JSONArray c = a.optJSONArray("conditions");
        if (c != null) {
            Layer l = ref(c.optString(0));
            if (!Rules.condition(c, l != null, l == null ? 0 : l.progress)) return false;
        }
        if (force) return true;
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

    private void resetSteps(JSONObject a) {
        JSONArray reset = a.optJSONArray("reset7");
        for (int i = 0; reset != null && i < reset.length(); i++) {
            String key = reset.optString(i);
            inactiveSteps.remove(key);
            remove(ref(key));
        }
    }

    // The HE schema maps source track numbers to destination action ids.
    private Map<String, Integer> snapshot() {
        Map<String, Integer> steps = new HashMap<>();
        for (Layer l : layers)
            if (l.step > 0 && !l.finalStep) steps.put(String.valueOf(l.track), l.step);
        return steps;
    }

    private void restoreStep(JSONObject a, int step) {
        JSONArray steps = a.optJSONArray("clicks");
        if (steps != null
                && step < steps.length()
                && steps.optDouble(step - 1, 0) > 0
                && exists(a.optString("name"))) start(a, true, step);
    }

    private void inherit(Map<String, Integer> saved, JSONObject map) {
        if (map == null || saved == null) return;
        for (Iterator<String> it = map.keys(); it.hasNext(); ) {
            String from = it.next();
            Integer step = saved.get(from);
            JSONObject a = byId.get(map.optString(from));
            if (a == null) continue;
            inactiveSteps.remove(a.optString("id"));
            if (step == null) {
                remove(layer(Rules.track(a)));
                continue;
            }
            restoreStep(a, step);
        }
    }

    void resume(TouchPlan old, JSONObject change) {
        if (change == null) return;
        if (kind == Challenge.Kind.RHYTHM) openGame();
        start(byId.get(change.optString("follow")), true, 0);
        JSONObject map = change.optJSONObject("map");
        if (old == null || map == null || map.length() == 0) return;
        // A mapped switch transfers shared tracks but also keeps scene-local controls
        // for the return trip. A switch without a map starts with a clean slate.
        inactiveSteps.putAll(old.inactiveSteps);
        for (Layer l : old.layers)
            if (l.step > 0 && !l.finalStep && !map.has(String.valueOf(l.track)))
                inactiveSteps.put(l.a.optString("id"), l.step);
        inherit(old.snapshot(), map);
        for (JSONObject a : actions) {
            Integer step = inactiveSteps.remove(a.optString("id"));
            if (step != null && layer(Rules.track(a)) == null) restoreStep(a, step);
        }
    }

    private String variant(JSONObject a) {
        String id = a.optString("id");
        JSONArray order = a.optJSONArray("order");
        if (order != null && order.length() > 0) {
            int n = (variants.containsKey(id) ? variants.get(id) + 1 : 0) % order.length();
            for (int i = 0; i < order.length(); i++, n = (n + 1) % order.length())
                if (exists(order.optString(n))) {
                    variants.put(id, n);
                    return order.optString(n);
                }
        }
        JSONArray random = a.optJSONArray("random");
        if (random != null) {
            double weight = 0;
            for (int i = 0; i < random.length(); i++)
                if (exists(random.optJSONArray(i).optString(0)))
                    weight += random.optJSONArray(i).optDouble(1);
            weight *= this.random.nextDouble();
            for (int i = 0; i < random.length(); i++) {
                JSONArray pair = random.optJSONArray(i);
                if (exists(pair.optString(0)) && (weight -= pair.optDouble(1)) < 0) {
                    variants.put(id, i);
                    return pair.optString(0);
                }
            }
        }
        return a.optString("name");
    }

    private void start(JSONObject a, boolean force, int restored) {
        play(a, force, restored, false);
    }

    private Layer blocker(JSONObject a) {
        int track = Rules.track(a);
        Layer old = layer(track);
        if (old != null && old.a == a && (a.has("actions") || a.has("drag") && !old.manual))
            return null;
        if (a.has("switch")
                && a.optJSONObject("switch") != null
                && !a.optJSONObject("switch").has("via")
                && a.optJSONObject("switch").optInt("ms") == 0) return null;
        if (layer(1) != null
                && (track == 1
                        || a.has("object")
                        || a.optInt("needIdle") == 1
                        || a.optInt("guochange") == 1)) return layer(1);
        if (old != null
                && (a.has("drag")
                        || old.manual
                        || !old.hold
                                && (a.has("clicks") || a.optInt("guochange") == 1 || old.a == a)))
            return old;
        return null;
    }

    private boolean canBuffer(Layer l) {
        return !l.manual
                && !l.hold
                && !l.a.has("nextClick")
                && !l.a.has("actions")
                && Math.abs(l.target - l.progress) * l.entry.getAnimationEnd() <= .15f;
    }

    private boolean play(JSONObject a, boolean force, int restored, boolean automatic) {
        if (a == null || restored == 0 && !allowed(a, force)) return false;
        JSONObject change = restored == 0 ? a.optJSONObject("switch") : null;
        // A direct scene hotspot (e.g. ASMR) has no body animation or bridge to wait for.
        if (change != null && change.optInt("ms") == 0 && !change.has("via")) {
            if (!force && !automatic && !visible(a)) return false;
            resetSteps(a);
            switcher.change(change.optString("target"), change);
            return true;
        }
        String id = a.optString("id");
        int track = Rules.track(a);
        Layer old = layer(track);
        JSONArray steps = a.optJSONArray("clicks");
        boolean multi = steps != null && steps.length() > 0 && track > 1;
        JSONObject repeat = a.optJSONObject("actions");
        if (!force) {
            if (!automatic && !visible(a)) return false;
            Layer blocked = blocker(a);
            if (blocked != null) {
                if (automatic
                        || buffered != null
                        || a.has("drag")
                        || a.has("object")
                        || !canBuffer(blocked)) return false;
                buffered = a;
                return true;
            }
        } else if (track == 1) buffered = null;
        if (repeat != null && old != null) {
            if (!old.a.optString("id").equals(id)
                    || old.repeats <= 0
                    || old.progress < repeat.optDouble("stopPerc")
                    || old.progress > repeat.optDouble("stopLimit")) return false;
            old.repeats--;
            old.progress = (float) repeat.optDouble("stopPerc");
            old.hold = false;
            old.target = 1;
            pose(old);
            return true;
        }
        if (restored == 0) resetSteps(a);
        old = layer(track);
        int step =
                multi
                        ? (restored > 0
                                ? restored
                                : (old == null || old.a != a ? 1 : old.step % steps.length() + 1))
                        : 0;
        String name = restored > 0 ? a.optString("name") : variant(a);
        if (restored == 0) {
            clicked.add(id);
            if (a.optJSONObject("idle") != null) {
                pendingIdle = a;
                idleAt = now + a.optJSONObject("idle").optInt("delay") / 1000f;
            }
            voice(a, multi ? step - 1 : variants.containsKey(id) ? variants.get(id) : -1);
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
            boolean continuing =
                    step > 1 && old != null && old.entry.getAnimation().getName().equals(name);
            l.entry = continuing ? old.entry : rig.state.setAnimation(track, name, false);
            if (!continuing)
                l.entry.setMixDuration(
                        a.optInt("noFade") == 1 || a.optBoolean("noFade") || restored > 0
                                ? 0
                                : Math.min(
                                        .2f,
                                        l.entry.getAnimationEnd()
                                                * Math.abs(l.target - l.progress)
                                                * .4f));
            l.entry.setTimeScale(0);
            l.ignorePanel = exiting;
            l.manual =
                    a.optJSONObject("drag") != null
                            && a.optInt("gesture") != 0
                            && !automatic
                            && !force;
            if (l.manual) l.entry.setMixDuration(0);
            for (Animation.Timeline t : l.entry.getAnimation().getTimelines())
                if (t instanceof Animation.EventTimeline line) l.cues = line.getEvents();
            // A continued step has already emitted every cue through its starting pose.
            // Do not dispatch a second panel or trigger an old track on the next tap.
            if (restored > 0 || continuing) l.last = l.progress * l.entry.getAnimationEnd() + 1e-6f;
            pose(l);
            if (old != null) layers.remove(old);
            layers.add(l);
            if (restored > 0) hold(l);
            if (l.manual) drag = l;
            owner.trace("play id=" + id + " clip=" + name + " track=" + track + " step=" + step);
        } else if (change == null) complete(a);
        if (change != null) switcher.change(change.optString("target"), change);
        owner.trace("zones=" + visibleCount());
        return true;
    }

    private void voice(JSONObject a, int index) {
        JSONArray lines = a == null ? null : a.optJSONArray("audio");
        String key = a == null ? "general" : a.optString("id");
        if (lines == null || lines.length() == 0) {
            if (a != null && (a.has("type") || !taps.contains(a.optString("name")))) return;
            lines = rig.scene.data.optJSONArray("voices");
            key = "general";
        }
        if (lines == null || lines.length() == 0) return;
        // The original client indexes variants and steps, but samples unbound dialogue.
        // Do not wrap to an unrelated line when the source omitted an indexed cue.
        int n;
        if (lines.length() == 1) n = 0;
        else if (index >= 0) n = index;
        else if (a != null && a.has("type"))
            n = a.has("actions") ? 0 : random.nextInt(lines.length());
        else {
            n = voices.containsKey(key) ? voices.get(key) : 0;
            voices.put(key, (n + 1) % lines.length());
        }
        JSONObject line = lines.optJSONObject(n);
        if (line != null) owner.speak(rig.scene.id, line.optString("file"), line.optString("text"));
        else owner.clearVoice();
    }

    private void complete(JSONObject a) {
        if (game != null) game.complete(a.optString("id"));
        if (a.has("nextClick")) {
            follow = a.optString("nextClick");
            followAt = now;
        }
    }

    private void pose(Layer l) {
        float time = l.progress * l.entry.getAnimationEnd();
        if (l.cues != null)
            for (Event cue : l.cues) {
                if (cue.getTime() <= l.last || cue.getTime() > time + 1e-6f) continue;
                String name = cue.getData().getName();
                if (name.equalsIgnoreCase("SpineUI")) {
                    if (!l.ignorePanel) events.add("SpineUI");
                } else if (name.matches("Trigger[Il]ndex_[0-9]+"))
                    events.add(name.substring(name.indexOf('_') + 1));
            }
        l.last = time + 1e-6f;
        l.entry.setTrackTime(time);
        if (l.track == 1
                && l.entry.getMixingFrom() == null
                && l.entry.getMixDuration() > 0
                && !l.manual)
            l.entry.setAlpha(Math.min(1, (now - l.since) / l.entry.getMixDuration()));
    }

    private void hold(Layer l) {
        l.hold = true;
        int ms = l.a.optInt("timeout");
        l.deadline = ms > 0 && l.step > 0 ? now + ms / 1000f : Float.POSITIVE_INFINITY;
    }

    void tick(float dt) {
        now += dt;
        if (pressed != null
                && pressed.optInt("gesture") == 6
                && !lensHeld
                && owner.inputNanos() - pressedAt >= 300000000L
                && !busy()) {
            lensHeld = true;
            clicked.add(pressed.optString("id"));
            voice(pressed, -1);
            owner.trace("lens begin");
        }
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
                    if (l.step > 0
                            || l.track == 1
                            || l.a.optJSONObject("drag") != null
                            || l.a.optInt("noFade") == 1
                            || l.a.optInt("guochange") == 1) remove(l);
                    else hold(l);
                }
                complete(l.a);
                continue;
            }
            l.progress +=
                    Math.signum(d)
                            * Math.min(
                                    Math.abs(d), dt / Math.max(.001f, l.entry.getAnimationEnd()));
            pose(l);
        }
        if (pendingIdle != null && now >= idleAt) changeIdle();
        if (follow != null && now >= followAt) {
            if (busy()) followAt = now;
            else {
                String key = follow;
                follow = null;
                play(byId.get(key), false, 0, true);
            }
        }
        if (buffered != null) {
            Layer blocked = blocker(buffered);
            if (!visible(buffered) || blocked != null && !canBuffer(blocked)) buffered = null;
            else if (blocked == null) {
                JSONObject next = buffered;
                buffered = null;
                start(next, false, 0);
            }
        }
        int n = events.size();
        for (int i = 0; i < n; i++) {
            String id = events.get(i);
            if (id.equals("SpineUI")) {
                if (game == null) openGame();
                else closeGame();
            } else start(byId.get(id), true, 0);
        }
        if (n > 0) events.subList(0, n).clear();
        if (game != null) {
            if (game.tick(dt)) closeGame();
            else if (now >= panelAt) {
                panelAt = now + 1f / 30;
                owner.panel(game.frame());
            }
        }
    }

    private void changeIdle() {
        JSONObject idle = pendingIdle.optJSONObject("idle");
        Map<String, Integer> saved = snapshot();
        JSONArray keep = idle.optJSONArray("keep");
        for (Iterator<String> it = inactiveSteps.keySet().iterator(); it.hasNext(); )
            if (!Rules.member(keep, it.next())) it.remove();
        for (int i = layers.size() - 1; i >= 0; i--) {
            Layer l = layers.get(i);
            boolean retain = l.track == Rules.track(pendingIdle);
            for (int j = 0; keep != null && j < keep.length(); j++)
                if (ref(keep.optString(j)) == l) retain = true;
            if (!retain) remove(l);
        }
        String name = Rules.idleName(idle);
        if (rig.skeleton.getData().findAnimation(name) != null
                && !name.equals(rig.state.getCurrent(0).getAnimation().getName()))
            rig.state.setAnimation(0, name, true).setMixDuration(.35f);
        inherit(saved, pendingIdle.optJSONObject("inherit"));
        owner.trace("idle=" + name);
        pendingIdle = null;
    }

    float bodyRemaining() {
        Layer body = layer(1);
        return body == null
                ? 0
                : Math.abs(body.target - body.progress) * body.entry.getAnimationEnd();
    }

    public boolean busy() {
        return layer(1) != null;
    }

    public int progress(int id) {
        Layer m = ref(String.valueOf(id));
        return m == null ? 0 : m.hold ? Math.round(m.progress * 100) : -1;
    }

    public boolean trigger(int id, boolean force) {
        exiting = game != null && game.finishing();
        try {
            return play(byId.get(String.valueOf(id)), force, 0, true);
        } finally {
            exiting = false;
        }
    }

    @Override
    public void panelTrace(String event) {
        owner.trace("panel " + kind + " " + event);
    }

    // Only use the three original hit lines when present in this scene's
    // authenticated track listing. Do not substitute the other damage cues.
    private final List<JSONObject> rhythmHits = new ArrayList<>();
    private boolean checkedHits;

    @Override
    public void rhythmVoice() {
        if (kind != Challenge.Kind.RHYTHM) return;
        if (!checkedHits) {
            checkedHits = true;
            JSONArray tracks = rig.scene.data.optJSONArray("tracks");
            for (int i = 0; tracks != null && i < tracks.length(); i++) {
                JSONObject line = tracks.optJSONObject(i);
                if (line != null && rhythmHit(line.optString("file"))) rhythmHits.add(line);
            }
        }
        if (rhythmHits.isEmpty()) return;
        JSONObject line = rhythmHits.get(random.nextInt(rhythmHits.size()));
        owner.speak(rig.scene.id, line.optString("file"), line.optString("text"));
        panelTrace("hit voice");
    }

    static boolean rhythmHit(String file) {
        return file.matches("Lycoris_Radiata_(19|20|22)[.](wav|ogg|m4a|mp3)");
    }

    public void resetTrack(int id) {
        remove(ref(String.valueOf(id)));
    }

    List<JSONObject> zones() {
        List<JSONObject> result = new ArrayList<>();
        for (JSONObject a : actions) {
            JSONArray r = a.optJSONArray("rects");
            if (r != null && r.length() > 0 && visible(a)) result.add(a);
        }
        return result;
    }

    int visibleCount() {
        return zones().size();
    }

    boolean hasPanel() {
        return game != null;
    }

    private void openGame() {
        if (kind == null) return;
        cancel();
        game = new Challenge(kind, this, new Random());
        panelAt = 0;
        owner.trace("panel open " + kind);
    }

    private void closeGame() {
        game = null;
        owner.panel(null);
        owner.trace("panel closed");
    }

    void press(int index) {
        if (game != null) {
            if (game.finishing()) return;
            if (index == -2) {
                if (!game.canRestart()) return;
                game.prepareRestart();
                owner.clearVoice();
                game = new Challenge(kind, this, new Random());
                panelTrace("restart");
            } else game.press(index);
            panelAt = 0;
        }
    }

    boolean fallback() {
        if (!taps.isEmpty()) {
            preview(taps.get(tapIndex++ % taps.size()));
            return true;
        }
        JSONArray lines = rig.scene.data.optJSONArray("voices");
        if (actions.isEmpty() && lines != null && lines.length() > 0) {
            voice(null, -1);
            return true;
        }
        return false;
    }

    boolean down(float x, float y, int px, int py, long started) {
        if (entering()) {
            remove(layer(1));
            buffered = null;
            events.clear();
            follow = null;
            pendingIdle = null;
            owner.clearVoice();
            return true;
        }
        pressedAt = started;
        lensX = prevX = px;
        lensY = prevY = py;
        distance = 0;
        pressed = null;
        drag = null;
        JSONObject a =
                hit(
                        x,
                        y,
                        owner.radiusPixels()
                                * rig.camera.viewportWidth
                                / Math.max(1, owner.viewWidth()));
        if (a == null) return false;
        owner.flash(px / (float) owner.pixelWidth(), py / (float) owner.pixelHeight());
        owner.hit(rig.scene.id, a.optString("id"));
        pressed = a;
        if (a.optJSONObject("object") != null) {
            if (blocker(a) != null) {
                pressed = null;
                return true;
            }
            if (a.optInt("gesture") != 6 && props.begin(a)) {
                clicked.add(a.optString("id"));
                voice(a, -1);
            }
            return true;
        }
        if (a.optJSONObject("drag") != null && a.optInt("gesture") != 0) {
            if (blocker(a) != null) {
                pressed = null;
                return true;
            }
            Layer l = layer(Rules.track(a));
            if (l != null && l.a == a && !l.manual) {
                drag = l;
                l.hold = false;
                l.manual = true;
            } else if (l == null) start(a, false, 0);
        }
        return true;
    }

    private JSONObject hit(float x, float y, float radius) {
        JSONObject closest = null;
        for (int i = actions.size() - 1; i >= 0; i--) {
            JSONObject a = actions.get(i);
            JSONArray rects = a.optJSONArray("rects");
            if (rects == null || !visible(a)) continue;
            for (int j = 0; j < rects.length(); j++) {
                JSONArray rect = rects.optJSONArray(j);
                if (rect == null || rect.length() < 4) continue;
                if (Rules.hit(rect, x, y)) return a;
                float distance = (float) Math.hypot(x - rect.optDouble(0), y - rect.optDouble(1));
                if (distance < radius) {
                    closest = a;
                    radius = distance;
                }
            }
        }
        return closest;
    }

    void move(int x, int y) {
        int dx = x - prevX, dy = y - prevY;
        lensX = prevX = x;
        lensY = prevY = y;
        distance += Math.abs(dx) + Math.abs(dy);
        if (props.holding())
            props.move(
                    dx * rig.camera.viewportWidth / owner.pixelWidth(),
                    -dy * rig.camera.viewportHeight / owner.pixelHeight());
        if (drag == null || !layers.contains(drag)) return;
        float scale = (float) owner.viewWidth() / owner.pixelWidth();
        JSONObject cfg = drag.a.optJSONObject("drag");
        drag.progress =
                Rules.drag(
                        drag.a.optInt("gesture"),
                        dx * scale,
                        dy * scale,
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
            owner.trace("drag progress=" + drag.progress + " split=" + split);
            drag.manual = false;
            drag.hold = true;
            drag.deadline = stop < 0 ? Float.POSITIVE_INFINITY : now + stop;
            drag.target = split != 1 && drag.progress > split - .01f ? 1 : 0;
            drag = null;
        } else if (pressed != null) {
            boolean tap =
                    distance
                            < Math.max(
                                    8,
                                    owner.touchSlop()
                                            * owner.pixelWidth()
                                            / Math.max(1, owner.viewWidth()));
            if (props.holding()) {
                String clip = props.drop(tap);
                owner.trace("prop " + (tap ? "cancel" : clip.isEmpty() ? "miss" : "hit"));
                if (exists(clip))
                    try {
                        JSONObject action = new JSONObject(pressed.toString()).put("name", clip);
                        action.remove("object");
                        start(action, true, 0);
                    } catch (org.json.JSONException impossible) {
                        throw new IllegalStateException(impossible);
                    }
            } else if (tap && props.isRemoved(pressed)) {
                props.restore(pressed);
                if (exists(pressed.optString("name"))) start(pressed, true, 0);
                owner.trace("prop restored");
            } else if (tap
                    && !pressed.has("object")
                    && (pressed.optJSONObject("drag") == null || pressed.optInt("gesture") == 0))
                start(pressed, false, 0);
        }
        lensHeld = false;
        pressed = null;
    }

    void cancel() {
        buffered = null;
        lensHeld = false;
        props.drop(true);
        if (drag != null) remove(drag);
        drag = null;
        pressed = null;
    }

    boolean hasZones() {
        for (JSONObject a : actions)
            if (a.optJSONArray("rects") != null && a.optJSONArray("rects").length() > 0)
                return true;
        return false;
    }

    List<HintLayer.Marker> markers(float width, float height) {
        List<HintLayer.Marker> out = new ArrayList<>();
        for (JSONObject a : zones()) {
            int gesture = a.optInt("gesture");
            Layer current = layer(Rules.track(a)), block = blocker(a);
            String type = "tap", symbol = null;
            JSONArray steps = a.optJSONArray("clicks");
            if (a.has("switch")) {
                type = "scene";
                symbol = "▱";
            } else if (gesture == 6) {
                type = "hold";
                symbol = "⌕";
            } else if (a.has("object")) {
                type = "drag";
                symbol = props.isRemoved(a) ? "↶" : "✥";
            } else if (gesture >= 1 && gesture <= 4 && a.has("drag")) {
                type = "drag";
                symbol = new String[] {"", "←", "→", "↑", "↓"}[gesture];
            } else if (steps != null && steps.length() > 1) {
                int step = current != null && current.a == a ? current.step : 0;
                symbol = Integer.toString(step % steps.length() + 1);
            }
            JSONArray rects = a.optJSONArray("rects");
            for (int i = 0; i < rects.length(); i++) {
                JSONArray rect = rects.optJSONArray(i);
                if (rect == null || rect.length() < 4) continue;
                Vector3 pos =
                        rig.camera.project(
                                new Vector3(
                                        (float) rect.optDouble(0), (float) rect.optDouble(1), 0));
                HintLayer.Marker marker =
                        new HintLayer.Marker(
                                pos.x * width / owner.pixelWidth(),
                                height * (1 - pos.y / owner.pixelHeight()),
                                type,
                                0);
                marker.symbol = symbol;
                marker.enabled =
                        block == null
                                || !a.has("drag")
                                        && !a.has("object")
                                        && buffered == null
                                        && canBuffer(block);
                out.add(marker);
            }
        }
        return out;
    }
}

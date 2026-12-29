package com.hemanager.viewer;

import static com.hemanager.viewer.GuestRegion.*;

import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.esotericsoftware.spine.Bone;

import org.json.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.Future;

/** Tracks 0, 1 and 2 belong to the pose, reaction and held loop respectively. */
final class Guest extends Playback {
    private final List<JSONObject> groups = new ArrayList<>();
    private final List<Point> points = new ArrayList<>();
    private final Set<String> hidden = new HashSet<>();
    private final Map<String, Float> revealed = new HashMap<>();
    private final Map<Bone, Vector2> retained = new HashMap<>();
    private final Map<Point, Gesture> tilted = new HashMap<>();
    private final Map<Point, Float> shaken = new HashMap<>();
    private GuestRig.Files initial;
    private GuestRig rig;
    private JSONObject group, incoming, gauge;
    private int tool;
    private String base, idle;
    private float score, clock;
    private boolean sensors, smallRadii = true, entering, waitExit;
    private Future<GuestRig.Files> replacement;
    private Rectangle frame;
    private float scale, left, top;
    private Point last;
    private int count;
    private float expires;
    private Gesture gesture;
    private record Return(Vector2 from, float start) {}
    private final Map<Bone, Return> returning = new HashMap<>();
    private final Map<Bone, Vector2> restore = new HashMap<>();

    private static float number(JSONObject row, String key) {
        return (float) row.optDouble(key, 0);
    }

    private static String item(JSONArray a, int index) {
        return a.optString(index, "");
    }

    private static boolean includes(JSONArray a, String key) {
        for (int i = 0; i < a.length(); i++) if (key.equals(item(a, i))) return true;
        return false;
    }

    private static final class Point {
        final JSONObject row, hold, hidden, gauge;
        final String key, stop;
        final int group, tool, mode;
        final boolean drag, anchor, newest, sensor;
        final GuestRegion region, zone;
        final List<GuestRegion> targets = new ArrayList<>();
        final Vector2[] collider;
        final JSONArray animations, children;

        Point(JSONObject row) {
            this.row = row;
            region = new GuestRegion(row);
            zone = new GuestRegion(row.optJSONObject("zone"));
            JSONArray dest = list(row, "destinations");
            for (int i = 0; i < dest.length(); i++)
                targets.add(new GuestRegion(dest.optJSONObject(i)));
            Vector2[] shape = polygon(row.optJSONArray("collider"));
            collider = shape.length == 0 ? region.corners : shape;
            key = row.optString("key");
            group = row.optInt("group");
            tool = row.optInt("tool");
            hold = obj(row, "hold");
            hidden = obj(row, "hidden");
            gauge = obj(row, "gauge");
            children = list(hidden, "points");
            animations = list(row, "animations");
            stop = row.optString("stop");
            mode = hold.optInt("mode");
            drag = flag(row, "drag");
            anchor =
                    region.bone.contains("_gyro")
                            && targets.isEmpty()
                            && list(row, "motions").length() == 0;
            newest = "newest".equals(row.optString("destinationPriority"));
            sensor = number(row, "speed") > 0 || number(row, "shake") > 0;
        }

        boolean versioned() {
            return flag(row, "versioned");
        }

        float seconds() {
            return number(hold, "time");
        }
    }

    private static final class Gesture {
        final Point p;
        final Bone bone;
        final List<Integer> overlap = new ArrayList<>();
        final List<Vector2[]> fixed = new ArrayList<>();
        Vector2[] area;
        Vector2 world, offset, lastSample;
        float start, loop = -1, duration;
        boolean moved, complete;
        int target = -1;
        String held = "";

        Gesture(Point p, Bone bone, float start) {
            this.p = p;
            this.bone = bone;
            this.start = start;
        }
    }

    Guest(InteractiveActivity owner) {
        super(owner);
    }

    static JSONArray patched(JSONObject data, JSONObject rules, String id) throws Exception {
        JSONArray rows = data.getJSONArray("points");
        JSONObject entry = obj(rules, id), updates = obj(entry, "updates");
        Set<String> keys = new HashSet<>();
        boolean match = false;
        for (int i = 0; i < rows.length(); i++) {
            String key = rows.getJSONObject(i).optString("key");
            keys.add(key);
            match |= updates.has(key);
        }
        JSONArray extra = list(entry, "extra");
        if (match)
            for (int i = 0; i < extra.length(); i++) {
                JSONObject row = extra.getJSONObject(i);
                if (keys.add(row.optString("key"))) rows.put(row);
            }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String key = row.optString("key");
            JSONObject patch = obj(updates, key);
            for (Iterator<String> it = patch.keys(); it.hasNext(); ) {
                String field = it.next();
                if (!row.has(field)) row.put(field, patch.get(field));
            }
            if (id.equals("illust_dating21") && key.equals("-3086921495439732494")) {
                if (!row.has("destinationPriority")) row.put("destinationPriority", "newest");
                if (!row.has("stopPreviousAudioOnLoop")) row.put("stopPreviousAudioOnLoop", true);
                JSONObject hold = obj(row, "hold");
                if (!hold.has("repeatAudioOnLoop")) hold.put("repeatAudioOnLoop", true);
            }
            if (id.equals("illust_dating12")
                    && key.equals("-4859835904328377392")
                    && list(row, "animations").toString().equals("[\"mix3_2_1\",\"mix3_2_2\"]"))
                row.put("animations", new JSONArray().put("mix3_2_1"));
        }
        return rows;
    }

    void prepare() throws Exception {
        String path = path(source.getString("config_url"), GuestRig.PREFIX);
        JSONObject doc = new JSONObject(client.document(path, 8));
        if (doc.getInt("schemaVersion") != 1
                || !doc.getString("sceneId").equals(source.getString("id")))
            throw new IOException("场景配置不匹配");
        JSONObject data = doc.getJSONObject("scene");
        base = data.optString("skeleton");
        JSONArray rows = data.getJSONArray("groups");
        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject g = rows.getJSONObject(i);
            if (!ids.add(g.getInt("id"))
                    || g.optString("animation").isEmpty()
                    || !"4.2".equals(pose(g).optString("runtime"))) throw new IOException("姿势配置无效");
            groups.add(g);
        }
        if (groups.isEmpty()) throw new IOException("缺少姿势配置");
        JSONObject rules = new JSONObject(text(read(owner.getAssets().open("GuestRules.json"))));
        rows = patched(data, rules, source.getString("id"));
        for (int i = 0; i < rows.length(); i++) {
            Point p = new Point(rows.getJSONObject(i));
            if (p.region.bone.isEmpty() || p.region.corners.length == 0 || p.key.isEmpty())
                continue;
            points.add(p);
            for (int j = 0; j < p.children.length(); j++) hidden.add(item(p.children, j));
            smallRadii &= number(p.row, "radius") < 90;
            hasSensor |= p.sensor;
        }
        Collections.sort(
                points, (a, b) -> Integer.compare(b.row.optInt("depth"), a.row.optInt("depth")));
        audio.data = obj(data, "audio");
        hasVoice = obj(audio.data, "events").length() > 0;
        if (!source.isNull("subtitles_url"))
            try {
                audio.subtitles =
                        new JSONObject(
                                client.document(
                                        path(
                                                source.getString("subtitles_url"),
                                                "bd2/spine/preview/guest-subtitles/"),
                                        2));
                hasText = audio.subtitles.length() > 0;
            } catch (Exception ignored) {
            }
        loading.configured();
        initial = new GuestRig.Files(client, pose(groups.get(0)), loading);
    }

    private String skeleton(JSONObject g) {
        return resolveSkeleton(g, base);
    }

    static String resolveSkeleton(JSONObject g, String base) {
        // Android JSONObject.optString coerces an explicit JSON null to the string "null".
        String id = g.isNull("skeleton") ? "" : g.optString("skeleton");
        return id.isEmpty() ? base : id;
    }

    private JSONObject pose(JSONObject g) {
        return obj(obj(source, "poses"), skeleton(g));
    }

    private int id() {
        return group.optInt("id");
    }

    private boolean switching() {
        return entering || incoming != null;
    }

    private String skin() {
        JSONArray tools = list(group, "tools");
        for (int i = 0; i < tools.length(); i++) {
            JSONObject row = tools.optJSONObject(i);
            if (row != null && row.optInt("id") == tool) return row.optString("skin");
        }
        return "";
    }

    private List<Integer> tools() {
        List<Integer> result = new ArrayList<>();
        JSONArray tools = list(group, "tools");
        for (int i = 0; i < tools.length(); i++) {
            int key = tools.optJSONObject(i).optInt("id");
            for (Point p : points)
                if (p.group == id() && !p.anchor && p.tool == key) {
                    result.add(key);
                    break;
                }
        }
        return result;
    }

    void options() {
        if (switching()) return;
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        for (JSONObject g : groups) {
            labels.add((g == group ? "✓  " : "") + "姿势 " + g.optInt("id"));
            actions.add(
                    () -> {
                        if (!switching() && group != g) {
                            audio.stop();
                            select(g, "", false);
                        }
                    });
        }
        for (int t : tools()) {
            labels.add((tool == t ? "✓  " : "") + (t == 0 ? "无道具" : "道具 " + t));
            actions.add(
                    () -> {
                        if (!switching() && tool != t && tools().contains(t)) {
                            clear();
                            audio.stop();
                            tool = t;
                            rig.skin(skin());
                            measure();
                            warm();
                        }
                    });
        }
        owner.choices(labels, actions);
    }

    void warm() {
        List<JSONObject> active = new ArrayList<>();
        for (Point p : points)
            if (p.group == id() && p.tool == tool && !p.anchor) active.add(p.row);
        audio.warm(active);
    }

    void install() throws Exception {
        rig = new GuestRig(initial);
        initial = null;
        use(groups.get(0), rig);
    }

    private void use(JSONObject next, GuestRig model) throws IOException {
        String baseIdle = model.name(next.optString("animation"), true);
        if (baseIdle.isEmpty()) throw new IOException("此姿势缺少待机动作");
        boolean changed = model != rig;
        clear();
        if (changed) rig.dispose();
        rig = model;
        group = next;
        idle = baseIdle;
        List<Integer> tools = tools();
        if (!flag(group, "keepTool") || !tools.contains(tool))
            tool = tools.contains(0) || tools.isEmpty() ? 0 : tools.get(0);
        gauge = obj(group, "gauge");
        score = number(gauge, "StartScore");
        rig.pose(idle, "", skin());
        var track = rig.state.getCurrent(0);
        track.setTrackTime(.18f * track.getAnimationEnd());
        rig.advance(0);
        measure();
        String entrance = changed ? rig.name(group.optString("switchAnimation"), true) : "";
        entering = !entrance.isEmpty();
        rig.pose(idle, entrance, skin());
        warm();
    }

    private void select(JSONObject next, String exit, boolean versioned) {
        if (switching()) return;
        clear();
        incoming = next;
        rig.skin(skin());
        String name = rig.name(exit, versioned);
        waitExit = !name.isEmpty();
        if (waitExit) rig.play(name, 0, false);
        if (!skeleton(next).equals(skeleton(group)))
            replacement = owner.worker.submit(() -> new GuestRig.Files(client, pose(next), null));
        advanceSwitch();
    }

    private void advanceSwitch() {
        if (entering) {
            entering = !rig.clip(0).equals(idle);
            return;
        }
        if (incoming == null
                || waitExit && !rig.done(0)
                || replacement != null && !replacement.isDone()) return;
        GuestRig model = null;
        try {
            model = replacement == null ? rig : new GuestRig(replacement.get());
            use(incoming, model);
        } catch (Exception | OutOfMemoryError failure) {
            if (model != null && model != rig) model.dispose();
            owner.notice("姿势载入失败，已返回当前姿势");
            rig.pose(idle, "", skin());
        }
        incoming = null;
        replacement = null;
    }

    void dispose() {
        if (replacement != null) replacement.cancel(true);
        if (rig != null) {
            rig.dispose();
            rig = null;
        }
    }

    private void clear() {
        cancel();
        last = null;
        revealed.clear();
        retained.clear();
        returning.clear();
    }

    @Override
    void cancel() {
        tilted.clear();
        shaken.clear();
        if (gesture != null) {
            if (!gesture.held.isEmpty() && rig.clip(1).equals(gesture.held)) rig.clear(1);
            if (gesture.loop >= 0) rig.clear(2);
        }
        gesture = null;
        audio.endLoop();
    }

    private static boolean inside(float score, JSONObject range) {
        return range.length() > 0 && number(range, "x") <= score && score <= number(range, "y");
    }

    private List<Point> current(boolean device) {
        JSONArray exclusive = null;
        for (Point p : points)
            if (p.group == id() && flag(p.hidden, "exclusive")) {
                for (String key : revealed.keySet())
                    if (includes(p.children, key)) {
                        exclusive = p.children;
                        break;
                    }
                if (exclusive != null) break;
            }
        List<Point> active = new ArrayList<>();
        for (Point p : points) {
            if (p.group != id()
                    || p.tool != tool
                    || hidden.contains(p.key) && !revealed.containsKey(p.key)
                    || exclusive != null && !includes(exclusive, p.key)
                    || flag(p.gauge, "IsOn")
                            && !inside(Math.round(score), obj(p.gauge, "InteractableMinMaxRange"))
                    || rig.bone(p.region.bone) == null) continue;
            if (device ? p.sensor : !p.anchor && !(sensors && p.sensor)) active.add(p);
        }
        return active;
    }

    private void measure() {
        List<Vector2> centers = new ArrayList<>(), targets = new ArrayList<>();
        for (Point p : current(false)) {
            centers.add(center(p.region.world(rig)));
            for (GuestRegion region : p.targets) {
                Vector2[] poly = region.world(rig);
                if (poly != null) targets.add(center(poly));
            }
        }
        frame = rig.frame(centers, targets);
    }

    private void add(float amount) {
        if (!flag(gauge, "IsOn") || amount == 0) return;
        int previous = Math.round(score);
        JSONObject limits = obj(gauge, "MinMaxScore");
        score = Math.max(number(limits, "x"), Math.min(number(limits, "y"), score + amount));
        int next = Math.round(score);
        JSONArray list = list(gauge, "MotionNameByScoreList");
        JSONObject found = null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject row = list.optJSONObject(i);
            float at = number(row, "Score");
            if (flag(row, "IsCanPlayWhenIncreaseScore") && previous < at && at <= next) found = row;
            if (flag(row, "IsCanPlayWhenDecreaseScore") && next <= at && at < previous) {
                found = row;
                break;
            }
        }
        if (found != null) {
            play(found.optString("MixAnimationName"));
            audio.gauge(found);
        }
    }

    private float play(String name) {
        return rig.play(rig.name(name, true), 1, true);
    }

    private void sound(Point p, String phase, int i) {
        audio.play(p.row, phase, i, false);
    }

    private void reveal(Point p, float duration) {
        for (int i = 0; i < p.children.length(); i++)
            revealed.put(item(p.children, i), clock + duration + number(p.hidden, "duration"));
        for (Point parent : points)
            if (parent.group == id() && includes(parent.children, p.key))
                for (int i = 0; i < parent.children.length(); i++) {
                    String key = item(parent.children, i);
                    if (flag(p.hidden, "closeParent")) revealed.remove(key);
                    else if (revealed.containsKey(key))
                        revealed.put(key, clock + duration + number(parent.hidden, "duration"));
                }
    }

    private boolean follow(Point p, int index) {
        String motion = item(list(p.row, "motions"), index);
        JSONObject next = null;
        for (JSONObject g : groups) if (g.optInt("id") == p.row.optInt("nextGroup", -1)) next = g;
        int n = groups.indexOf(group) + 1;
        if (next == null && !motion.isEmpty() && n < groups.size()) next = groups.get(n);
        if (next != null) select(next, motion, p.versioned());
        else if (!motion.isEmpty()) rig.play(rig.name(motion, p.versioned()), 1, true);
        else return false;
        sound(p, "soundMotion", index);
        return true;
    }

    private void stop(Point p) {
        if (!p.stop.isEmpty()) {
            rig.play(rig.name(p.stop, false), 1, true);
            sound(p, "sound", p.animations.length());
        }
    }

    private void tap(Point p) {
        int prior = last == p ? count : 0, limit = p.row.optInt("clickMax");
        boolean random = flag(p.row, "random"), scored = flag(p.gauge, "IsOn");
        if (limit > 1 && prior >= limit && !scored && !random && !p.stop.isEmpty()) return;
        last = p;
        count = prior + 1;
        boolean reset =
                limit > 1 && (count < limit || scored) && !random && (!p.stop.isEmpty() || scored);
        expires =
                reset
                        ? clock + Math.max(0, (float) p.row.optDouble("clickReset", 1))
                        : Float.POSITIVE_INFINITY;
        if (flag(p.row, "haptic")) owner.haptic();
        if (count >= Math.max(1, limit) && follow(p, 0)) return;
        int index =
                random
                        ? (int) (Math.random() * p.animations.length())
                        : Math.min(prior, p.animations.length() - 1);
        String name = rig.name(item(p.animations, index), p.versioned());
        if (name.isEmpty() && index > 0 && !p.drag)
            name = rig.name(item(p.animations, 0), p.versioned());
        float duration = rig.play(name, 1, true);
        sound(p, "sound", index);
        reveal(p, duration);
        JSONArray values = list(p.gauge, "Scores");
        if (scored) add((float) values.optDouble(Math.min(prior, values.length() - 1), 0));
    }

    private void finish(Gesture g, boolean success) {
        if (g.complete) return;
        g.complete = true;
        Point p = g.p;
        int index = Math.max(0, g.target);
        rig.clear(2);
        g.loop = -1;
        audio.endLoop();
        JSONArray names = list(p.hold, success ? "success" : "fail");
        float duration = play(names.optString(index, item(names, 0)));
        sound(p, success ? "longPressSuccess" : "longPressFail", index);
        reveal(p, duration);
        if (flag(p.gauge, "IsOn"))
            add(number(p.gauge, success ? "LongPressSuccessScore" : "LongPressFailScore"));
        if (success) follow(p, index);
    }

    private Point hit(Vector2 world) {
        Point nearest = null;
        float limit = 22 / scale;
        for (Point p : current(false)) {
            Vector2[] poly = p.region.world(rig);
            if (contains(poly, world)) return p;
            float distance = center(poly).dst(world);
            if (distance < limit) {
                nearest = p;
                limit = distance;
            }
        }
        return nearest;
    }

    boolean needsPath() {
        Gesture g = gesture;
        return g != null && !g.complete && g.p.drag && g.p.mode == 0 && !g.p.targets.isEmpty();
    }

    @Override
    boolean touch(int phase, float x, float y, float distance) {
        if (phase == 3) {
            cancel();
            return false;
        }
        if (switching() || scale <= 0) return false;
        Vector2 world = new Vector2(left + x / scale, top - y / scale);
        if (phase == 0) {
            Point p = hit(world);
            if (p == null) return false;
            tilted.clear();
            shaken.clear();
            if (last != p) last = null;
            Gesture g = gesture = new Gesture(p, rig.bone(p.region.bone), clock);
            if (p.drag) {
                Vector2 origin = g.bone.localToWorld(new Vector2());
                g.offset = origin.cpy().sub(world);
                if (returning.remove(g.bone) != null) g.world = origin;
                if (p.zone.corners.length == 4 && rig.bone(p.zone.bone) == g.bone.getParent()) {
                    g.area = p.zone.world(rig);
                    for (GuestRegion region : p.targets)
                        g.fixed.add(region.bone.equals(p.zone.bone) ? region.world(rig) : null);
                }
            } else if (p.mode != 0) {
                if (flag(p.row, "haptic")) owner.haptic();
                play(item(p.animations, 0));
                sound(p, "sound", 0);
            } else if (!p.row.optString("tapTrigger").equals("release")) {
                g.complete = true;
                tap(p);
            }
            return true;
        }
        Gesture g = gesture;
        if (g == null) return false;
        // Include the final displacement even when DOWN and UP share a frame.
        if (!g.complete && !world.equals(g.lastSample)) move(g, world, distance);
        if (phase == 2 && gesture == g) {
            if (!g.complete) release(g);
            if (gesture == g) {
                cancel();
                applyDrag();
            }
        }
        return true;
    }

    private void move(Gesture g, Vector2 world, float distance) {
        Point p = g.p;
        boolean first = !g.moved;
        if (first && distance < GuestRegion.slop(p.drag, p.mode)) return;
        g.moved = true;
        if (!p.drag) {
            if (first) {
                rig.clear(2);
                audio.endLoop();
            }
            return;
        }
        if (first) {
            g.start = clock;
            if (flag(p.row, "haptic")) owner.haptic();
            boolean keep = p.mode == 0 && !item(p.animations, 1).isEmpty();
            String name = rig.name(item(p.animations, 0), true);
            rig.play(name, 1, !keep);
            if (keep) g.held = name;
            sound(p, "sound", 0);
        }
        g.lastSample = world;
        constrainDrag(g, world.cpy().add(g.offset));
        // Free handles reverse immediately at an edge. Aimed controls keep
        // their original grab offset so the finger can steer to a target.
        if (p.targets.isEmpty()) g.offset.set(g.world).sub(world);
        // Free handles only need the latest sample at draw time.
        if (!p.targets.isEmpty()) {
            applyDrag();
            destination(g);
        }
    }

    private void constrainDrag(Gesture g, Vector2 desired) {
        Point p = g.p;
        g.world = constrain(g.area != null ? g.area : p.zone.world(rig), desired);
        if (g.world != null) return;
        Bone parent = g.bone.getParent();
        Vector2 origin = new Vector2(g.bone.getData().getX(), g.bone.getData().getY());
        if (parent != null) parent.localToWorld(origin);
        float radius = number(p.row, "radius");
        if (smallRadii || p.row.has("sourceActionType") && radius < 90) radius *= 90;
        g.world = radius > 0 ? desired.sub(origin).limit(radius).add(origin) : desired;
    }

    private Vector2 local(Bone bone, Vector2 world) {
        if (world == null) return null;
        Vector2 pos =
                bone.getParent() == null ? world.cpy() : bone.getParent().worldToLocal(world.cpy());
        return pos.len2() < Float.MAX_VALUE ? pos : null;
    }

    private void stage(Bone bone, Vector2 pos, float alpha) {
        float x = bone.getX(), y = bone.getY();
        if (!restore.containsKey(bone)) restore.put(bone, new Vector2(x, y));
        bone.setPosition(x + alpha * (pos.x - x), y + alpha * (pos.y - y));
    }

    private Vector2 place(Gesture g) {
        Vector2 pos = local(g.bone, g.world);
        if (pos != null) stage(g.bone, pos, 1);
        return pos;
    }

    private Vector2 applyDrag() {
        if (retained.isEmpty() && returning.isEmpty() && tilted.isEmpty()
                && (gesture == null || gesture.world == null)) return null;
        for (var e : retained.entrySet()) stage(e.getKey(), e.getValue(), 1);
        for (var it = returning.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            float t = (clock - e.getValue().start()) / .18f;
            if (t >= 1) it.remove();
            else {
                Vector2 from = local(e.getKey(), e.getValue().from());
                if (from != null) stage(e.getKey(), from, 1 - t * t * (3 - 2 * t));
            }
        }
        for (Gesture g : tilted.values()) place(g);
        Vector2 position = gesture == null ? null : place(gesture);
        // Solve all handles together, then restore the animated locals.
        if (!restore.isEmpty()) {
            rig.solve();
            // Constraints may rotate the parent in the solve. Correct once
            // in the resolved basis, keeping the other handles in place.
            if (position != null) {
                Bone bone = gesture.bone;
                Vector2 actual = bone.localToWorld(new Vector2());
                if (actual.dst2(gesture.world) > .0001f) {
                    Vector2 goal = local(bone, gesture.world), current = local(bone, actual);
                    if (goal != null && current != null) {
                        position.add(goal.sub(current));
                        bone.setPosition(position.x, position.y);
                        rig.solve();
                    }
                }
            }
            for (var e : restore.entrySet())
                e.getKey().setPosition(e.getValue().x, e.getValue().y);
            restore.clear();
        }
        return position;
    }

    private Vector2[] target(Gesture g, int i) {
        if (i < g.fixed.size() && g.fixed.get(i) != null) return g.fixed.get(i);
        return g.p.targets.get(i).world(rig);
    }

    private void destination(Gesture g) {
        Point p = g.p;
        if (p.targets.isEmpty() || g.world == null) return;
        Vector2[] area = transform(g.bone, p.collider);
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < p.targets.size(); i++) if (overlaps(area, target(g, i))) hits.add(i);
        int next;
        boolean entered;
        if (p.newest) {
            g.overlap.retainAll(hits);
            hits.removeAll(g.overlap);
            g.overlap.addAll(hits);
            next = g.overlap.isEmpty() ? -1 : g.overlap.get(g.overlap.size() - 1);
            entered = !hits.isEmpty();
        } else {
            next = hits.contains(g.target) ? g.target : hits.isEmpty() ? -1 : hits.get(0);
            entered = next >= 0 && next != g.target;
        }
        if (next == g.target) return;
        g.target = next;
        if (entered) g.start = clock;
        g.loop = -1;
        audio.endLoop();
        rig.clear(2);
        if (next < 0) return;
        if (p.mode == 0) g.complete = follow(p, next);
        else if (entered) sound(p, "soundMotion", next);
    }

    private void spring(Gesture g) {
        returning.put(g.bone, new Return(g.world, clock));
    }

    private void release(Gesture g) {
        Point p = g.p;
        if (p.drag && !g.moved && g.world != null) {
            spring(g);
            return;
        }
        if (p.drag && g.moved && g.world != null) {
            Vector2 pos = applyDrag();
            destination(g);
            if (g.complete) return;
            boolean reset = !p.row.has("resetOnRelease") || flag(p.row, "resetOnRelease");
            if (!reset && pos != null) retained.put(g.bone, pos);
            if (reset) spring(g);
            if (g.target >= 0 || p.targets.isEmpty()) {
                if (p.mode != 0) {
                    finish(g, clock - g.start >= p.seconds());
                    return;
                }
                if (follow(p, Math.max(0, g.target))) return;
            }
            play(item(p.animations, 1));
            sound(p, "sound", 1);
        } else if (!p.drag && !g.moved) {
            if (p.mode != 0) finish(g, clock - g.start >= p.seconds());
            else tap(p);
        }
    }

    @Override
    void sensor(boolean enabled, float[] values, float dt) {
        if (sensors != enabled) {
            cancel();
            sensors = enabled;
        }
        if (!enabled || switching() || gesture != null || dt <= 0) return;
        List<Point> controls = current(true);
        tilted.keySet().retainAll(controls);
        shaken.keySet().retainAll(controls);
        Vector2 tilt = new Vector2(values[3], values[4]);
        for (Point p : controls) {
            if (number(p.row, "shake") > 0) {
                Float prev = shaken.get(p);
                float time =
                        values[5] >= number(p.row, "shake") ? (prev == null ? 0 : prev) + dt : 0;
                if (time > 0 && time >= number(p.row, "shakeHold")) {
                    shaken.remove(p);
                    tap(p);
                    return;
                }
                shaken.put(p, time);
                continue;
            }
            Gesture g = tilted.get(p);
            if (tilt.len() <= number(p.row, "tilt")) {
                if (g != null) {
                    tilted.remove(p);
                    if (!p.anchor) {
                        play(item(p.animations, 1));
                        sound(p, "sound", 1);
                    }
                    if (flag(p.row, "resetOnRelease")) spring(g);
                }
                continue;
            }
            if (g == null) {
                g = new Gesture(p, rig.bone(p.region.bone), clock);
                tilted.put(p, g);
                returning.remove(g.bone);
                if (!p.anchor) {
                    play(item(p.animations, 0));
                    sound(p, "sound", 0);
                    if (flag(p.row, "haptic")) owner.haptic();
                }
            }
            Vector2 pos = g.world == null ? g.bone.localToWorld(new Vector2()) : g.world.cpy();
            constrainDrag(g, pos.mulAdd(tilt, number(p.row, "speed") * dt / tilt.len()));
        }
        applyDrag();
        for (Point p : controls) {
            Gesture g = tilted.get(p);
            if (g == null || p.targets.isEmpty()) continue;
            destination(g);
            if (switching() || g.complete) return;
        }
    }

    private void advance(float dt) {
        clock += dt;
        rig.advance(dt);
        if (switching()) {
            advanceSwitch();
            return;
        }
        if (last != null && expires <= clock) {
            stop(last);
            last = null;
        }
        Set<Point> expiredParents = null;
        for (Iterator<Map.Entry<String, Float>> it = revealed.entrySet().iterator();
                it.hasNext(); ) {
            var entry = it.next();
            if (entry.getValue() > clock) continue;
            String key = entry.getKey();
            it.remove();
            for (Point p : points)
                if (p.group == id() && includes(p.children, key)) {
                    if (expiredParents == null) expiredParents = new HashSet<>();
                    if (!expiredParents.add(p)) continue;
                    stop(p);
                    if (flag(p.hidden, "reset")) {
                        retained.clear();
                        last = null;
                        rig.skin(skin());
                    }
                }
            if (gesture != null && gesture.p.key.equals(key)) cancel();
        }
        JSONObject limit = obj(gauge, "AutoDecreaseScoreMinMaxLimit");
        if (flag(gauge, "IsOn") && inside(score, limit)) {
            float next = score + dt * number(gauge, "AutoDecreaseScorePerSecond");
            add(Math.max(number(limit, "x"), Math.min(number(limit, "y"), next)) - score);
        }
        applyDrag();
        Gesture g = gesture;
        if (g == null || g.complete) return;
        Point p = g.p;
        if (p.drag) {
            if (!g.moved || g.world == null) return;
            destination(g);
            if (g.complete || !p.targets.isEmpty() && g.target < 0) return;
        } else if (g.moved) return;
        if (p.mode == 0) return;
        int i = Math.max(0, g.target);
        if (g.loop < 0 && rig.done(1)) {
            JSONArray clips = list(p.hold, "loop");
            g.loop = clock;
            g.duration = rig.play(rig.name(clips.optString(i, item(clips, 0)), true), 2, false);
            sound(p, "longPressLoop", i);
        } else if (flag(p.hold, "repeatAudioOnLoop")
                && g.loop >= 0
                && g.duration > 0
                && clock - g.loop >= g.duration) {
            g.loop += g.duration;
            audio.play(p.row, "longPressLoop", i, true);
        }
        if (p.mode == 1 && clock - g.start >= p.seconds()) finish(g, true);
    }

    private static boolean exposed(Vector2[] poly, List<Vector2[]> front, Vector2 point) {
        if (!contains(poly, point)) return false;
        for (Vector2[] area : front) if (contains(area, point)) return false;
        return true;
    }

    private static Vector2 marker(Vector2[] poly, List<Vector2[]> front) {
        Vector2 middle = center(poly);
        if (exposed(poly, front, middle)) return middle;
        for (float scale : new float[] {.48f, .8f, .94f})
            for (int i = 0; i < poly.length; i++) {
                Vector2 edge = poly[i].cpy().lerp(poly[(i + 1) % poly.length], .5f);
                for (Vector2 end : new Vector2[] {edge, poly[i]}) {
                    Vector2 at = middle.cpy().lerp(end, scale);
                    if (exposed(poly, front, at)) return at;
                }
            }
        return null;
    }

    private Dot dot(Vector2 p, String type, float progress) {
        return new Dot((p.x - left) * scale, (top - p.y) * scale, type, progress);
    }

    @Override
    boolean tracking() {
        return gesture != null || !returning.isEmpty() || !tilted.isEmpty();
    }

    private List<Dot> dots() {
        List<Dot> result = new ArrayList<>();
        if (!owner.hints || switching()) return result;
        List<Vector2[]> front = new ArrayList<>();
        Gesture g = gesture;
        boolean dragging = g != null && g.p.drag && g.moved;
        for (Point p : dragging ? Collections.singletonList(g.p) : current(false)) {
            Vector2[] poly = p.region.world(rig);
            Vector2 at = marker(poly, front);
            front.add(poly);
            if (at == null) continue;
            float progress = 0;
            if (g != null
                    && g.p == p
                    && p.mode != 0
                    && (p.drag
                            ? g.moved && g.world != null && (p.targets.isEmpty() || g.target >= 0)
                            : !g.moved))
                progress =
                        g.complete
                                ? 1
                                : Math.min(1, (clock - g.start) / Math.max(.01f, p.seconds()));
            result.add(
                    dot(
                            at,
                            p.drag
                                    ? (p.mode == 0 ? "drag" : "dragHold")
                                    : (p.mode == 0 ? "tap" : "hold"),
                            progress));
        }
        if (dragging)
            for (int i = 0; i < g.p.targets.size(); i++) {
                Vector2[] area = target(g, i);
                if (area != null) result.add(dot(center(area), "target", g.target == i ? 1 : 0));
            }
        return result;
    }

    void render(float dt, boolean report) {
        if (dt > 0) advance(dt);
        scale = zoom * Math.min(w / frame.width, h / frame.height);
        left = frame.x + frame.width / 2 - (w / 2 + dx) / scale;
        top = frame.y + frame.height / 2 + (h / 2 + dy) / scale;
        rig.draw(left, top - h / scale, w / scale, h / scale);
        if (report) {
            String status = switching() ? "切换中…" : "姿势 " + id() + (tool == 0 ? "" : " · " + tool);
            JSONObject limit = obj(gauge, "MinMaxScore");
            float progress =
                    flag(gauge, "IsOn")
                            ? (score - number(limit, "x"))
                                    / Math.max(1, number(limit, "y") - number(limit, "x"))
                            : -1;
            owner.gauge(progress);
            owner.markers(dots(), rig.done(1) ? rig.clip(0) : rig.clip(1), status);
        }
    }
}

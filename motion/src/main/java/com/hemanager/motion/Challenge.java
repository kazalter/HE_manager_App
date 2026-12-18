package com.hemanager.motion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Data-only panel controller. Runs on the same clock as action tracks, never on UI timers. */
final class Challenge {
    enum Kind {
        DRAW("78030_skin_crimsoneyes03b", -1),
        CHOOSE("20080_skin_melody06", 2),
        PAIR("70030_skin_poseidon05", 16),
        METER("75010_skin_vodkamirror03", 12),
        TIMING("60350_skin_ijen03", 13),
        TARGETS("30180_skin_machairodus05a", 63),
        RHYTHM("70400_skin_lycorisradiata03b", 12);
        final String model;
        final int exit;

        Kind(String model, int exit) {
            this.model = model;
            this.exit = exit;
        }

        static Kind of(String model) {
            for (Kind k : values()) if (model.contains(k.model + "_spine")) return k;
            return null;
        }
    }

    interface Player {
        boolean busy();

        int progress(int id);

        boolean trigger(int id, boolean force);

        void resetTrack(int id);
    }

    record Frame(
            Kind kind,
            String status,
            String[] labels,
            boolean locked,
            float value,
            float aim,
            float[] notes) {}

    static String help(Kind kind) {
        return switch (kind) {
            case DRAW -> "点出拳随机出招，先赢三局获胜";
            case CHOOSE -> "选择手势，先赢三局获胜";
            case PAIR -> "分别调整左右进度，停稳后确认组合";
            case METER -> "连续点按填满进度，停下后进度会下降";
            case TIMING -> "指针进入绿色区时点按，避开红色区";
            case TARGETS -> "点亮起的靶位，星靶 100 分，圆靶 50 分";
            case RHYTHM -> "音符落入绿区时点对应一侧，命中六次后连点";
        };
    }

    private static final String[] SYMBOLS = {"石头", "剪刀", "布"};
    private final Player player;
    private final Random random;
    final Kind kind;
    private float time, until, timer, value, cooldown, reload, fever, refresh = .5f;
    private int hp = 3, rival = 3, score, ammo = 12, round, waiting, result;
    private boolean locked = true, repeated;
    private Runnable pending;
    private String text = "";
    private final int[] targets = new int[10];
    private final float[] beats = new float[2];
    private final List<Note> notes = new ArrayList<>();

    private record Note(int lane, float at) {}

    Challenge(Kind kind, Player player, Random random) {
        this.kind = kind;
        this.player = player;
        this.random = random;
        timer = kind == Kind.RHYTHM ? 30 : 15;
        value = kind == Kind.METER ? 20 : 30;
        until =
                switch (kind) {
                    case RHYTHM, PAIR -> 1.5f;
                    case METER -> 1;
                    default -> .5f;
                };
    }

    private void after(float duration, Runnable callback) {
        locked = true;
        pending = callback;
        until = time + duration;
    }

    private void unlock() {
        locked = false;
        text = "";
    }

    private void end(int id) {
        locked = true;
        result = id;
        pending = null;
    }

    private void play(int id) {
        player.trigger(id, true);
    }

    private void leave() {
        if (kind == Kind.DRAW || kind == Kind.CHOOSE)
            player.resetTrack(kind == Kind.DRAW ? 17 : 10);
        end(kind.exit);
    }

    void complete(String id) {
        if (waiting != 0 && id.equals(String.valueOf(waiting)) && result == 0) {
            waiting = 0;
            if (hp == 0) leave();
            else after(.6f, this::unlock);
        }
    }

    boolean finishing() {
        return result != 0;
    }

    void press(int index) {
        if (result != 0) return;
        if (index == -1) {
            leave();
            return;
        }
        if (locked || index < 0) return;
        switch (kind) {
            case DRAW -> choose(random.nextInt(3));
            case CHOOSE -> {
                if (index < 3) choose(index);
            }
            case PAIR -> {
                if (index > 2 || player.busy() || index < 2 && player.progress(14 + index) < 0)
                    return;
                if (index < 2) player.trigger(14 + index, false);
                else {
                    int left = player.progress(14), right = player.progress(15);
                    if (left < 0 || right < 0) return;
                    int id = combination(left, right, repeated);
                    if (player.trigger(id, true) && id == 11) repeated = true;
                }
            }
            case METER -> {
                if (!player.busy()) play(9);
                value = Math.min(100, value + 18);
                cooldown = time + .1f;
                if (value == 100) end(10);
            }
            case TIMING -> {
                float marker = aim();
                if (marker > 60) value = Math.min(100, value + 30);
                else if (marker < 40) {
                    value = Math.max(0, value - 10);
                    hp--;
                } else return;
                after(marker > 60 ? 1 : 1f / 3, this::unlock);
                if (value == 100 || hp == 0 || value == 0) end(value == 100 ? 12 : 13);
            }
            case TARGETS -> shoot(index);
            case RHYTHM -> {
                if (index < 2) beat(index);
            }
        }
    }

    static int combination(int left, int right, boolean repeated) {
        if (left == 50 && right == 0) return 8;
        if (left == 30 && right == 70) return 9;
        if (left == 10 && right == 40) return 10;
        if (left == 0 && right == 40) return repeated ? 18 : 11;
        if (left == 30 && right == 40) return 13;
        return 12;
    }

    private void choose(int hand) {
        boolean draw = kind == Kind.DRAW;
        double roll = random.nextDouble();
        int opponent = (hand + (roll < .6 ? 1 : roll < .9 ? 2 : 0)) % 3;
        if (!draw) play(new int[] {3, 5, 4}[opponent]);
        text = SYMBOLS[hand] + " · " + SYMBOLS[opponent];
        after(
                draw ? 2 : 3,
                () -> {
                    text = roll < .6 ? "胜利" : roll < .9 ? "落败" : "平局";
                    after(
                            2,
                            () -> {
                                if (hand == opponent) {
                                    unlock();
                                    return;
                                }
                                if (roll < .6) {
                                    if (--rival == 0) {
                                        if (draw) {
                                            play(18);
                                            after(13, () -> end(-1));
                                        } else after(.1f, () -> end(11));
                                    } else {
                                        play((draw ? 17 : 8) - rival);
                                        play(draw ? 17 : 10);
                                        after(draw ? 5.1f : 2.5f, this::unlock);
                                    }
                                } else {
                                    hp--;
                                    if (draw) {
                                        play(14);
                                        after(
                                                4,
                                                () -> {
                                                    if (hp == 0) leave();
                                                    else unlock();
                                                });
                                    } else {
                                        waiting = 14 - hp;
                                        play(waiting);
                                    }
                                }
                            });
                });
    }

    private float aim() {
        return 50 - 50 * (float) Math.cos(time * Math.PI);
    }

    private void shoot(int i) {
        if (i >= 10 || ammo == 0 || time < cooldown) return;
        score += targets[i];
        targets[i] = 0;
        boolean empty = true;
        for (int t : targets) if (t != 0) empty = false;
        if (empty) refresh = Math.min(refresh, time + .8f);
        ammo--;
        play(10);
        cooldown = time + .2f;
        reload = time + (ammo == 0 ? .5f : 3);
    }

    private void shooting(float dt) {
        if ((timer -= dt) <= 0) {
            end(score <= 500 ? 14 : score <= 1000 ? 15 : 16);
            return;
        }
        if (time >= refresh) {
            Arrays.fill(targets, 0);
            int count = 3 + random.nextInt(3);
            boolean gold = true;
            for (int i = 0; i < count; i++) {
                gold = gold && random.nextDouble() < Math.pow(.5, i);
                int pos;
                do {
                    pos = random.nextInt(10);
                } while (targets[pos] != 0);
                targets[pos] = gold ? 100 : 50;
            }
            refresh = time + 6.1f;
        }
        if (reload > 0 && time >= reload && ammo <= 4) {
            play(11);
            reload = 0;
            cooldown = time + 1;
            after(
                    1,
                    () -> {
                        ammo = 12;
                        unlock();
                    });
        }
    }

    private void beat(int lane) {
        if (fever > 0) {
            play(round == 2 ? 8 : 6 + random.nextInt(2));
            return;
        }
        play((round == 0 ? 4 : 6) + lane);
        for (int i = 0; i < notes.size(); i++) {
            Note note = notes.get(i);
            float y = (time - note.at) * 925;
            if (note.lane != lane || y <= 1179 || y >= 1385) continue;
            text = "命中";
            notes.remove(i);
            if (++score >= 6) {
                fever = 6;
                play(++round == 1 ? 9 : 10);
                notes.clear();
                Arrays.fill(beats, time + 8);
            }
            return;
        }
        text = "未命中";
    }

    private void rhythm(float dt) {
        if (fever > 0) {
            if ((fever -= dt) <= 0) {
                if (round >= 2) end(11);
                score = 0;
            }
            return;
        }
        if ((timer -= dt) <= 0) {
            end(12);
            return;
        }
        while (!notes.isEmpty() && time - notes.get(0).at >= 2) notes.remove(0);
        for (int i = 0; i < 2; i++)
            if (time >= beats[i]) {
                if (beats[i] != 0) notes.add(new Note(i, time));
                beats[i] = time + .4f + random.nextFloat() * .6f;
            }
    }

    /** Returns true when control should return to the scene. */
    boolean tick(float dt) {
        time += dt;
        if (result != 0) {
            if (player.busy() && kind != Kind.RHYTHM && kind != Kind.TARGETS && kind != Kind.PAIR)
                return false;
            if (result > 0) play(result);
            return true;
        }
        if (time >= until) {
            Runnable task = pending;
            pending = null;
            until = Float.POSITIVE_INFINITY;
            if (task != null) task.run();
            else unlock();
        }
        if (kind == Kind.TARGETS) shooting(dt);
        if (kind == Kind.TIMING && !finishing() && (timer -= dt) <= 0) end(13);
        if (!locked && kind == Kind.RHYTHM) rhythm(dt);
        if (!locked && kind == Kind.METER && time > cooldown && (value -= dt * 2) <= 0) end(12);
        return false;
    }

    private String percent(int id) {
        int n = player.progress(id);
        return n < 0 ? "…" : n + "%";
    }

    Frame frame() {
        String seconds = " · " + (int) Math.ceil(timer) + " 秒";
        String summary =
                switch (kind) {
                    case DRAW, CHOOSE -> "体力 " + hp + " · 对方 " + rival;
                    case PAIR -> "左右组合";
                    case METER -> "进度 " + (int) value + "%";
                    case TIMING -> "机会 " + hp + seconds;
                    case TARGETS -> score + " 分 · 余弹 " + ammo + seconds;
                    case RHYTHM -> score + "/6 · 爆发 " + round + "/2" + seconds;
                };
        String[] labels =
                switch (kind) {
                    case DRAW -> new String[] {"出拳"};
                    case CHOOSE -> SYMBOLS;
                    case PAIR -> new String[] {"左 " + percent(14), "右 " + percent(15), "确认"};
                    case METER -> new String[] {"连点"};
                    case TIMING -> new String[] {"绿区按下"};
                    case TARGETS -> {
                        String[] list = new String[10];
                        for (int i = 0; i < 10; i++)
                            list[i] = targets[i] == 100 ? "★" : targets[i] == 50 ? "◎" : "·";
                        yield list;
                    }
                    case RHYTHM ->
                            fever > 0
                                    ? new String[] {"连点 " + (int) Math.ceil(fever)}
                                    : new String[] {"左", "右"};
                };
        float[] points = new float[notes.size() * 2];
        for (int i = 0; i < notes.size(); i++) {
            Note n = notes.get(i);
            points[2 * i] = n.lane;
            points[2 * i + 1] = (time - n.at) * .5f;
        }
        return new Frame(kind, summary + "  " + text, labels, locked, value, aim(), points);
    }
}

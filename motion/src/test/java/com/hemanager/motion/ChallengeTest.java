package com.hemanager.motion;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.*;

public class ChallengeTest implements Challenge.Player {
    private final List<Integer> played = new ArrayList<>();
    private int cleared;

    public boolean busy() {
        return false;
    }

    public int progress(int id) {
        return 0;
    }

    public boolean trigger(int id, boolean force) {
        played.add(id);
        return true;
    }

    public void resetTrack(int id) {
        cleared = id;
    }

    @Test
    public void threeWinsAndThreeLossesEndBothHandGames() {
        for (Challenge.Kind kind : List.of(Challenge.Kind.DRAW, Challenge.Kind.CHOOSE)) {
            for (double roll : new double[] {.1, .8}) {
                played.clear();
                cleared = 0;
                Challenge game =
                        new Challenge(
                                kind,
                                this,
                                new Random() {
                                    public double nextDouble() {
                                        return roll;
                                    }
                                });
                game.tick(.6f);
                for (int turn = 0; turn < 3; turn++) {
                    assertFalse(game.frame().locked());
                    game.press(0);
                    game.tick(3);
                    game.tick(2);
                    if (kind == Challenge.Kind.CHOOSE && roll > .6)
                        game.complete(String.valueOf(12 + turn));
                    if (!game.finishing()) game.tick(14);
                }
                assertTrue(game.tick(.01f));
                if (roll < .6) assertTrue(played.contains(kind == Challenge.Kind.DRAW ? 18 : 11));
                else assertEquals(kind == Challenge.Kind.DRAW ? 17 : 10, cleared);
            }
        }
    }

    @Test
    public void meterAndTimingCanWinAndRejectLockedInput() {
        Challenge meter = new Challenge(Challenge.Kind.METER, this, new Random(1));
        meter.tick(1.1f);
        for (int i = 0; i < 5; i++) meter.press(0);
        assertTrue(meter.tick(.01f));
        assertEquals(10, (int) played.get(played.size() - 1));
        Challenge timing = new Challenge(Challenge.Kind.TIMING, this, new Random(2));
        for (int i = 0; i < 3; i++) {
            timing.tick(i == 0 ? 1 : 2);
            timing.press(0);
            timing.press(0);
            assertEquals(Math.min(100, 60 + 30 * i), timing.frame().value(), .001);
        }
        assertTrue(timing.tick(.01f));
        assertEquals(12, (int) played.get(played.size() - 1));
    }

    @Test
    public void targetHighScoreAndReload() {
        Challenge g = new Challenge(Challenge.Kind.TARGETS, this, new Random(3));
        for (int i = 0; i < 1600; i++) {
            if (g.tick(.01f)) break;
            String[] labels = g.frame().labels();
            for (int k = 0; k < labels.length; k++)
                if (!labels[k].equals("·")) {
                    g.press(k);
                    break;
                }
        }
        assertTrue(played.contains(11));
        assertEquals(16, (int) played.get(played.size() - 1));
    }

    @Test
    public void rhythmRequiresTwoFullRounds() {
        Challenge g = new Challenge(Challenge.Kind.RHYTHM, this, new Random(1));
        for (int i = 0; i < 5000; i++) {
            if (g.tick(.01f)) break;
            float[] notes = g.frame().notes();
            for (int j = 0; j < notes.length; j += 2)
                if (notes[j + 1] > .66 && notes[j + 1] < .7) g.press((int) notes[j]);
        }
        assertTrue(played.containsAll(List.of(9, 10, 11)));
        assertFalse(played.contains(12));
    }

    @Test
    public void drawnRoundAndExit() {
        Challenge c =
                new Challenge(
                        Challenge.Kind.DRAW,
                        this,
                        new Random() {
                            public double nextDouble() {
                                return .4;
                            }
                        });
        c.press(0);
        c.tick(.51f);
        assertTrue(played.isEmpty());
        c.press(0);
        c.tick(2);
        c.tick(2);
        assertEquals(Arrays.asList(15, 17), played);
        assertTrue(c.frame().status().contains("对方 2"));
        c.press(-1);
        assertTrue(c.tick(.01f));
        assertEquals(17, cleared);
    }

    @Test
    public void pairedAndRepeatedResults() {
        assertEquals(8, Challenge.combination(50, 0, false));
        assertEquals(9, Challenge.combination(30, 70, false));
        assertEquals(10, Challenge.combination(10, 40, false));
        assertEquals(11, Challenge.combination(0, 40, false));
        assertEquals(18, Challenge.combination(0, 40, true));
        assertEquals(13, Challenge.combination(30, 40, true));
        assertEquals(12, Challenge.combination(10, 10, false));
    }

    @Test
    public void timersExitWithConfiguredResults() {
        for (Challenge.Kind kind :
                new Challenge.Kind[] {
                    Challenge.Kind.TIMING,
                    Challenge.Kind.TARGETS,
                    Challenge.Kind.RHYTHM,
                    Challenge.Kind.METER
                }) {
            Challenge game = new Challenge(kind, this, new Random(2));
            int i = 0;
            while (i++ < 2000 && !game.tick(.02f)) {}
            assertTrue(i < 2000);
        }
        assertEquals(Arrays.asList(13, 14, 12, 12), played);
    }

    @Test
    public void chosenLossWaitsForCorrectCompletion() {
        Challenge game =
                new Challenge(
                        Challenge.Kind.CHOOSE,
                        this,
                        new Random() {
                            public double nextDouble() {
                                return .72;
                            }
                        });
        game.tick(.6f);
        game.press(0);
        game.tick(3);
        game.tick(2);
        assertEquals(Arrays.asList(4, 12), played);
        game.complete("11");
        game.tick(1);
        assertTrue(game.frame().locked());
        game.complete("12");
        game.tick(.61f);
        assertFalse(game.frame().locked());
    }
}

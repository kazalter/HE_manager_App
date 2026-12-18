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

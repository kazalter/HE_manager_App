package com.hemanager.motion;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class LoadProgressTest {
    @Test
    public void crossCoreKeepsProgressAcrossBridgeAndStartsFreshForStill() {
        assertEquals("正在切换场景 · 0%", RigLoader.Step.TARGET.label(0));
        assertEquals(RigLoader.Step.TARGET.label(100), RigLoader.Step.BRIDGE.label(0));
        assertEquals("正在切换场景 · 99%", RigLoader.Step.BRIDGE.label(99));
        List<Integer> values = new ArrayList<>();
        LoadProgress still = new LoadProgress(values::add);
        var image = still.part(90);
        image.report(1, 2);
        image.finish();
        image.finish();
        assertEquals(Arrays.asList(45, 90), values);
    }

    @Test
    public void guestCountsCachedAndUnknownLengthPagesOnce() {
        List<Integer> values = new ArrayList<>();
        LoadProgress load = new LoadProgress(values::add);
        load.configured();
        load.part(5).finish();
        var skeleton = load.part(25);
        skeleton.report(1, 5);
        skeleton.report(1, 6);
        skeleton.finish();
        load.part(25).finish();
        var page = load.part(25);
        page.report(50, -1);
        page.finish();
        page.finish();
        assertEquals(Arrays.asList(10, 15, 20, 40, 65, 90), values);
    }

    @Test
    public void liveCombinesParallelFilesAndReservesInstallation() throws Exception {
        List<Integer> values = new ArrayList<>();
        LoadProgress load = new LoadProgress(values::add);
        load.configured();
        Thread refs =
                new Thread(
                        () -> {
                            for (int i = 0; i < 137; i++) load.part(30.0 / 137).finish();
                        });
        refs.start();
        var page = load.part(50);
        for (int i = 1; i <= 256; i++) page.report(i, 256);
        page.finish();
        refs.join();
        int previous = 0;
        for (int percent : values) {
            assertTrue(percent > previous);
            previous = percent;
        }
        assertEquals(90, previous);
    }
}

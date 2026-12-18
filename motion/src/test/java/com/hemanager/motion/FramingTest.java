package com.hemanager.motion;

import static org.junit.Assert.*;

import com.hemanager.motion.Framing.Box;

import org.json.JSONObject;
import org.junit.Test;

import java.io.*;
import java.util.Arrays;

public class FramingTest {
    @Test
    public void onlyClosedMasksAreWindows() {
        Box low = new Box(-20, -20, 40, 15), high = new Box(-20, 5, 40, 15);
        Box left = new Box(-20, -20, 10, 40), right = new Box(10, -20, 10, 40);
        assertEquals(new Box(-10, -5, 20, 10), Framing.mask(Arrays.asList(low, right, high, left)));
        assertNull(Framing.mask(Arrays.asList(low, new Box(10, 0, 1, 40), high, left)));
        assertNull(Framing.mask(Arrays.asList(low, left, high)));
    }

    @Test
    public void linkedAndMirroredWindows() throws Exception {
        JSONObject ui = new JSONObject("{scale:-0.5,pos:[100,-200]}");
        assertEquals(
                new Box(-2760, -1040, 5120, 2880), Framing.choose(new Box(0, 0, 8, 6), ui, true));
        assertEquals(
                new Box(-2760, -1040, 5120, 2880),
                Framing.choose(new Box(0, 0, 90000, 20000), ui, false));
        assertEquals(new Box(-9, 2, 8, 6), Framing.choose(new Box(1, 2, 8, 6), ui, false));
        assertNull(Framing.choose(new Box(1, 2, 0, 0), null, false));
    }

    @Test
    public void detachedArtDoesNotShrinkTheVisibleStage() {
        Box export = new Box(-280, -50, 400, 100);
        Box composition = new Box(-90, -50, 180, 100);
        Box base = new Box(-95, -40, 155, 80);
        assertTrue(Framing.excessive(export, composition));
        assertFalse(Framing.excessive(composition, composition));
        assertEquals(new Box(-98, -50, 191, 100), Framing.refine(export, composition, base));
        assertEquals(export, Framing.refine(export, composition, new Box(100, 0, 20, 20)));
        assertEquals(export, Framing.refine(export, composition, null));
        assertEquals(export, Framing.refine(export, composition, export));
    }

    @Test
    public void portraitStageKeepsInteractionExtentAndOverscan() {
        Box stage = new Box(-1280, -720, 2560, 1440);
        assertEquals(0, Framing.stageInset(stage, 1700, 2136));
        assertEquals(280, Framing.stageInset(stage, 2560f * 800 / 360, 800), 1);
        assertEquals(0, Framing.stageInset(new Box(0, 0, 2560, 3200), 3000, 800));
    }

    @Test
    public void singleIllustrationCanOutgrowItsBottomAnchoredPrefab() {
        Box base = new Box(-1100, -80, 2200, 1250), art = new Box(-2600, 20, 5500, 4000);
        assertEquals(art, Framing.illustration(base, base, art, false, Float.NaN));
        assertEquals(
                base, Framing.illustration(base, base, new Box(0, 0, 100000, 100000), false, 0));
        assertEquals(base, Framing.illustration(base, base, art, true, 200));
        assertTrue(Framing.illustration(base, base, art, true, 1100).h() > base.h());
    }

    @Test
    public void zoomAroundFingerAndPanWithViewportScale() {
        Framing v = new Framing();
        v.move(100, 50, 110, 60, 2, 3);
        assertEquals(300, v.dx + 110 * 3 / v.zoom, .001);
        assertEquals(-150, v.dy - 60 * 3 / v.zoom, .001);
        v.move(0, 0, 0, 0, 100, 1);
        assertEquals(8, v.zoom, 0);
        v.reset();
        assertEquals(0, v.dx, 0);
        assertEquals(1, v.zoom, 0);
    }

    @Test
    public void compositionAndOffsetsSurviveRotationAndScaleChanges() {
        Framing v = new Framing();
        Box frame = new Box(-10, -10, 2000, 1000);
        assertEquals(2, v.unit(frame, 1000, 1000), .001);
        v.mode = Framing.Mode.FILL;
        assertEquals(1, v.unit(frame, 1000, 1000), .001);
        v.move(0, 0, -100, 30, 2, 1);
        String saved = v.encode(frame);
        v.restore(new Box(0, 0, 4000, 2000), saved);
        assertEquals(Framing.Mode.FILL, v.mode);
        assertEquals(100, v.dx, .001);
        assertEquals(30, v.dy, .001);
        v.restore(frame, "ORIGINAL,NaN,1,1");
        assertEquals(Framing.Mode.FIT, v.mode);
        assertEquals(1, v.zoom, 0);
    }

    @Test
    public void budgetShrinksBeforeTheLowMemoryThreshold() {
        long m = 1024L * 1024;
        assertEquals(128 * m, RigLoader.cacheBudget(4096 * m, 512 * m, false));
        assertEquals(64 * m, RigLoader.cacheBudget(1024 * m, 512 * m, false));
        assertEquals(0, RigLoader.cacheBudget(700 * m, 512 * m, false));
        assertEquals(0, RigLoader.cacheBudget(4096 * m, 512 * m, true));
    }

    @Test
    public void alphaBelongsToPageHeader() throws IOException {
        String page = "a.png\nsize: 1,1\npma:\ttrue\npart\nbounds: 0,0,1,1\n";
        assertTrue(new AtlasPages(new StringReader(page + "\nb.png\npma:true")).pma);
        assertFalse(new AtlasPages(new StringReader("a.png\npart\npma:true")).pma);
        assertThrows(
                IOException.class,
                () -> new AtlasPages(new StringReader(page + "\nb.png\nsize:1,1")));
        assertThrows(IOException.class, () -> new AtlasPages(new StringReader("../x.png")));
    }

    @Test
    public void retainPrecisionAndUtf8WithoutNumericLexemes() throws Exception {
        File file = File.createTempFile("spine", ".json");
        try {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write("{\"动画\":[-1.25,3,9.5e-3]}".getBytes("UTF-8"));
            }
            var values = SkeletonReader.read(file).get("动画");
            assertEquals(-1.25, values.getDouble(0), 0);
            assertEquals(3, values.getInt(1));
            assertEquals(.0095, values.getDouble(2), .00001);
        } finally {
            file.delete();
        }
    }
}

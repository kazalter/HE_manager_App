package com.hemanager.motion;

public final class BenchmarkActivity extends MotionActivity {
    private java.nio.ByteBuffer pixels;
    private String[] queue;
    private int cursor;

    // Read a sparse grid of the rendered surface. This profile is never used for frame timing.
    @Override
    String sample(
            String id,
            boolean failed,
            Rig rig,
            com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch batch) {
        String result = "error";
        if (!failed && getIntent().getBooleanExtra("visual", false)) {
            try {
                java.io.File root = getExternalFilesDir("audit");
                if (root == null) throw new IllegalStateException("No app-specific directory");
                boolean portrait = getIntent().getBooleanExtra("portrait", false);
                int w = portrait ? 360 : 768, h = portrait ? 800 : 512;
                VisualProbe probe = new VisualProbe(root, rig, batch, w, h);
                int count =
                        probe.capture(
                                getIntent().getBooleanExtra("cut", false),
                                getIntent().getBooleanExtra("allClips", false));
                result = "frames=" + count + " gl=" + android.opengl.GLES20.glGetError();
            } catch (Exception e) {
                android.util.Log.e("HEMotion", "Visual probe failed", e);
            }
        } else if (!failed) {
            // Inspect each direction at the actual handoff. Some cuts are still
            // completely transparent at the nominal midpoint.
            String bridge = getIntent().getStringExtra("bridge");
            boolean inspectCut = "forward".equals(bridge) || "back".equals(bridge);
            if (inspectCut) {
                rig.rewind(true);
                rig.transition("back".equals(bridge));
                var entry = rig.state.getCurrent(0);
                float fraction = rig.handoffFraction();
                android.util.Log.i("HEMotion", "handoff fraction=" + fraction);
                entry.setTrackTime(fraction * entry.getAnimationEnd());
                rig.update(0);
                // A black fade is real content. Compare against grey instead of testing luminance.
                com.badlogic.gdx.Gdx.gl.glClearColor(.6f, .6f, .6f, 1);
                com.badlogic.gdx.Gdx.gl.glClear(com.badlogic.gdx.graphics.GL20.GL_COLOR_BUFFER_BIT);
                rig.draw(batch);
            }
            int w = getGraphics().getWidth(), h = getGraphics().getHeight();
            if (pixels == null || pixels.capacity() < 4 * w * h)
                pixels = java.nio.ByteBuffer.allocateDirect(4 * w * h);
            pixels.clear();
            android.opengl.GLES20.glReadPixels(0, 0, w, h, 0x1908, 0x1401, pixels);
            int hits = 0, total = 0, left = w, right = 0, top = 0, bottom = h;
            for (int y = 4; y < h; y += 12)
                for (int x = 4; x < w; x += 12) {
                    int p = 4 * (w * y + x);
                    total++;
                    int r = pixels.get(p) & 255,
                            g = pixels.get(p + 1) & 255,
                            b = pixels.get(p + 2) & 255;
                    if (inspectCut
                            ? Math.max(
                                            Math.max(Math.abs(r - 153), Math.abs(g - 153)),
                                            Math.abs(b - 153))
                                    <= 4
                            : Math.max(Math.max(r, g), b) < 38) continue;
                    left = Math.min(x, left);
                    bottom = Math.min(y, bottom);
                    top = Math.max(y, top);
                    right = Math.max(x, right);
                    hits++;
                }
            result =
                    "coverage="
                            + hits * 1000 / total
                            + " box="
                            + left
                            + ","
                            + bottom
                            + ","
                            + right
                            + ","
                            + top
                            + " size="
                            + w
                            + "x"
                            + h
                            + " gl="
                            + android.opengl.GLES20.glGetError();
        }
        android.util.Log.i("HEAudit", id + " " + result);
        if (queue == null)
            queue =
                    getIntent().getStringExtra("batch") == null
                            ? new String[0]
                            : getIntent().getStringExtra("batch").split(",");
        if (cursor < Math.min(queue.length, 64)) return queue[cursor++];
        android.util.Log.i("HEAudit", "done");
        runOnUiThread(this::finish);
        return null;
    }

    @Override
    public void hit(String scene, String action) {
        trace("hit scene=" + scene + " action=" + action);
    }

    @Override
    public String replayStep(String id, int i) {
        if (id.contains("ra05")) return new String[] {"5", "7", "11", "2", "2", "6", "6"}[i % 7];
        if (id.contains("skin131_ra")) return "6";
        if (id.contains("mareerouge06b")) return new String[] {"13", "20", "12", "11", "24"}[i % 5];
        return null;
    }

    @Override
    protected void addHostActions(android.widget.FrameLayout frame, String id) {
        ViewerLink.add(this, frame, id, () -> sceneId);
    }

    @Override
    protected Library source() throws Exception {
        return new Library(this, "http://127.0.0.1:18732/", "fixture-v1");
    }

    @Override
    protected int percent() {
        return getIntent().getIntExtra("percent", 100);
    }

    @Override
    protected String mode() {
        String value = getIntent().getStringExtra("mode");
        return value == null ? "bench" : value;
    }
}

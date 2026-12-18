package com.hemanager.motion;

public final class BenchmarkActivity extends MotionActivity {
    private java.nio.ByteBuffer pixels;
    private String[] queue;
    private int cursor;

    // Read a sparse grid of the rendered surface. This profile is never used for frame timing.
    @Override
    String sample(String id, boolean failed) {
        String result = "error";
        if (!failed) {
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
                    if (Math.max(
                                    Math.max(pixels.get(p) & 255, pixels.get(p + 1) & 255),
                                    pixels.get(p + 2) & 255)
                            < 38) continue;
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
    public String replayStep(String id, int i) {
        if (id.contains("ra05")) return new String[] {"5", "7", "11", "2", "2", "6", "6"}[i % 7];
        if (id.contains("skin131_ra")) return "6";
        if (id.contains("mareerouge06b")) return new String[] {"13", "20", "12", "11", "24"}[i % 5];
        return null;
    }

    // Testing only. Use an explicit package, and pass just the validated catalog key.
    @Override
    protected void addHostActions(android.widget.FrameLayout frame, String id) {
        if (!getPackageName().equals("com.hemanager.mobile.motionqa")) return;
        android.widget.Button open = new android.widget.Button(this);
        open.setText("用独立观看器打开");
        open.setOnClickListener(
                v -> {
                    try {
                        startActivity(
                                new android.content.Intent("com.hemanager.viewer.OPEN")
                                        .setClassName(
                                                "com.hemanager.viewer.qa",
                                                "com.hemanager.viewer.LibraryActivity")
                                        .putExtra("skin", id));
                    } catch (android.content.ActivityNotFoundException e) {
                        info("未安装独立观看器，仍可使用 HE 网页入口");
                    }
                });
        frame.addView(
                open,
                new android.widget.FrameLayout.LayoutParams(
                        -2, -2, android.view.Gravity.BOTTOM | android.view.Gravity.START));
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

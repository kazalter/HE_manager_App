package com.hemanager.motion;

public final class BenchmarkActivity extends MotionActivity {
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

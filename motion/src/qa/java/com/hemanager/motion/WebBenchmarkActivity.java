package com.hemanager.motion;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.WindowManager;
import android.webkit.*;

public final class WebBenchmarkActivity extends Activity {
    private WebView view;

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        long start = SystemClock.elapsedRealtime();
        String id = getIntent().getStringExtra("skin");
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,180}")) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredRefreshRate = 60;
        getWindow().setAttributes(params);
        view = new WebView(this);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setDomStorageEnabled(true);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        view.setWebChromeClient(
                new WebChromeClient() {
                    public boolean onConsoleMessage(ConsoleMessage m) {
                        if (m.message().startsWith("motion-ready"))
                            Log.i(
                                    "HEMotion",
                                    "ready web ms="
                                            + (SystemClock.elapsedRealtime() - start)
                                            + " "
                                            + m.message());
                        if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                            Log.e("HEMotion", "Web error: " + m.lineNumber());
                        return true;
                    }
                });
        String target = getIntent().getStringExtra("scene");
        String scene = Library.valid(target) ? target : id;
        if (getIntent().getBooleanExtra("link", false)) {
            android.widget.FrameLayout root = new android.widget.FrameLayout(this);
            root.addView(view);
            ViewerLink.add(this, root, id, () -> scene);
            setContentView(root);
        } else setContentView(view);
        view.loadUrl("http://127.0.0.1:18732/index.html?skin=" + scene);
    }

    @Override
    protected void onPause() {
        if (view != null) view.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (view != null) view.onResume();
    }

    @Override
    protected void onDestroy() {
        if (view != null) view.destroy();
        super.onDestroy();
    }
}

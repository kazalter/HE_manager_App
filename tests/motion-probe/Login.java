package com.hemanager.motionaudit;

import android.app.*;
import android.os.*;
import android.view.accessibility.AccessibilityNodeInfo;

// Retain the original test harness component name. No login automation or network access.
public final class Login extends Instrumentation {
    static final String TARGET = "com.hemanager.viewer.qa";
    boolean pinch;

    public void onCreate(Bundle args) {
        pinch = "true".equals(args.getString("pinch"));
        super.onCreate(args);
        start();
    }

    private AccessibilityNodeInfo root() {
        UiAutomation auto = getUiAutomation();
        for (int n = 0; n < 35; n++) {
            SystemClock.sleep(160);
            auto.clearCache();
            AccessibilityNodeInfo root = auto.getRootInActiveWindow();
            if (root != null && TARGET.contentEquals(root.getPackageName())) return root;
        }
        throw new AssertionError("No QA window within 5 seconds");
    }

    private void check(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            if (pinch) {
                check(
                        "com.hemanager.viewer.qa".contentEquals(root().getPackageName()),
                        "Wrong package");
                long start = SystemClock.uptimeMillis();
                for (int i = 0; i <= 23; i++) {
                    int count = i == 0 || i == 23 ? 1 : 2;
                    int action = i == 0 ? 0 : i == 1 ? 261 : i == 22 ? 262 : i == 23 ? 1 : 2;
                    android.view.MotionEvent.PointerProperties[] p =
                            new android.view.MotionEvent.PointerProperties[count];
                    android.view.MotionEvent.PointerCoords[] coords =
                            new android.view.MotionEvent.PointerCoords[count];
                    for (int j = 0; j < count; j++) {
                        p[j] = new android.view.MotionEvent.PointerProperties();
                        p[j].id = j;
                        p[j].toolType = 1;
                        coords[j] = new android.view.MotionEvent.PointerCoords();
                        coords[j].x =
                                1600
                                        + (j == 0 ? -1 : 1)
                                                * (200 + Math.max(0, Math.min(20, i - 1)) * 10);
                        coords[j].y = 1068;
                        coords[j].pressure = 1;
                        coords[j].size = 1;
                    }
                    android.view.MotionEvent ev =
                            android.view.MotionEvent.obtain(
                                    start,
                                    SystemClock.uptimeMillis(),
                                    action,
                                    count,
                                    p,
                                    coords,
                                    0,
                                    0,
                                    1f,
                                    1f,
                                    0,
                                    0,
                                    4098,
                                    0);
                    check(getUiAutomation().injectInputEvent(ev, true), "inject failed");
                    ev.recycle();
                    SystemClock.sleep(18);
                }
                result.putString("result", "pinch complete");
                finish(Activity.RESULT_OK, result);
                return;
            }
            throw new AssertionError("Specify -e pinch true");
        } catch (Throwable e) {
            result.putString("error", e.getMessage());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}

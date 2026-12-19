package com.hemanager.motionaudit;

import android.app.*;
import android.os.*;
import android.view.accessibility.AccessibilityNodeInfo;

// Local test harness. Only the isolated QA app and the loopback fixture are allowed.
public final class Login extends Instrumentation {
    static final String TARGET = "com.hemanager.viewer.qa";
    boolean pinch, fixture;
    String panel;

    public void onCreate(Bundle args) {
        pinch = "true".equals(args.getString("pinch"));
        fixture = "true".equals(args.getString("fixture"));
        panel = args.getString("panel");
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

    private void setField(AccessibilityNodeInfo node, String value) {
        check(TARGET.contentEquals(node.getPackageName()) && node.isEditable(), "Not QA field");
        Bundle data = new Bundle();
        data.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        check(
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, data),
                "Cannot set QA field");
    }

    private void collect(AccessibilityNodeInfo node, java.util.List<AccessibilityNodeInfo> list) {
        if (node == null || !TARGET.contentEquals(node.getPackageName())) return;
        if (node.isEditable()) list.add(node);
        for (int i = 0; i < node.getChildCount(); i++) collect(node.getChild(i), list);
    }

    private void connectFixture() {
        AccessibilityNodeInfo window = root();
        check(!window.findAccessibilityNodeInfosByText("连接媒体库").isEmpty(), "Not QA login");
        java.util.List<AccessibilityNodeInfo> list = new java.util.ArrayList<>();
        collect(window, list);
        check(list.size() == 3 && list.get(2).isPassword(), "Not a QA form");
        setField(list.get(0), "http://127.0.0.1:18732");
        setField(list.get(1), "qa");
        setField(list.get(2), "demo");
        SystemClock.sleep(160);
        list.clear();
        window = root();
        collect(window, list);
        check(
                list.size() == 3
                        && "http://127.0.0.1:18732".contentEquals(list.get(0).getText())
                        && "qa".contentEquals(list.get(1).getText()),
                "Unexpected address or identity");
        java.util.List<AccessibilityNodeInfo> submit =
                window.findAccessibilityNodeInfosByText("连接并浏览装束");
        check(
                submit.size() == 1
                        && TARGET.contentEquals(submit.get(0).getPackageName())
                        && submit.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK),
                "Cannot open QA gallery");
    }

    private AccessibilityNodeInfo visible(
            AccessibilityNodeInfo window, String label, boolean prefix) {
        for (AccessibilityNodeInfo n : window.findAccessibilityNodeInfosByText(label)) {
            if (!TARGET.contentEquals(n.getPackageName()) || !n.isVisibleToUser() || !n.isEnabled())
                continue;
            String text = String.valueOf(n.getText());
            if ((prefix ? text.startsWith(label) : label.equals(text))
                    || label.equals(n.getContentDescription())) return n;
        }
        return null;
    }

    private void tap(AccessibilityNodeInfo node) {
        android.graphics.Rect rect = new android.graphics.Rect();
        node.getBoundsInScreen(rect);
        UiAutomation auto = getUiAutomation();
        AccessibilityNodeInfo active = auto.getRootInActiveWindow();
        check(
                active != null
                        && TARGET.contentEquals(active.getPackageName())
                        && active.getWindowId() == node.getWindowId()
                        && !rect.isEmpty()
                        && node.isClickable(),
                "QA window changed");
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] {0, 1}) {
            android.view.MotionEvent ev =
                    android.view.MotionEvent.obtain(
                            now,
                            SystemClock.uptimeMillis(),
                            action,
                            rect.exactCenterX(),
                            rect.exactCenterY(),
                            0);
            ev.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            check(auto.injectInputEvent(ev, true), "panel tap failed");
            ev.recycle();
            SystemClock.sleep(12);
        }
    }

    // React to visible UI and the same indicator labels a screen reader receives.
    // No game internals, logcat, fixed seeds or forced outcomes.
    private int playPanel() {
        UiAutomation auto = getUiAutomation();
        long start = SystemClock.uptimeMillis();
        int taps = 0;
        int qaWindow = root().getWindowId();
        while (SystemClock.uptimeMillis() - start < 98000) {
            auto.clearCache();
            AccessibilityNodeInfo window = auto.getRootInActiveWindow();
            if (window == null) window = root();
            check(
                    TARGET.contentEquals(window.getPackageName())
                            && window.getWindowId() == qaWindow,
                    "QA window changed during playback");
            if (visible(window, "退出", false) == null) {
                if (taps > 0) return taps;
                check(SystemClock.uptimeMillis() - start < 3000, "Panel not found");
                SystemClock.sleep(100);
                continue;
            }
            AccessibilityNodeInfo button = null;
            if ("TIMING".equals(panel)) {
                if (visible(window, "指针在绿区", false) != null)
                    button = visible(window, "绿区按下", false);
            } else if ("TARGETS".equals(panel)) {
                button = visible(window, "★", false);
                if (button == null) button = visible(window, "◎", false);
            } else if ("RHYTHM".equals(panel)) {
                if (visible(window, "左侧音符在绿区", false) != null
                        || visible(window, "两侧音符在绿区", false) != null)
                    button = visible(window, "左", false);
                else if (visible(window, "右侧音符在绿区", false) != null)
                    button = visible(window, "右", false);
                else button = visible(window, "连点 ", true);
            } else if ("DRAW".equals(panel)) button = visible(window, "出拳", false);
            else if ("CHOOSE".equals(panel)) button = visible(window, "石头", false);
            else throw new AssertionError("Invalid panel");
            if (button != null) {
                tap(button);
                taps++;
                SystemClock.sleep(
                        "TARGETS".equals(panel) ? 215 : "RHYTHM".equals(panel) ? 110 : 350);
            } else
                SystemClock.sleep("RHYTHM".equals(panel) ? 23 : "TIMING".equals(panel) ? 70 : 130);
        }
        throw new AssertionError("Panel timeout after " + taps + " taps");
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            if (panel != null) {
                result.putString("result", "completed " + panel + " taps=" + playPanel());
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (fixture) {
                connectFixture();
                result.putString("result", "fixture submitted");
                finish(Activity.RESULT_OK, result);
                return;
            }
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
            throw new AssertionError("Specify -e pinch true or -e fixture true");
        } catch (Throwable e) {
            result.putString("error", e.getMessage());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}

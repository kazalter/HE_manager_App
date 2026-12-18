package com.hemanager.motion;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

final class ViewerLink {
    private static final String TARGET = "com.hemanager.viewer.qa";

    interface Scene {
        String current();
    }

    static void add(Activity owner, FrameLayout frame, String id, Scene scene) {
        if (!owner.getPackageName().equals("com.hemanager.mobile.motionqa")) return;
        Button open = new Button(owner);
        open.setText("用独立观看器打开");
        open.setOnClickListener(
                v -> {
                    String next = scene.current();
                    if (!Library.valid(id) || next != null && !Library.valid(next)) return;
                    try {
                        if (owner.getPackageManager()
                                        .checkSignatures(owner.getPackageName(), TARGET)
                                != PackageManager.SIGNATURE_MATCH) {
                            Toast.makeText(owner, "未安装匹配的 HE Viewer，可继续在当前页面观看", Toast.LENGTH_SHORT)
                                    .show();
                            return;
                        }
                        Intent link =
                                new Intent("com.hemanager.viewer.OPEN")
                                        .setClassName(
                                                TARGET, "com.hemanager.viewer.LibraryActivity")
                                        .putExtra("skin", id);
                        if (next != null) link.putExtra("scene", next);
                        owner.startActivityForResult(link, 42);
                    } catch (android.content.ActivityNotFoundException
                            | SecurityException failure) {
                        Toast.makeText(owner, "观看器不可用，可继续在当前页面观看", Toast.LENGTH_SHORT).show();
                    }
                });
        frame.addView(open, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
    }
}

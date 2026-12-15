package com.hemanager.mobile;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import java.io.File;

public final class PhotoActivity extends MangaActivity {
    // Only fade the viewer. The default activity transition also moves the wall beneath it.
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.photo_fade_in, 0);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, R.anim.photo_fade_out);
        } else {
            overridePendingTransition(R.anim.photo_fade_in, 0);
        }
    }

    @Override public void finish() {
        super.finish();
        if (Build.VERSION.SDK_INT < 34) overridePendingTransition(0, R.anim.photo_fade_out);
    }

    /** A soft field of colors behind the uncropped photo. Only decode a thumbnail on
     * the pager's IO thread. The full-resolution image stays in the tiled viewer. */
    static Bitmap backdrop(File file) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        int edge = Math.max(options.outWidth, options.outHeight);
        if (edge < 1) return null;
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > 80) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap tiny = BitmapFactory.decodeFile(file.getPath(), options);
        if (tiny == null) return null;
        try {
            int w = tiny.getWidth(), h = tiny.getHeight();
            int[] pixels = new int[w * h];
            tiny.getPixels(pixels, 0, w, 0, 0, w, h);
            int[] colors = new int[64];
            for (int row = 0; row < 8; row++) {
                for (int col = 0; col < 8; col++) {
                    int cx = (2 * col + 1) * w / 16, cy = (2 * row + 1) * h / 16;
                    int r = 0, g = 0, b = 0, count = 0;
                    for (int y = Math.max(0, cy - h / 5); y <= Math.min(h - 1, cy + h / 5); y++) {
                        for (int x = Math.max(0, cx - w / 5); x <= Math.min(w - 1, cx + w / 5); x++) {
                            int c = pixels[y * w + x];
                            r += Color.red(c);
                            g += Color.green(c);
                            b += Color.blue(c);
                            count++;
                        }
                    }
                    colors[row * 8 + col] = Color.rgb(14 + r / (3 * count), 15 + g / (3 * count), 19 + b / (3 * count));
                }
            }
            return Bitmap.createBitmap(colors, 8, 8, Bitmap.Config.ARGB_8888);
        } finally {
            tiny.recycle();
        }
    }
}

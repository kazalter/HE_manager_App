package com.hemanager.motion;

import android.content.Context;
import android.graphics.*;
import android.view.View;

import org.json.JSONArray;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Non-interactive overlay. Hit testing always uses the engine, including while hidden. */
public final class HintLayer extends View {
    public static class Marker {
        public final float x, y, progress;
        public final String type;
        public JSONArray gate;
        String symbol;
        boolean enabled = true;

        public Marker(float x, float y, String type, float progress) {
            this.x = x;
            this.y = y;
            this.type = type;
            this.progress = progress;
        }
    }

    private final int mint = 0xff82e6cc;
    private List<? extends Marker> list = Collections.emptyList();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PointF flash;
    private long flashAt;

    public HintLayer(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void show(List<? extends Marker> markers) {
        list = markers;
        invalidate();
    }

    void flash(float x, float y) {
        flash = new PointF(x, y);
        flashAt = android.os.SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float scale = getResources().getDisplayMetrics().density;
        c.scale(scale, scale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (var dot : list) {
            c.save();
            c.translate(dot.x, dot.y);
            boolean drag = dot.type.startsWith("drag"), target = dot.type.equals("target");
            boolean hold = dot.type.toLowerCase(Locale.ROOT).contains("hold");
            int color =
                    dot.type.equals("scene")
                            ? 0xffcaa6ff
                            : drag ? 0xffffcc73 : target ? 0xffcfb4ff : mint;
            float r = target ? 20 : drag || hold || dot.symbol != null ? 14 : 10;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x9a0b111b);
            c.drawCircle(0, 0, r + 2, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color);
            paint.setAlpha(dot.enabled ? 255 : 105);
            paint.setStrokeWidth(1.6f);
            c.drawCircle(0, 0, r, paint);
            if (dot.symbol != null) {
                paint.setStyle(Paint.Style.FILL);
                paint.setTextSize(16);
                paint.setTypeface(Typeface.DEFAULT_BOLD);
                paint.setTextAlign(Paint.Align.CENTER);
                c.drawText(dot.symbol, 0, -(paint.ascent() + paint.descent()) / 2, paint);
            } else if (drag) {
                c.drawLine(-7, 0, 7, 0, paint);
                for (int sign : new int[] {-1, 1})
                    for (int dir : new int[] {-1, 1})
                        c.drawLine(sign * 7, 0, sign * 3, dir * 4, paint);
            } else if (hold) {
                c.drawLine(0, -7, 0, 0, paint);
                c.drawLine(0, 0, 5, 3, paint);
            } else if (!target) {
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(0, 0, 4, paint);
            }
            if (dot.progress > 0 || drag && hold) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f);
                paint.setColor(dot.progress > 0 ? Color.WHITE : 0x93ffffff);
                float ring = r + 4;
                c.drawArc(
                        -ring,
                        -ring,
                        ring,
                        ring,
                        -90,
                        dot.progress > 0 ? 360 * dot.progress : 360,
                        false,
                        paint);
            }
            if (dot.gate != null && dot.gate.length() > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xb0000000);
                c.drawRoundRect(-25, r + 3, 25, r + 12, 4, 4, paint);
                paint.setColor(color);
                for (int i = 0; i < dot.gate.length(); i++) {
                    float x = -23 + (float) dot.gate.optDouble(i) * 46;
                    c.drawRect(x - 1, r + 4, x + (i == 0 ? 2 : .2f), r + 11, paint);
                }
            }
            c.restore();
        }
        if (flash != null) {
            float t = (android.os.SystemClock.uptimeMillis() - flashAt) / 250f;
            if (t >= 1) flash = null;
            else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2f);
                paint.setColor(mint);
                paint.setAlpha((int) (210 * (1 - t)));
                c.drawCircle(flash.x, flash.y, 14 + 22 * t, paint);
                postInvalidateOnAnimation();
            }
        }
    }
}

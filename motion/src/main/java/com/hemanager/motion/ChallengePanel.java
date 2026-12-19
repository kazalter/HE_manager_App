package com.hemanager.motion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;

@android.annotation.SuppressLint(
        "ViewConstructor") // Programmatic only, requires a live input sink.
final class ChallengePanel extends LinearLayout {
    interface Input {
        void send(int index);
    }

    private final Input input;
    private final TextView title, help, restart;
    private final LinearLayout rows;
    private final Indicator indicator;
    private final ArrayList<TextView> buttons = new ArrayList<>();
    private Challenge.Frame last;

    ChallengePanel(Context context, Input input) {
        super(context);
        this.input = input;
        setOrientation(VERTICAL);
        setPadding(dp(10), dp(4), dp(10), dp(10));
        setBackground(round(0xee121d29, 20));
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = new TextView(context);
        title.setTextSize(14);
        title.setTextColor(0xffedf3ff);
        header.addView(title, new LayoutParams(0, -2, 1));
        restart = button(-2);
        restart.setText("重来");
        restart.setBackground(null);
        restart.setTextColor(0xff84e6cd);
        header.addView(restart, dp(56), dp(48));
        TextView leave = button(-1);
        leave.setText("退出");
        leave.setBackground(null);
        leave.setTextColor(0xff84e6cd);
        header.addView(leave, dp(56), dp(48));
        addView(header);
        help = new TextView(context);
        help.setTextSize(13);
        help.setTextColor(0xffb7cddd);
        help.setPadding(dp(4), 0, dp(4), dp(5));
        addView(help);
        indicator = new Indicator(context);
        addView(indicator, -1, dp(42));
        rows = new LinearLayout(context);
        rows.setOrientation(VERTICAL);
        addView(rows);
        setVisibility(GONE);
        setClickable(true);
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView button(int i) {
        TextView t = new TextView(getContext());
        t.setGravity(Gravity.CENTER);
        t.setTextSize(15);
        t.setTextColor(0xfff3f6fd);
        t.setBackground(round(0xff2c4157, 12));
        t.setOnClickListener(v -> input.send(i));
        return t;
    }

    void show(Challenge.Frame frame) {
        if (frame == null) {
            last = null;
            setVisibility(GONE);
            return;
        }
        setVisibility(VISIBLE);
        if (last == null || !last.status().equals(frame.status())) title.setText(frame.status());
        restart.setEnabled(frame.canRestart());
        restart.setAlpha(frame.canRestart() ? 1f : .4f);
        boolean rhythm = frame.kind() == Challenge.Kind.RHYTHM;
        if (last == null
                || last.kind() != frame.kind()
                || frame.labels().length != buttons.size()) {
            help.setText(Challenge.help(frame.kind()));
            rows.removeAllViews();
            buttons.clear();
            LinearLayout row = null;
            for (int i = 0; i < frame.labels().length; i++) {
                if (i % 5 == 0) {
                    row = new LinearLayout(getContext());
                    rows.addView(row);
                }
                TextView t = button(i);
                LayoutParams lp = new LayoutParams(0, dp(48), 1);
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(t, lp);
                buttons.add(t);
            }
            indicator.setVisibility(
                    rhythm
                                    || frame.kind() == Challenge.Kind.TIMING
                                    || frame.kind() == Challenge.Kind.METER
                            ? VISIBLE
                            : GONE);
            indicator.getLayoutParams().height = dp(rhythm ? 110 : 42);
        }
        for (int i = 0; i < buttons.size(); i++) {
            TextView t = buttons.get(i);
            String label = frame.labels()[i];
            if (!label.contentEquals(t.getText())) {
                t.setText(label);
                t.setTextColor("★".equals(label) ? 0xffffd479 : 0xffeff8ff);
                if (frame.kind() == Challenge.Kind.TARGETS)
                    t.setContentDescription("靶位 " + (i + 1) + " " + label);
            }
            t.setEnabled(!frame.locked());
            t.setAlpha(frame.locked() ? .5f : 1f);
        }
        last = frame;
        if (indicator.getVisibility() == VISIBLE) {
            String label = frame.indicatorLabel();
            if (!label.equals(indicator.getContentDescription()))
                indicator.setContentDescription(label);
            indicator.invalidate();
        }
    }

    private final class Indicator extends View {
        final Paint pen = new Paint();

        Indicator(Context c) {
            super(c);
        }

        private void rect(Canvas c, float x, float y, float r, float b, int color) {
            pen.setColor(color);
            c.drawRect(x * getWidth(), y * getHeight(), r * getWidth(), b * getHeight(), pen);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (last == null) return;
            if (last.kind() == Challenge.Kind.RHYTHM) {
                rect(c, 0, 0, 1, 1, 0xff1a293b);
                rect(c, 0, Challenge.HIT_TOP, 1, Challenge.HIT_BOTTOM, 0xff197d69);
                rect(c, .497f, 0, .503f, 1, 0xff101723);
                float[] ns = last.notes();
                for (int i = 0; i < ns.length; i += 2) {
                    float x = ns[i] * .5f, y = ns[i + 1];
                    rect(c, x + .07f, y - .017f, x + .43f, y + .017f, 0xffffe2a3);
                }
            } else {
                rect(c, 0, .1f, 1, .29f, 0xff34465b);
                rect(c, 0, .1f, last.value() / 100, .29f, 0xff83e4cc);
                if (last.kind() == Challenge.Kind.TIMING) {
                    rect(c, 0, .48f, .4f, .84f, 0xff98414a);
                    rect(c, .4f, .48f, .6f, .84f, 0xff455366);
                    rect(c, .6f, .48f, 1, .84f, 0xff18755b);
                    float x = last.aim() / 100;
                    rect(c, x - .007f, .4f, x + .007f, .9f, 0xffffffff);
                }
            }
        }
    }
}

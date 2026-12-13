package com.hemanager.mobile;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.OverScroller;

import androidx.recyclerview.widget.RecyclerView;

/** RecyclerView handles scrolling at 1x. Once zoomed, this parent maps view pixels
 * to document pixels. A touch stream is never handed back halfway through. */
public class WebtoonZoomLayout extends FrameLayout {
    private static final float MAX_SCALE = 6f;
    private static final float RESET_THRESHOLD = 1.045f;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestures;
    private final OverScroller horizontal;
    private RecyclerView list;
    private float scale = 1f;
    private float panX, remainderY;
    private float focusX, focusY;
    private boolean ownsTouch, multiTouch, stoppingFling;
    private ValueAnimator animator;
    private Runnable onSingleTap;
    private OnZoomSettledListener settled;

    public interface OnZoomSettledListener { void onZoomSettled(float scale); }

    public WebtoonZoomLayout(Context context) {
        super(context);
        horizontal = new OverScroller(context);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                cancelAnimation();
                focusX = d.getFocusX();
                focusY = d.getFocusY();
                return true;
            }

            @Override public boolean onScale(ScaleGestureDetector d) {
                float factor = d.getScaleFactor();
                if (Float.isNaN(factor) || Float.isInfinite(factor) || factor <= 0f) return false;
                transform(scale * factor, focusX, focusY, d.getFocusX(), d.getFocusY());
                focusX = d.getFocusX();
                focusY = d.getFocusY();
                return true;
            }

            @Override public void onScaleEnd(ScaleGestureDetector d) {
                if (scale < RESET_THRESHOLD && scale != 1f) animateZoomTo(1f, focusX, focusY);
                else notifySettled();
            }
        });
        scaleDetector.setQuickScaleEnabled(false);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!multiTouch && !stoppingFling && onSingleTap != null) onSingleTap.run();
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) {
                ownsTouch = true;
                animateZoomTo(scale > 1.01f ? 1f : 2.5f, e.getX(), e.getY());
                return true;
            }

            @Override public boolean onScroll(MotionEvent down, MotionEvent e, float dx, float dy) {
                if (!ownsTouch || animator != null) return false;
                pan(dx, dy);
                return true;
            }

            @Override public boolean onFling(MotionEvent down, MotionEvent up, float vx, float vy) {
                if (!ownsTouch || animator != null || multiTouch) return false;
                horizontal.fling(Math.round(panX), 0, Math.round(vx), 0,
                        Math.round(getWidth() * (1f - scale)), 0, 0, 0);
                postInvalidateOnAnimation();
                list.fling(0, Math.round(-vy / scale));
                return true;
            }
        });
        gestures.setIsLongpressEnabled(false);
    }

    public void setRecyclerView(RecyclerView view) {
        list = view;
        list.setClipToPadding(false);
        list.setPivotX(0f);
        list.setPivotY(0f);
    }
    public void setOnSingleTapListener(Runnable tap) { onSingleTap = tap; }
    public void setOnZoomSettledListener(OnZoomSettledListener listener) { settled = listener; }
    public float getCurrentScale() { return scale; }

    public void resetZoom(boolean animate) {
        stopMotion();
        if (animate && scale > 1f) {
            animateZoomTo(1f, getWidth() / 2f, getHeight() / 2f);
        } else {
            scale = 1f;
            panX = remainderY = 0f;
            applyTransform();
            notifySettled();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            stoppingFling = !horizontal.isFinished() || list.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING;
            stopMotion();
            multiTouch = false;
            ownsTouch = scale > 1f;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN && !multiTouch) {
            // End RecyclerView's velocity tracking and cancel a pending tap. Otherwise
            // lifting one finger can fling the list or toggle the toolbar after a pinch.
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            if (!ownsTouch) super.dispatchTouchEvent(cancel);
            gestures.onTouchEvent(cancel);
            cancel.recycle();
            stopMotion();
            multiTouch = ownsTouch = true;
            requestDisallowInterceptTouchEvent(true);
        }
        scaleDetector.onTouchEvent(event);
        if (!multiTouch) {
            gestures.onTouchEvent(event);
        } else if (action == MotionEvent.ACTION_POINTER_UP && event.getPointerCount() == 2) {
            int remaining = 1 - event.getActionIndex();
            focusX = event.getX(remaining);
            focusY = event.getY(remaining);
        } else if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            if (animator == null) pan(focusX - event.getX(), focusY - event.getY());
            focusX = event.getX();
            focusY = event.getY();
        }
        if (!ownsTouch) return super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }

    private void pan(float dx, float dy) {
        panX -= dx;
        applyPan();
        scrollDocument(dy / scale);
    }

    private void scrollDocument(float delta) {
        // Preserve sub-pixel movement. Rounding each move loses slow drags at 4–6x.
        float exact = delta + remainderY;
        int pixels = Math.round(exact);
        remainderY = exact - pixels;
        if (pixels != 0) list.scrollBy(0, pixels);
    }

    private void transform(float next, float oldX, float oldY, float newX, float newY) {
        float previous = scale;
        scale = Math.max(1f, Math.min(MAX_SCALE, next));
        panX = newX - (oldX - panX) * (scale / previous);
        applyTransform();
        scrollDocument(oldY / previous - newY / scale);
    }

    private void applyPan() {
        panX = Math.max(getWidth() * (1f - scale), Math.min(0f, panX));
        list.setTranslationX(panX);
    }

    private void applyTransform() {
        if (list == null) return;
        list.setScaleX(scale);
        list.setScaleY(scale);
        applyPan();
        int pad = getHeight() - Math.round(getHeight() / scale);
        if (list.getPaddingBottom() != pad) list.setPadding(0, 0, 0, pad);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (oldw > 0) panX *= (float) w / oldw;
        applyTransform();
    }

    @Override public void computeScroll() {
        if (horizontal.computeScrollOffset()) {
            panX = horizontal.getCurrX();
            applyPan();
            postInvalidateOnAnimation();
        }
    }

    private void cancelAnimation() {
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
    }

    public void stopMotion() {
        cancelAnimation();
        horizontal.forceFinished(true);
        if (list != null) list.stopScroll();
    }

    @Override protected void onDetachedFromWindow() {
        stopMotion();
        MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        gestures.onTouchEvent(cancel);
        cancel.recycle();
        super.onDetachedFromWindow();
    }

    private void animateZoomTo(float target, float x, float y) {
        stopMotion();
        animator = ValueAnimator.ofFloat(scale, target);
        animator.setDuration(210L);
        animator.setInterpolator(new DecelerateInterpolator());
        // Same focal-point math as pinch. RecyclerView scroll offsets are estimates
        // for mixed-height pages and cannot serve as absolute coordinates.
        animator.addUpdateListener(a -> transform((float) a.getAnimatedValue(), x, y, x, y));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                animator = null;
                notifySettled();
            }
        });
        animator.start();
    }

    private void notifySettled() {
        if (settled != null) settled.onZoomSettled(scale);
    }
}

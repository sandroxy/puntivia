package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

/** Committed state belongs to the host. A drag previews the lens, never the page or SDK task. */
class InspectorDock extends LinearLayout implements AutoCloseable {
    private final Drawable lens;
    private final int slop;
    private ValueAnimator motion;
    private int selected = -1;
    private boolean dragging, pending;
    private float x, originX, originY;

    InspectorDock(InspectorViews ui) {
        super(ui.context);
        setTag("puntivia.dock");
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        int inset = ui.dp(4);
        setPadding(inset, inset, inset, inset);
        setBackground(InspectorOptics.material(ui, InspectorOptics.Material.GLASS, 32));
        setElevation(ui.dp(5));
        lens = ui.shape(ui.selectedColor, 28, false);
        slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
    }

    void select(int index, boolean hasBackdrop) {
        if (index == selected) return;
        dragging = pending = false;
        selected = index;
        settle(isLaidOut());
    }

    private void settle(boolean animate) {
        stopMotion();
        if (selected < 0 || selected >= getChildCount()) return;
        int left = getChildAt(selected).getLeft();
        if (animate && x != left && (android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            motion = ValueAnimator.ofFloat(x, left);
            motion.addUpdateListener(frame -> { x = (float) frame.getAnimatedValue(); invalidate(); });
            motion.setDuration(220);
            motion.start();
        } else { x = left; invalidate(); }
    }

    private void stopMotion() {
        if (motion != null) { motion.cancel(); motion = null; }
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (changed) { dragging = pending = false; settle(false); }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        View tab = getChildAt(selected);
        if (tab == null) return;
        int left = Math.round(x);
        lens.setBounds(left, tab.getTop(), left + tab.getWidth(), tab.getBottom());
        lens.draw(canvas);
    }

    private int itemAt(float position) {
        for (int i = 0; i < getChildCount(); i++) {
            View item = getChildAt(i);
            if (position >= item.getLeft() && position < item.getRight()) return i;
        }
        return -1;
    }

    final int releaseIndex(MotionEvent event) {
        float y = event.getY();
        return y >= -slop && y <= getHeight() + slop ? itemAt(event.getX()) : -1;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                originX = event.getX();
                originY = event.getY();
                pending = selected >= 0 && itemAt(originX) == selected;
                break;
            case MotionEvent.ACTION_MOVE:
                float dx = Math.abs(originX - event.getX()), dy = Math.abs(originY - event.getY());
                if (dy > slop && dy > dx) pending = false;
                if (pending && dx > slop && dx > dy) {
                    dragging = true;
                    pending = false;
                    stopMotion();
                    preview(event.getX());
                    return true;
                }
                break;
            default: pending = false;
        }
        return false;
    }

    private void preview(float point) {
        View item = getChildAt(selected);
        int min = getPaddingLeft(), max = getWidth() - getPaddingRight() - item.getWidth();
        x = Math.max(min, Math.min(max, item.getLeft() + point - originX));
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility") // The target tab owns both click and accessibility actions.
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!dragging) return super.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) preview(event.getX());
        else {
            dragging = false;
            int index = releaseIndex(event);
            if (event.getActionMasked() == MotionEvent.ACTION_UP && index >= 0 && index != selected
                    && getChildAt(index).isEnabled()) getChildAt(index).performClick();
            settle(true);
        }
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        pending = dragging = false;
        settle(false);
        super.onDetachedFromWindow();
    }

    @Override public void close() {
        stopMotion();
    }
}

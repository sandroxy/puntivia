package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import java.util.function.Consumer;

/** Only the summary handles the sheet gesture. The detail viewport retains native scrolling. */
final class SheetDetents {
    private final InspectorViews ui;
    private final int slop;
    private Consumer<Boolean> content;
    private boolean expanded, dragging;
    private float down;
    private int initial;
    private ValueAnimator animation;

    SheetDetents(InspectorViews ui) {
        this.ui = ui;
        slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
    }

    void bind(boolean restored, Consumer<Boolean> content) {
        this.content = content;
        expanded = restored;
        ui.header.setOnClickListener(v -> settle(!expanded, true));
        ui.header.setOnTouchListener((v, e) -> gesture(e));
        resized();
    }

    void collapse() {
        if (expanded)
            settle(false, false);
    }
    int finalHeight() {
        if (!expanded) return 0;
        int width = ui.floating.getWidth() - ui.floating.getPaddingRight() - ui.floating.getPaddingLeft();
        if (width <= 0) return maxHeight();
        ui.floating.getChildAt(0).measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return ui.readings.readingHeight(Math.min(maxHeight(), ui.floating.getChildAt(0).getMeasuredHeight()));
    }
    private int maxHeight() { return Math.min(ui.mapDetailBudget(), Math.max(ui.dp(52), Math.min(ui.dp(280), (int)(ui.mapPage.getHeight() * .36f)))); }
    void resized() {
        if (content != null && !dragging && animation == null)
            height(finalHeight());
    }
    private void height(int value) {
        android.view.ViewGroup.LayoutParams lp = ui.floating.getLayoutParams();
        if (lp.height != value) {
            lp.height = value;
            ui.floating.setLayoutParams(lp);
        }
        ui.floating.setVisibility(value == 0 ? View.GONE : View.VISIBLE);
        ui.detailDivider.setVisibility(value == 0 ? View.GONE : View.VISIBLE);
    }
    private void stop() {
        if (animation != null) {
            animation.cancel();
            animation = null;
        }
    }
    private void settle(boolean next, boolean animate) {
        stop();
        expanded = next;
        int from = ui.floating.getLayoutParams().height, to = finalHeight();
        content.accept(next || from > 0);
        ui.disclosure(next);
        if (!animate || from == to || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) {
            height(to);
            content.accept(next);
            return;
        }
        animation = ValueAnimator.ofInt(from, to);
        animation.setDuration(240);
        animation.setInterpolator(new PathInterpolator(.2f, .8f, .25f, 1));
        animation.addUpdateListener(a -> {
            int value = (int)a.getAnimatedValue();
            height(value);
            if (value == to)
                content.accept(next);
        });
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animator) { animation = null; }
        });
        animation.start();
    }
    private boolean gesture(MotionEvent e) {
        float y = e.getRawY();
        switch (e.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
            stop();
            down = y;
            initial = ui.floating.getLayoutParams().height;
            dragging = false;
            return true;
        case MotionEvent.ACTION_MOVE:
            if (!dragging && Math.abs(down - y) > slop) {
                dragging = true;
                content.accept(true);
                ui.header.getParent().requestDisallowInterceptTouchEvent(true);
            }
            if (dragging)
                height(Math.max(0, Math.min(maxHeight(), initial + Math.round(down - y))));
            return true;
        case MotionEvent.ACTION_UP:
            if (!dragging) {
                ui.header.performClick();
                return true;
            }
            float dy = down - y;
            float velocity = dy / Math.max(1, e.getEventTime() - e.getDownTime());
            boolean crossed = Math.abs(dy) >= ui.dp(44) ||
                              Math.abs(velocity) >= .45f * ui.context.getResources().getDisplayMetrics().density;
            dragging = false;
            settle(crossed ? dy > 0 : expanded, true);
            return true;
        case MotionEvent.ACTION_CANCEL:
            dragging = false;
            settle(expanded, true);
            return true;
        default:
            return false;
        }
    }
}

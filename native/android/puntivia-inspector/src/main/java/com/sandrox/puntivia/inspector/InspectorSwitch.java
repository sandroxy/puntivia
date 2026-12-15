package com.sandrox.puntivia.inspector;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.Switch;

/** Native switch semantics with a compact track and thumb; no backdrop sampling or glass rendering. */
final class InspectorSwitch extends Switch {
    private final ArgbEvaluator colors = new ArgbEvaluator();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final InspectorViews ui;
    private final int slop;
    private ValueAnimator animator;
    private float progress, startX, startY, startProgress;
    private boolean ready, dragging;

    InspectorSwitch(InspectorViews ui) {
        super(ui.context);
        this.ui = ui; slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        setShowText(false); setText(null); setBackground(null); setButtonDrawable(null);
        setPadding(0, 0, 0, 0); setMinimumWidth(ui.dp(63)); setMinimumHeight(ui.dp(48));
        progress = isChecked() ? 1 : 0; ready = true;
    }

    private float px(float dp) { return dp * getResources().getDisplayMetrics().density; }

    @Override public void onMeasure(int width, int height) {
        setMeasuredDimension(resolveSize(ui.dp(63), width), resolveSize(ui.dp(48), height));
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = ui.dp(63), h = ui.dp(28), left = (getWidth() - w) / 2, top = (getHeight() - h) / 2;
        int off = ui.outline;
        int track = (int) colors.evaluate(progress, off, ui.dark ? 0xffb4c8b9 : 0xff386052);
        paint.setStyle(Paint.Style.FILL); paint.setColor(track); paint.setAlpha(isEnabled() ? 255 : 100);
        canvas.drawRoundRect(left, top, left + w, top + h, h / 2, h / 2, paint);
        float visual = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? 1 - progress : progress;
        float halfWidth = px(isPressed() ? 19.5f : 18.5f), radius = ui.dp(12);
        float x = left + px(20.5f) + ui.dp(22) * visual, y = top + h / 2;
        paint.setColor(ui.dark ? 0x50000000 : 0x1f000000);
        canvas.drawRoundRect(x - halfWidth, y - radius + px(.5f), x + halfWidth, y + radius + px(.5f), radius, radius, paint);
        paint.setColor((int) colors.evaluate(progress, Color.WHITE, ui.dark ? 0xff24352d : 0xfff5f6ef)); paint.setAlpha(isEnabled() ? 255 : 180);
        canvas.drawRoundRect(x - halfWidth, y - radius, x + halfWidth, y + radius, radius, radius, paint);
        if (isFocused()) {
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(ui.dp(1)); paint.setColor(ui.accent);
            canvas.drawRoundRect(left - ui.dp(2), top - ui.dp(2), left + w + ui.dp(2), top + h + ui.dp(2), h / 2, h / 2, paint);
        }
    }

    @Override public void setChecked(boolean checked) {
        super.setChecked(checked);
        // The listener may reject a change and restore the committed value synchronously.
        if (ready) settle();
    }

    private void settle() {
        if (animator != null) animator.cancel();
        float target = isChecked() ? 1 : 0;
        if (!isAttachedToWindow() || !isLaidOut()
                || (android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) {
            progress = target; invalidate(); return;
        }
        animator = ValueAnimator.ofFloat(progress, target);
        animator.setDuration(160); animator.setInterpolator(new PathInterpolator(.2f, 0, .2f, 1));
        animator.addUpdateListener(value -> { progress = (float) value.getAnimatedValue(); invalidate(); });
        animator.start();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || !isClickable()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (animator != null) animator.cancel();
                startX = event.getX(); startY = event.getY(); startProgress = progress; dragging = false;
                setPressed(true); return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - startX;
                if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(event.getY() - startY)) {
                    dragging = true; getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (dragging) {
                    if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) dx = -dx;
                    progress = Math.max(0, Math.min(1, startProgress + dx / ui.dp(22))); invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                setPressed(false); getParent().requestDisallowInterceptTouchEvent(false);
                if (dragging) setChecked(progress >= .5f); else performClick();
                dragging = false; return true;
            case MotionEvent.ACTION_CANCEL:
                setPressed(false); getParent().requestDisallowInterceptTouchEvent(false);
                dragging = false; settle(); return true;
            default: return true;
        }
    }

    @Override public boolean performClick() { return super.performClick(); }

    @Override public void jumpDrawablesToCurrentState() {
        super.jumpDrawablesToCurrentState();
        if (ready) { if (animator != null) animator.cancel(); progress = isChecked() ? 1 : 0; invalidate(); }
    }

    @Override protected void onDetachedFromWindow() {
        if (animator != null) animator.cancel();
        progress = isChecked() ? 1 : 0; super.onDetachedFromWindow();
    }
}

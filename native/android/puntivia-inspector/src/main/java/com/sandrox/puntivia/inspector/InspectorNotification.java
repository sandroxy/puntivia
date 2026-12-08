package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One native, touch-through result notice. Repeated actions replace it rather than queueing cards. */
final class InspectorNotification {
    enum Kind { SUCCESS, INFO, ERROR }
    private final InspectorViews ui;
    private final FrameLayout container;
    private final LinearLayout card;
    private final TextView message;
    private final ImageView icon;
    private View anchor;
    private final Runnable hide = this::hide;
    private final View.OnLayoutChangeListener layout = (v, l, t, r, b, ol, ot, or, ob) -> position();

    InspectorNotification(InspectorViews ui) {
        this(ui, ui.root);
    }
    InspectorNotification(InspectorViews ui, FrameLayout container) {
        this.ui = ui;
        this.container = container;
        card = ui.row(); card.setTag("puntivia.notification");
        card.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
        card.setElevation(ui.dp(8));
        card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (Build.VERSION.SDK_INT >= 28) {
            card.setOutlineAmbientShadowColor(0xff000000); card.setOutlineSpotShadowColor(0xff000000);
        }
        icon = new ImageView(ui.context); icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(icon, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));
        message = ui.text(13, ui.ink, false); message.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        text.leftMargin = ui.dp(10); card.addView(message, text);
    }
    void show(View anchor, Kind kind, String text) {
        card.removeCallbacks(hide); card.animate().cancel();
        this.anchor = anchor;
        int fill, border, ink, image;
        switch (kind) {
            case SUCCESS:
                fill = ui.dark ? 0xff263c31 : 0xffeef7f2; border = ui.dark ? 0xff456351 : 0xffcfe1d9;
                ink = ui.success; image = R.drawable.pv_notice_success; break;
            case ERROR:
                fill = ui.dark ? 0xff442e31 : 0xfffbeef0; border = ui.dark ? 0xff725055 : 0xffe7d1d8;
                ink = ui.bad; image = R.drawable.pv_notice_error; break;
            default:
                fill = ui.dark ? 0xff263540 : 0xffeff4f9; border = ui.dark ? 0xff465e72 : 0xffd1dfeb;
                ink = ui.dark ? 0xffa9cae5 : 0xff496b8a; image = R.drawable.pv_notice_info;
        }
        GradientDrawable background = ui.shape(fill, 10, false); background.setStroke(Math.max(1, ui.dp(1)), border);
        card.setBackground(background); icon.setImageResource(image); icon.setColorFilter(ink); message.setText(text);
        card.setContentDescription(text);
        boolean entering = card.getParent() == null;
        if (entering) {
            container.addView(card,
                new FrameLayout.LayoutParams(ui.dp(320), ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            container.addOnLayoutChangeListener(layout);
        }
        position(); card.bringToFront();
        if (entering && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            card.setAlpha(0); card.setTranslationY(-ui.dp(22)); card.setScaleX(0.982f); card.setScaleY(0.91f);
            card.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setDuration(420)
                .setInterpolator(new OvershootInterpolator(0.65f)).withEndAction(null).start();
        } else { card.setAlpha(1); card.setTranslationY(0); card.setScaleX(1); card.setScaleY(1); }
        card.announceForAccessibility(text);
        int duration = text.length() > 40 ? 3000 : 2000;
        AccessibilityManager accessibility = (AccessibilityManager) ui.context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE);
        if (accessibility != null) {
            if (Build.VERSION.SDK_INT >= 29) duration = accessibility.getRecommendedTimeoutMillis(duration, AccessibilityManager.FLAG_CONTENT_TEXT);
            else if (accessibility.isTouchExplorationEnabled()) duration = Math.max(duration, 5000);
        }
        card.postDelayed(hide, duration);
    }
    private void position() {
        if (anchor == null || card.getParent() == null) return;
        int[] parent = new int[2], header = new int[2];
        container.getLocationOnScreen(parent);
        anchor.getLocationOnScreen(header);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int width = Math.min(ui.dp(320), Math.max(1, container.getWidth() - ui.dp(32)));
        int top = header[1] - parent[1] + anchor.getHeight() + ui.dp(8);
        if (params.width != width || params.topMargin != top) { params.width = width; params.topMargin = top; card.setLayoutParams(params); }
    }
    private void hide() {
        if (!(Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) { dismiss(); return; }
        card.animate().alpha(0).translationY(-ui.dp(14)).scaleX(0.975f).scaleY(0.975f)
            .setDuration(180).setInterpolator(new AccelerateInterpolator()).withEndAction(this::dismiss).start();
    }
    void dismiss() {
        card.removeCallbacks(hide); card.animate().cancel();
        container.removeOnLayoutChangeListener(layout);
        container.removeView(card);
        anchor = null;
    }
}

package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;

/** Shared action states keep the accent unchanged and clip feedback to the visible outline. */
final class InspectorActionButton extends Button {
    InspectorActionButton(InspectorViews ui) {
        super(ui.context);
        setAllCaps(false); setTextSize(15); setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setLetterSpacing(0); setGravity(Gravity.CENTER); setMinWidth(0); setMinimumWidth(0);
        setMinHeight(ui.dp(48)); setMinimumHeight(ui.dp(48));
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        setStateListAnimator(null); setElevation(0);
        style(this, ui, true, false, 10);
    }

    static void style(View control, InspectorViews ui, boolean primary, boolean destructive, int radius) {
        int color = destructive ? 0xffa6382c : ui.accent;
        int foreground = primary ? InspectorPalette.foreground(color) : color;
        ColorStateList ink = new ColorStateList(new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                new int[] {ui.muted, foreground});
        if (control instanceof TextView) ((TextView) control).setTextColor(ink);
        if (control instanceof ImageView) {
            ((ImageView) control).clearColorFilter();
            ((ImageView) control).setImageTintList(ink);
        }
        android.graphics.drawable.GradientDrawable fill = ui.shape(primary ? color : ui.tint, radius, false);
        fill.setColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{ui.wash, primary ? color : ui.tint}));
        fill.setStroke(Math.max(1, ui.dp(1) / 2), new ColorStateList(new int[][]{
                new int[]{android.R.attr.state_enabled, android.R.attr.state_focused}, new int[]{}},
                new int[]{foreground, primary ? Color.TRANSPARENT : ui.outline}));
        control.setBackgroundTintList(null);
        control.setBackground(fill);
        control.setForeground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x28ffffff : 0x14000000),
                null, ui.shape(Color.WHITE, radius, false)));
        control.setClipToOutline(true);
        if (!(control instanceof InspectorActionButton)) {
            StateListAnimator states = new StateListAnimator();
            states.addState(new int[]{android.R.attr.state_enabled, android.R.attr.state_pressed}, scale(control, .98f));
            states.addState(new int[]{}, scale(control, 1f));
            control.setStateListAnimator(states);
        }
    }

    private static AnimatorSet scale(View control, float value) {
        AnimatorSet animation = new AnimatorSet();
        animation.playTogether(ObjectAnimator.ofFloat(control, View.SCALE_X, value), ObjectAnimator.ofFloat(control, View.SCALE_Y, value));
        animation.setDuration(140); animation.setInterpolator(new DecelerateInterpolator());
        return animation;
    }

    static void dialog(android.app.AlertDialog dialog, InspectorViews ui, boolean destructive) {
        for (int which : new int[]{android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(which);
            if (button == null) continue;
            button.setAllCaps(false); button.setMinimumHeight(ui.dp(44));
            style(button, ui, which == android.app.AlertDialog.BUTTON_POSITIVE,
                    destructive && which == android.app.AlertDialog.BUTTON_POSITIVE, 10);
            if (button.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                android.view.ViewGroup.MarginLayoutParams bounds = (android.view.ViewGroup.MarginLayoutParams) button.getLayoutParams();
                bounds.setMarginStart(ui.dp(8)); button.setLayoutParams(bounds);
            }
        }
    }

    static android.app.AlertDialog show(android.app.AlertDialog.Builder builder, InspectorViews ui, boolean destructive) {
        android.app.AlertDialog dialog = builder.show(); dialog(dialog, ui, destructive); return dialog;
    }

    @Override public void setPressed(boolean pressed) {
        boolean changed = pressed != isPressed();
        super.setPressed(pressed);
        if (!changed) return;
        animate().cancel();
        float scale = pressed && isEnabled() ? .98f : 1f;
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            setScaleX(scale); setScaleY(scale);
        } else {
            animate().scaleX(scale).scaleY(scale).setDuration(140).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

}

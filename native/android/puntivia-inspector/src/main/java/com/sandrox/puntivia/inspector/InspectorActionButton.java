package com.sandrox.puntivia.inspector;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;

/** Shared action states keep the accent unchanged and clip feedback to the visible outline. */
final class InspectorActionButton extends Button {
    enum Elevation {
        RAISED(3, 1), NAVIGATION(1, 0);
        final int restingDp, pressedDp;
        Elevation(int restingDp, int pressedDp) { this.restingDp = restingDp; this.pressedDp = pressedDp; }
    }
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
        style(control, ui, primary, destructive, radius, Elevation.RAISED);
    }
    static void style(View control, InspectorViews ui, boolean primary, boolean destructive, int radius, Elevation elevation) {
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
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            control.setOutlineAmbientShadowColor(Color.BLACK);
            control.setOutlineSpotShadowColor(Color.BLACK);
        }
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{-android.R.attr.state_enabled}, feedback(control, 1f, 0));
        states.addState(new int[]{android.R.attr.state_enabled, android.R.attr.state_pressed}, feedback(control, .98f, ui.dp(elevation.pressedDp)));
        states.addState(new int[]{}, feedback(control, 1f, ui.dp(elevation.restingDp)));
        control.setStateListAnimator(states);
    }

    private static AnimatorSet feedback(View control, float scale, float elevation) {
        AnimatorSet animation = new AnimatorSet();
        animation.playTogether(ObjectAnimator.ofFloat(control, View.SCALE_X, scale),
                ObjectAnimator.ofFloat(control, View.SCALE_Y, scale), ObjectAnimator.ofFloat(control, "elevation", elevation));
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

}

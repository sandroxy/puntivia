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
        RAISED(3, 1), NAVIGATION(1, 0), EMBEDDED(0, 0), ON_FACE(1, 0);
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
    static void leadingIcon(TextView button, InspectorViews ui, int icon, int size, int gap) {
        android.graphics.drawable.Drawable drawing = ui.context.getDrawable(icon).mutate();
        drawing.setTintList(button.getTextColors()); drawing.setBounds(0, 0, ui.dp(size), ui.dp(size));
        button.setCompoundDrawablesRelative(drawing, null, null, null); button.setCompoundDrawablePadding(ui.dp(gap));
        // Resource-labelled actions center the icon and label together, including wrapped labels.
        button.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            android.text.Layout text = button.getLayout();
            if (text == null) return;
            float textWidth = 0;
            for (int line = 0; line < text.getLineCount(); line++) textWidth = Math.max(textWidth, text.getLineWidth(line));
            int offset = Math.max(0, Math.round((button.getWidth() - button.getPaddingLeft() - button.getPaddingRight()
                    - drawing.getBounds().width() - button.getCompoundDrawablePadding() - textWidth) / 2));
            if (button.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) offset = -offset;
            drawing.setBounds(offset, 0, offset + ui.dp(size), ui.dp(size));
        });
    }
    static void cardIcon(ImageView control, InspectorViews ui) {
        style(control, ui, false, false, 12, Elevation.EMBEDDED);
        control.setBackgroundColor(Color.TRANSPARENT);
        control.setForeground(new RippleDrawable(ColorStateList.valueOf(ui.dark ? 0x28ffffff : 0x14000000),
                null, ui.shape(Color.WHITE, 24, false)));
        control.setClipToOutline(false);
        control.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
    }
    static void style(View control, InspectorViews ui, boolean primary, boolean destructive, int radius, Elevation elevation) {
        int color = destructive ? ui.bad : ui.accent;
        int foreground = primary ? InspectorPalette.foreground(color) : destructive ? ui.bad : ui.ink;
        ColorStateList ink = new ColorStateList(new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                new int[] {ui.disabledInk, foreground});
        if (control instanceof TextView) {
            ((TextView) control).setTextColor(ink);
            ((TextView) control).setCompoundDrawableTintList(ink);
            ((TextView) control).setFontFeatureSettings("tnum");
        }
        if (control instanceof ImageView) {
            ((ImageView) control).clearColorFilter();
            ((ImageView) control).setImageTintList(ink);
        }
        boolean onFace = elevation == Elevation.ON_FACE;
        int backing = primary ? color : destructive ? ui.destructiveFill : onFace ? ui.onFaceFill : ui.secondaryFill;
        int pressed = primary || destructive ? backing : ui.dark ? 0xff526c6e : 0xffacc6bf;
        android.graphics.drawable.GradientDrawable fill = ui.shape(backing, radius, false);
        fill.setColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_pressed}, new int[]{}}, new int[]{ui.disabledFill, pressed, backing}));
        fill.setStroke(ui.dp(2), new ColorStateList(new int[][]{
                new int[]{android.R.attr.state_enabled, android.R.attr.state_focused}, new int[]{}},
                new int[]{ui.accent, Color.TRANSPARENT}));
        control.setBackgroundTintList(null);
        control.setBackground(fill);
        control.setForeground(new RippleDrawable(ColorStateList.valueOf(primary || ui.dark ? 0x28ffffff : 0x14000000),
                null, ui.shape(Color.WHITE, radius, false)));
        depth(control, ui, primary, elevation);
    }

    /** The pair provides the travelling light. Do not flash a second ripple over its rotating glyph. */
    static void exchangeKey(ImageView control, InspectorViews ui) {
        int[][] enabled = {{-android.R.attr.state_enabled}, {}};
        control.clearColorFilter();
        control.setImageTintList(new ColorStateList(enabled, new int[]{ui.disabledInk, ui.ink}));
        android.graphics.drawable.GradientDrawable face = ui.shape(ui.onFaceFill, 24, false);
        face.setColor(new ColorStateList(enabled, new int[]{ui.disabledFill, ui.onFaceFill}));
        face.setStroke(Math.max(1, ui.dp(1)), new ColorStateList(
                new int[][]{{android.R.attr.state_enabled, android.R.attr.state_focused}, {}},
                new int[]{ui.accent, (ui.ink & 0xffffff) | 0x21000000}));
        control.setBackground(face);
        depth(control, ui, false, Elevation.ON_FACE);
    }

    private static void depth(View control, InspectorViews ui, boolean primary, Elevation elevation) {
        control.setClipToOutline(true);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            control.setOutlineAmbientShadowColor(Color.BLACK);
            control.setOutlineSpotShadowColor(Color.BLACK);
        }
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{-android.R.attr.state_enabled}, feedback(control, 1f, 0));
        states.addState(new int[]{android.R.attr.state_enabled, android.R.attr.state_pressed}, feedback(control, .965f, primary ? ui.dp(elevation.pressedDp) : 0));
        states.addState(new int[]{}, feedback(control, 1f, primary || elevation == Elevation.ON_FACE ? ui.dp(elevation.restingDp) : 0));
        control.setStateListAnimator(states);
    }

    private static AnimatorSet feedback(View control, float scale, float elevation) {
        AnimatorSet animation = new AnimatorSet();
        animation.playTogether(ObjectAnimator.ofFloat(control, View.SCALE_X, scale),
                ObjectAnimator.ofFloat(control, View.SCALE_Y, scale), ObjectAnimator.ofFloat(control, "elevation", elevation));
        animation.setDuration(100); animation.setInterpolator(new DecelerateInterpolator());
        return animation;
    }

    static void dialog(Button button, InspectorViews ui, boolean primary, boolean destructive) {
        style(button, ui, primary, destructive, 10, Elevation.EMBEDDED);
        button.setAllCaps(false); button.setTextSize(16); button.setLetterSpacing(0);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinWidth(0); button.setMinimumWidth(0);
        button.setMinHeight(ui.dp(48)); button.setMinimumHeight(ui.dp(48));
        button.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12));
    }

}

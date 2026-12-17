package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.Objects;

/** A screen-space bearing scale. The provider's device point and accuracy layer remain geographic. */
final class InspectorReticle extends FrameLayout {
    private final InspectorViews ui;
    private final int half;
    private final ImageView face, scale, beam;
    private final InspectorBearingFace.Pulse pulse;
    private final TextView north;
    private final HotMarks marks;
    private final ValueAnimator arrival = ValueAnimator.ofFloat(0, 1);
    private Double target;
    private double shown;
    private float northAngle = Float.NaN;
    private long last;
    private final Runnable step = this::advance;

    InspectorReticle(InspectorViews ui) {
        super(ui.context);
        this.ui = ui;
        half = ui.dp(InspectorBearingFace.HALF);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setVisibility(INVISIBLE);
        face = plate();
        pulse = new InspectorBearingFace.Pulse(ui);
        addView(pulse, diameter(), diameter());
        scale = plate();
        beam = plate();
        beam.setVisibility(INVISIBLE);
        marks = new HotMarks(ui);
        marks.setVisibility(INVISIBLE);
        addView(marks, diameter(), diameter());
        north = new TextView(ui.context);
        north.setTypeface(Typeface.create("monospace", Typeface.BOLD));
        north.setText("N");
        north.setTextColor(ui.dark ? 0xffc2ebff : 0xff0d4a66);
        north.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 10);
        north.setIncludeFontPadding(false);
        north.setGravity(android.view.Gravity.CENTER);
        addView(north, new LayoutParams(ui.dp(16), ui.dp(16), android.view.Gravity.CENTER));
        arrival.setDuration(660);
        arrival.setInterpolator(new LinearInterpolator());
        android.view.animation.PathInterpolator easeOut = new android.view.animation.PathInterpolator(0, 0, .58f, 1);
        arrival.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            float from = 10.5f;
            float radius = from + (InspectorBearingFace.INNER - from) * easeOut.getInterpolation(f);
            float gain = f < .17f ? .92f * f / .17f
                    : f < .53f ? .92f - .28f * (f-.17f)/.36f : .64f*(1-f)/.47f;
            pulse.update(radius, gain);
        });
    }
    private ImageView plate() {
        ImageView plane = new ImageView(getContext());
        plane.setScaleType(ImageView.ScaleType.FIT_XY);
        addView(plane, diameter(), diameter());
        return plane;
    }
    private void prepare() {
        if (face.getDrawable() != null) return;
        InspectorBearingFace art = new InspectorBearingFace(ui);
        face.setImageBitmap(art.frame());
        scale.setImageBitmap(art.scale());
        beam.setImageBitmap(art.beam());
    }
    int diameter() { return 2 * half; }

    void hideScale() {
        if (getVisibility() == INVISIBLE) return;
        setVisibility(INVISIBLE);
        arrival.cancel();
        pulse.update(0, 0);
        setHeading(null);
    }
    @Override protected void onDetachedFromWindow() {
        hideScale();
        super.onDetachedFromWindow();
    }
    void place(Point point, int width, int top, int bottom, float degrees) {
        if (point == null || !Float.isFinite(degrees) || point.x < half || point.x > width-half
                || point.y < top+half || point.y > bottom-half) {
            hideScale();
            return;
        }
        if (getVisibility() != VISIBLE) {
            prepare();
            setVisibility(VISIBLE);
        }
        setX(point.x-half);
        setY(point.y-half);
        if (degrees == northAngle) return;
        double radians = Math.toRadians(degrees);
        float r = 67f * half / InspectorBearingFace.HALF;
        north.setTranslationX((float)(Math.sin(radians)*r));
        north.setTranslationY((float)(-Math.cos(radians)*r));
        northAngle = degrees;
        scale.setRotation(degrees);
        marks.setRotation(degrees);
        if (target != null) beam.setRotation(degrees + (float)shown);
    }
    private boolean motionEnabled() {
        return Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled()
                : Settings.Global.getFloat(getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0;
    }
    void signalFix() {
        if (getVisibility() == VISIBLE && motionEnabled()) arrival.start();
    }
    // Smooth the visual heading only, following the short arc across true north.
    void setHeading(Double value) {
        if (Objects.equals(target,value)) return;
        boolean acquired = target == null;
        target = value;
        if (value == null) {
            stopClock();
            beam.setVisibility(INVISIBLE);
            marks.setVisibility(INVISIBLE);
        } else if (acquired || !motionEnabled() || !isAttachedToWindow()) {
            stopClock();
            beam.setVisibility(VISIBLE);
            marks.setVisibility(VISIBLE);
            show(value);
        } else if (last == 0) {
            last = SystemClock.uptimeMillis();
            postOnAnimation(step);
        }
    }
    private void stopClock() {
        removeCallbacks(step);
        last = 0;
    }
    private void advance() {
        if (target == null || !isShown()) { stopClock(); return; }
        long now = SystemClock.uptimeMillis();
        show(nextHeading(shown, target, (now - last) / 1000.0));
        last = now;
        if (shown == target) stopClock();
        else postOnAnimation(step);
    }
    // Keep the angle continuous across north until the beam settles on the sensor reading.
    static double nextHeading(double shown, double target, double elapsedSeconds) {
        double gap = Math.IEEEremainder(target - shown, 360);
        if (Math.abs(gap) < .12) return target;
        return shown + gap * (1 - Math.exp(-elapsedSeconds / .055));
    }
    private void show(double degrees) {
        shown = degrees;
        beam.setRotation(northAngle + (float)degrees);
        marks.direction = (float)degrees;
        marks.invalidate();
    }

    /** Only the few graduations within the beam change between sensor updates. */
    private static final class HotMarks extends View {
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        float direction;
        HotMarks(InspectorViews ui) {
            super(ui.context);
            pen.setColor(ui.dark ? 0xffffd699 : 0xffb54a0d);
            pen.setStrokeWidth(1.7f);
            pen.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override protected void onDraw(Canvas c) {
            float unit = getWidth() / (2f * InspectorBearingFace.HALF);
            c.translate(getWidth()/2f,getHeight()/2f);
            c.scale(unit,unit);
            int closest = Math.round(direction/10);
            c.rotate((closest-2)*10);
            for (int tick = closest-2;tick <= closest+2;tick++) {
                float d = Math.abs(tick*10 - direction)/23;
                if (tick%36 != 0 && d < 1) {
                    pen.setAlpha(Math.round((1-d*d)*255));
                    c.drawLine(0,-63,0,tick%9==0 ? -72.5f : tick%3==0 ? -70.5f : -67,pen);
                }
                c.rotate(10);
            }
        }
    }
}

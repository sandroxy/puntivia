package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.RotateDrawable;
import android.os.Build;
import android.widget.ImageView;
import android.provider.Settings;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** A travelling front on the actual vector face. No capture of the map, labels or underlying page. */
final class InspectorExchange implements View.OnAttachStateChangeListener {
    private static final int DURATION_MS = 855;
    private static final float TURN_SECONDS = .32f;
    private static final float REACH_DP = 460f;
    private final View panel, swap;
    private final boolean dark;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final int[] reflection = new int[64];
    private final RotateDrawable arrow = new RotateDrawable();
    private final Path contour = new Path();
    private Rim rim;
    private final ValueAnimator ripple = ValueAnimator.ofFloat(0, 1);
    private float time = -1, initialTurn;

    InspectorExchange(InspectorViews ui, View panel, ImageView swap) {
        this.panel = panel;
        this.swap = swap;
        // Rotate only the glyph. The button's hit area stays fixed for a second tap.
        arrow.setDrawable(swap.getDrawable().mutate());
        arrow.setFromDegrees(0);
        arrow.setToDegrees(180);
        swap.setImageDrawable(arrow);
        density = panel.getResources().getDisplayMetrics().density;
        dark = ui.dark;
        panel.setBackground(InspectorOptics.material(ui, InspectorOptics.Material.FACE, 20, this));
        panel.addOnAttachStateChangeListener(this);
        ripple.setDuration(DURATION_MS);
        ripple.setInterpolator(new LinearInterpolator());
        ripple.addUpdateListener(a -> update(a.getAnimatedFraction()));
    }

    void start() {
        boolean enabled = Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled() :
                Settings.Global.getFloat(panel.getContext().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1) != 0;
        float interrupted = arrow.getLevel() / 10000f;
        stop();
        if (!enabled || !panel.isShown() || panel.getWidth() == 0) return;
        initialTurn = interrupted;
        ripple.start();
    }

    private void update(float fraction) {
        time = fraction * DURATION_MS / 1000f;
        float spin = Math.min(1, time / TURN_SECONDS);
        float eased = spin * spin * (3 - 2 * spin);
        arrow.setLevel(spin < 1 ? Math.round(10000 * (initialTurn + (1 - initialTurn) * eased)) : 0);
        if (fraction >= 1) reset();
        else panel.invalidate();
    }

    // The highlight and rim start 125 ms into the turn and travel together at 1020 dp/s.
    private float age(float distance) {
        return time - .125f - distance / 1020;
    }

    private static float smooth(float value) {
        float t = Math.max(0, Math.min(1, value));
        return t * t * (3 - 2 * t);
    }

    private void updateReflection() {
        float fade = smooth((DURATION_MS - time * 1000) / 90);
        int tint = dark ? 0xfff7e6 : 0xffffff;
        for (int j = 0; j < reflection.length; j++) {
            float fraction = j / (reflection.length - 1f);
            float elapsed = age(fraction * REACH_DP);
            float crest = smooth(elapsed / .118f) * smooth((.345f - elapsed) / .252f);
            float alpha = crest * (1 - smooth(fraction) * .45f) * fade * (dark ? .20f : .83f);
            reflection[j] = tint | (Math.round(255 * alpha) << 24);
        }
    }

    boolean active() { return time >= 0; }

    // The undeformed perimeter and the distance to the key only change on layout.
    private static final class Rim {
        final RectF bounds;
        final float centerX, centerY;
        final float[] x, y, radius;
        Rim(RectF bounds, float corner, float cx, float cy, float scale) {
            this.bounds = new RectF(bounds);
            centerX = cx;
            centerY = cy;
            Path outline = new Path();
            outline.addRoundRect(bounds, corner, corner, Path.Direction.CW);
            PathMeasure measure = new PathMeasure(outline, true);
            float length = measure.getLength();
            int count = Math.max(1, (int)Math.ceil(length / (3.2f * scale)));
            x = new float[count]; y = new float[count]; radius = new float[count];
            float[] xy = new float[2];
            for (int k = 0; k < count; k++) {
                measure.getPosTan(k * length / count, xy, null);
                x[k] = xy[0] - cx; y[k] = xy[1] - cy;
                radius[k] = (float)Math.hypot(x[k], y[k]) / scale;
            }
        }
    }

    void draw(Canvas canvas, RectF bounds, float corner, Shader base, Shader light, Shader edge) {
        // Deform one closed boundary for all coats, including the hairline rim.
        // The same key sits at the trailing edge in portrait and between the inputs in landscape.
        float tx = (swap.getLeft() + swap.getRight()) * .5f;
        float ty = (swap.getTop() + swap.getBottom()) * .5f;
        float scale = Math.max(density, bounds.width() / 400f);
        if (rim == null || !rim.bounds.equals(bounds) || rim.centerX != tx || rim.centerY != ty)
            rim = new Rim(bounds, corner, tx, ty, scale);
        contour.rewind();
        for (int k = 0; k < rim.radius.length; k++) {
            float r = rim.radius[k];
            float local = age(r);
            double flex = local <= 0 ? 0 : 10.5 * Math.sin(17 * local) * Math.exp(-9 * local);
            float shift = 1 - (float)flex / Math.max(1, r);
            float u = tx + rim.x[k] * shift, v = ty + rim.y[k] * shift;
            if (k == 0) contour.moveTo(u, v); else contour.lineTo(u, v);
        }
        contour.close();
        updateReflection();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(base); canvas.drawPath(contour, paint);
        paint.setShader(light); canvas.drawPath(contour, paint);
        paint.setShader(new RadialGradient(tx, ty, REACH_DP * scale, reflection, null, Shader.TileMode.CLAMP));
        canvas.drawPath(contour, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, density * .8f));
        paint.setShader(edge); canvas.drawPath(contour, paint);
    }

    private void reset() {
        time = -1;
        paint.setShader(null);
        arrow.setLevel(0);
        panel.invalidate();
    }
    private void stop() {
        if (active()) { ripple.cancel(); reset(); }
    }
    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { stop(); rim = null; }
}

package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.sandrox.puntivia.inspector.InspectorTrackSpeeds.Mode;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Time controls horizontal placement. Only measured samples determine speed and vertical scale. */
final class InspectorTrackSpeedPlot {
    private static final float DOT_RADIUS = 4.9f;
    private final InspectorTrack track;
    private final InspectorTrackSpeeds data;
    private final InspectorViews u;
    private final View view;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final LinearGradient shade;
    private final ValueAnimator tween = ValueAnimator.ofFloat(0,1);
    private final long duration;
    private int[] raw, edges;
    private Mode mode;
    private int point, edge;
    private float origin, phase, span, floor;

    InspectorTrackSpeedPlot(InspectorTrack track,InspectorViews u,View view) {
        this.track = track;
        data = track.profile.speeds;
        this.u = u;
        this.view = view;
        duration = track.playback.durationMs;
        paint.setStrokeCap(Paint.Cap.ROUND);
        shade = new LinearGradient(0,0,0,1,ink(u,Mode.BETWEEN),0x00abf3da,Shader.TileMode.CLAMP);
        tween.setInterpolator(new LinearInterpolator());
        tween.setDuration(360);
        tween.addUpdateListener(animation -> {
            float t = animation.getAnimatedFraction();
            phase = origin+(target()-origin)*t*t*(3-2*t);
            view.invalidate();
        });
    }

    static int ink(InspectorViews u,Mode mode) {
        return mode == Mode.REPORTED ? (u.dark ? 0xff89e7fa : 0xff006978) : (u.dark ? 0xffabf3da : 0xff086451);
    }
    private static int alpha(int rgb,float opacity) { return (rgb & 0xffffff) | (Math.round(255*opacity)<<24); }
    Mode mode() { return mode; }
    private float target() { return mode == Mode.BETWEEN ? 1 : 0; }
    int[] columns(int width) {
        if (raw == null || raw.length != width+1) {
            raw = data.reported.columns(width,duration,k -> track.stops.get(k).progressMs);
            edges = data.between.columns(width,duration,k -> track.profile.all.pairs.get(k).progressMs);
        }
        return mode == Mode.REPORTED ? raw : edges;
    }

    void display(InspectorTrackProfile.Focus focus) {
        Mode previous = mode;
        mode = focus.metric == InspectorTrackProfile.Metric.SPEED ? focus.speed : null;
        if (mode == null) { stop(); return; }
        int index = focus.intervalIndex();
        boolean animate = previous != null && previous != mode && point == focus.point() && edge == index;
        point = focus.point();
        edge = index;
        if (!animate || !view.isAttachedToWindow() || Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
            stop();
            return;
        }
        tween.cancel();
        origin = phase;
        tween.start();
    }

    void stop() {
        tween.cancel();
        phase = target();
    }

    private float x(int k) { return 8+span*track.stops.get(k).progressMs/duration; }
    private float level(double value) { return floor-(data.ceiling > 0 ? (floor-9)*(float)(value/data.ceiling) : 0); }
    private void line(Canvas c,float x,float y,float end,float bottom,float width,int color) {
        paint.setColor(color);
        paint.setStrokeWidth(width);
        c.drawLine(x,y,end,bottom,paint);
    }
    private void dot(Canvas c,float x,float y,float radius,int color) {
        paint.setColor(color);
        c.drawCircle(x,y,radius,paint);
    }
    private void hollow(Canvas c,float x,float radius,float opacity) {
        paint.setStrokeWidth(1.1f);
        paint.setStyle(Paint.Style.STROKE);
        dot(c,x,floor,radius,alpha(u.sub,opacity));
        paint.setStyle(Paint.Style.FILL);
    }

    private String caption(float height) {
        Double peak = data.get(mode).maximum();
        if (peak == null) return u.s(mode == Mode.REPORTED ? pv_track_speed_no_report : pv_track_speed_no_edges);
        if (peak == 0) return u.s(pv_track_speed_zero_only);
        // A large peak in the other series can compress every reading into the zero marker.
        if (peak/data.ceiling*height >= DOT_RADIUS) return null;
        return u.s(pv_track_speed_shared_scale)+"  0 – "+InspectorTrackSpeeds.format(data.ceiling);
    }

    void draw(Canvas c,float span,float base,float d,float touch) {
        if (raw == null || edge < 0) return;
        this.span = span;
        floor = base-5;
        c.save();
        c.scale(d,d);
        int blue = ink(u,Mode.REPORTED), green = ink(u,Mode.BETWEEN), color = ink(u,mode);
        Double measured = data.reported.values[point], estimate = data.between.values[edge];
        boolean both = measured != null && estimate != null;
        if (phase < 1) {
            float radius = track.measured*5 > span ? 1.05f : 1.85f;
            for (int k : raw) {
                if (k < 0 || k == point && (both || mode == Mode.REPORTED)) continue;
                float a = x(k);
                Double value = data.reported.values[k];
                if (value == null) { hollow(c,a,radius,.82f*(1-phase)); continue; }
                float y = level(value);
                dot(c,a,y,1.85f*radius,alpha(blue,.12f*(1-phase)));
                dot(c,a,y,radius,alpha(blue,.86f*(1-phase)));
            }
        }
        if (phase > 0) {
            for (int k : edges) {
                if (k < 0 || k == edge && (both || mode == Mode.BETWEEN)) continue;
                int end = track.profile.all.pairs.get(k).end;
                float a = x(end-1), b = x(end);
                Double v = data.between.values[k];
                if (v == null) { hollow(c,b,1.55f,.8f*phase); continue; }
                float y = level(v), gap = Math.min(1.8f,(b-a)*.24f);
                if (b-a<1.5f) { dot(c,b,y,.78f,alpha(green,.8f*phase)); continue; }
                line(c,a+gap,y,b-gap,y,3.8f,alpha(green,.12f*phase));
                line(c,a+gap,y,b-gap,y,1.85f,alpha(green,.76f*phase));
                line(c,a+gap,y-.65f,b-gap,y-.65f,.55f,alpha(green,phase));
            }
        }
        String text = caption(floor-9);
        if (text != null) {
            paint.setTextSize(12);
            paint.setColor(alpha(u.sub,mode == Mode.REPORTED ? 1-phase : phase));
            c.drawText(text,8+(span-paint.measureText(text))/2,base*.32f-paint.ascent(),paint);
        }
        int end = track.profile.all.pairs.get(edge).end;
        float a = x(end-1), b = x(end), pin = x(point);
        // Morph only a matching observation and its edge. A missing value never travels through zero.
        float amount = both ? phase : target();
        float opacity = both ? 1 : mode == Mode.REPORTED ? 1-phase : phase;
        Double value = mode == Mode.REPORTED ? measured : estimate;
        float y = both ? level(measured)+(level(estimate)-level(measured))*phase : value == null ? floor : level(value);
        float left = pin+(a-pin)*amount, right = pin+(b-pin)*amount;
        if (touch > 0) {
            c.save();
            c.clipRect(0,0,span+16,base+8);
            for (int n=23;n>0;n--) line(c,right,0,right,base+8,2*n,alpha(color,touch*.009f));
            c.restore();
        }
        line(c,right,y,right,base+8,1,alpha(color,.68f*opacity));
        line(c,right,base+7,right,base+10,3,alpha(color,opacity));
        if (value == null) { hollow(c,right,3.1f,opacity); c.restore(); return; }
        if (right-left > .5f) {
            matrix.setScale(1,base-y);
            matrix.postTranslate(0,y);
            shade.setLocalMatrix(matrix);
            paint.setShader(shade);
            paint.setAlpha(Math.round((u.dark ? 59 : 46)*amount*opacity));
            c.drawRect(left,y,right,base,paint);
            paint.setShader(null);
            line(c,left,base-4,left,base,1.4f,alpha(color,amount*opacity));
            line(c,left,base,right,base,1.2f,alpha(color,amount*.75f*opacity));
        }
        float r = DOT_RADIUS+(2.1f-DOT_RADIUS)*amount;
        // A small stack of soft strokes stays on the accelerated canvas.
        for (int n=6;n>=0;n--) {
            int tint = alpha(color,opacity*(n == 0 ? 1 : (7-n)*(u.dark ? .027f : .015f)));
            if (right-left > .5f) line(c,left,y,right,y,2*(r+n),tint);
            else dot(c,right,y,r+n,tint);
        }
        int glint = u.dark ? 0xfff1ffff : 0xffd4fffc;
        if (right-left > 1) line(c,left,y-.65f,right,y-.65f,.9f,alpha(glint,.86f*amount*opacity));
        dot(c,right,y,2.4f-amount,alpha(glint,opacity));
        c.restore();
    }
}

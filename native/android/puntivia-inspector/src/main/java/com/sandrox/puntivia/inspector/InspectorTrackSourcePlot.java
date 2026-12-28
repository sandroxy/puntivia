package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.List;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Rows hold recorded labels. Only the horizontal axis is continuous. */
final class InspectorTrackSourcePlot {
    private final InspectorTrack track;
    private final InspectorViews u;
    private final View view;
    private final InspectorTrackSources data;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator tween = ValueAnimator.ofFloat(0,1);
    private final RadialGradient[] lights;
    private final String[][] names;
    private final int wrappedRow;
    private final float gutter;
    private final Path[] dots;
    private int point, prior;
    private float width, phase = 1;
    private boolean isolated, active;

    InspectorTrackSourcePlot(InspectorTrack track,InspectorViews u,View view) {
        this.track = track;
        this.u = u;
        this.view = view;
        data = track.profile.sources;
        lights = new RadialGradient[data.groups.size()];
        names = new String[lights.length][];
        int multi = -1;
        float widest = 0;
        paint.setTextSize(10.5f);
        paint.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        dots = new Path[lights.length];
        for (int n=0;n<lights.length;n++) {
            Source label = data.groups.get(n).label;
            String text = name(u,label);
            names[n] = label == Source.NETWORK ? text.replace(" (","\n(").split("\n") : new String[]{text};
            if (names[n].length>1) multi = n;
            for (String part : names[n]) widest = Math.max(widest,paint.measureText(part));
            int color = ink(u,data.groups.get(n).label);
            lights[n] = new RadialGradient(0,0,1,color,color&0xffffff,Shader.TileMode.CLAMP);
            dots[n] = new Path();
        }
        wrappedRow = multi;
        gutter = lights.length >= 2 && lights.length <= 4 ? (float)Math.ceil(widest)+7 : 0;
        paint.setStrokeCap(Paint.Cap.ROUND);
        tween.setDuration(190);
        tween.addUpdateListener(a -> { phase = (float)a.getAnimatedValue(); view.invalidate(); });
    }

    static String name(InspectorViews u,Source label) {
        switch (label) {
            case WIFI: return u.s(pv_wifi);
            case GNSS: return "GNSS";
            case NETWORK: return u.s(pv_track_network_unspecified);
            case CELLULAR: return u.s(pv_cellular);
            case SYSTEM: return u.s(pv_service);
            case OFFLINE: return u.s(pv_offline);
            case CACHE: return u.s(pv_cache);
            case UNKNOWN: return u.s(pv_track_source_unknown_label);
            default: throw new AssertionError(label);
        }
    }

    static int ink(InspectorViews u,Source label) {
        switch (label) {
            case WIFI: return u.dark ? 0xff89ead6 : 0xff00665f;
            case GNSS: return u.dark ? 0xff86d3ff : 0xff175b92;
            case NETWORK: return u.dark ? 0xffb5c7f9 : 0xff495a86;
            case CELLULAR: return u.dark ? 0xffefd092 : 0xff805422;
            case SYSTEM: return u.dark ? 0xff94dfee : 0xff10627b;
            case OFFLINE: return u.dark ? 0xffc0d9b8 : 0xff506650;
            case CACHE: return u.dark ? 0xffdbcce2 : 0xff66596e;
            case UNKNOWN: return u.sub;
            default: throw new AssertionError(label);
        }
    }

    float leading() { return active ? gutter : 0; }
    boolean active() { return active; }
    int ink() { return ink(u,data.group(point).label); }
    private float x(int k) { return gutter+8+(float)((double)track.stops.get(k).progressMs/track.playback.durationMs*width); }
    private float lane(int row) {
        // Reserve one extra line for a long network label without shifting the time axis.
        if (dots.length == 4 && wrappedRow >= 0)
            return 30+(row-1.5f)*12.5f+Integer.signum(row-wrappedRow)*5.5f;
        float step = Math.min(26f,44f/Math.max(1,dots.length-1));
        return 29+(row-(dots.length-1)*.5f)*step;
    }

    // Merge overlapping marks within a row. Stepping still visits every fix.
    void prepare(float span) {
        if (width == span) return;
        width = span;
        for (int r=0;r<dots.length;r++) {
            dots[r].rewind();
            float previous = Float.NEGATIVE_INFINITY, pending = Float.NEGATIVE_INFINITY;
            float y = lane(r);
            // Tight clusters shrink locally before they merge. Keep distant fixes full size.
            for (int k : data.groups.get(r).points) {
                float px = x(k);
                if (px-pending < 2.2f) continue;
                addMark(dots[r],y,previous,pending,px);
                previous = pending;
                pending = px;
            }
            addMark(dots[r],y,previous,pending,Float.POSITIVE_INFINITY);
        }
    }

    private static void addMark(Path path,float y,float previous,float center,float next) {
        if (center == Float.NEGATIVE_INFINITY) return;
        float radius = Math.min(1.65f,.4f*Math.min(center-previous,next-center));
        path.addCircle(center,y,radius,Path.Direction.CW);
    }

    int pick(float x,float y) {
        int best = point;
        float score = Float.POSITIVE_INFINITY;
        for (int row=0;row<dots.length;row++) {
            if (isolated && row != data.row(point)) continue;
            List<Integer> list = data.groups.get(row).points;
            int lo = 0, hi = list.size();
            while (lo < hi) {
                int mid = (lo+hi)/2;
                if (x(list.get(mid)) < x) lo = mid+1; else hi = mid;
            }
            // Near a mark, prefer the touched row. On the time ruler only time matters.
            float dy = y >= 60 ? 0 : Math.min(10,Math.abs(y-lane(row))*.45f);
            for (int n=Math.max(0,lo-1);n<=Math.min(lo,list.size()-1);n++) {
                int k = list.get(n);
                float dx = x(k)-x, cost = dx*dx+dy*dy;
                if (cost < score) { score = cost; best = k; }
            }
        }
        return best;
    }

    void display(InspectorTrackProfile.Focus focus) {
        boolean wasActive = active;
        active = focus.metric == InspectorTrackProfile.Metric.SOURCES;
        if (!active) { stop(); return; }
        boolean changed = wasActive && data.row(point) != data.row(focus.point());
        prior = point;
        point = focus.point();
        isolated = focus.isolated;
        stop();
        if (changed && view.isAttachedToWindow() && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()))
            tween.start();
    }
    void stop() { tween.cancel(); phase = 1; }

    private void glow(Canvas c,int k,float intensity) {
        int row = data.row(k);
        c.save();
        c.translate(x(k),lane(row));
        float px = x(k)-8-gutter;
        float extent = Math.min(52,Math.min(px,width-px)+16);
        c.scale(extent,Math.min(13,40f/dots.length));
        paint.setShader(lights[row]);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(Math.round(79*intensity));
        c.drawCircle(0,0,1,paint);
        paint.setShader(null);
        c.restore();
    }

    void draw(Canvas c,float base,float d,float touch) {
        int row = data.row(point), tone = ink();
        float x = x(point), y = lane(row);
        c.save();
        c.scale(d,d);
        if (phase < 1) glow(c,prior,1-phase);
        glow(c,point,.4f+.6f*phase+.45f*touch);
        paint.setColor(tone);
        paint.setAlpha(128);
        paint.setStrokeWidth(.9f);
        c.drawLine(x,3,x,base+8,paint);
        for (int r=0;r<dots.length;r++) {
            Source label = data.groups.get(r).label;
            int color = ink(u,label);
            boolean muted = isolated && r != row;
            paint.setColor(color);
            paint.setAlpha(muted ? 28 : 61);
            paint.setStrokeWidth(.7f);
            c.drawLine(8+gutter,lane(r),8+gutter+width,lane(r),paint);
            paint.setColor(muted ? u.sub : color);
            paint.setAlpha(muted ? 64 : r == row ? 240 : 194);
            paint.setStyle(label == Source.UNKNOWN ? Paint.Style.STROKE : Paint.Style.FILL);
            paint.setStrokeWidth(1);
            c.drawPath(dots[r],paint);
            if (gutter > 0) {
                paint.setAlpha(muted ? 128 : 240);
                paint.setStyle(Paint.Style.FILL);
                float top = lane(r)-(paint.ascent()+paint.descent())/2-5.5f*(names[r].length-1);
                for (String part : names[r]) {
                    c.drawText(part,0,top,paint);
                    top += 11;
                }
            }
        }
        paint.setColor(tone);
        paint.setStrokeWidth(2);
        c.drawLine(x-1.8f,base+9,x+1.8f,base+9,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        c.drawCircle(x,y,6,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(u.dark ? 0xff14272d : 0xfff5faf5);
        c.drawCircle(x,y,4.9f,paint);
        paint.setColor(tone);
        if (data.group(point).label == Source.UNKNOWN) paint.setStyle(Paint.Style.STROKE);
        c.drawCircle(x,y,3.2f,paint);
        c.restore();
    }
}

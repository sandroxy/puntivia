package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.IntConsumer;

import static com.sandrox.puntivia.inspector.InspectorTrackProfile.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** All metrics share replay time. Quantitative scales start at zero. */
final class InspectorTrackPlot extends View {
    private final InspectorTrack track;
    private final InspectorViews u;
    private final IntConsumer choose;
    private final float d;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final long duration;
    private final String start, end;
    private Series series;
    private Filter filter = Filter.ALL;
    private int selection = -1, width;
    private final InspectorTrackSpeedPlot speeds;
    private final InspectorTrackSourcePlot sources;
    private int previousIndex = -1, nextIndex = -1;
    private boolean spacing() { return !sources.active() && speeds.mode() == null && clock == null && !accuracy; }
    private boolean accuracy;
    private InspectorTrackIntervals.Clock clock;
    private final Matrix lightMatrix = new Matrix();
    private final LinearGradient bracketLight;
    static int intervalInk(InspectorViews u) { return u.dark ? 0xffffd698 : 0xff8a4816; }
    static int radiusInk(InspectorViews u) { return u.dark ? 0xff92d7f0 : 0xff235f85; }
    private void prepareBins() {
        if (sources.active()) { sources.prepare(span-sources.leading()); bins = contextBins; return; }
        bins = speeds.mode() != null ? speeds.columns(width)
                : clock != null ? track.profile.intervals.get(clock).columns(series.pairs,width,duration)
                : accuracy ? Accuracy.columns(track.stops,width,duration)
                : filter == Filter.ALL ? contextBins : series.columns(width,duration);
    }
    private float span, base, light;
    private int[] bins, contextBins, cuts;
    private String elapsed;
    private final ValueAnimator fade = ValueAnimator.ofFloat(1,0);

    InspectorTrackPlot(InspectorViews u, InspectorTrack track, IntConsumer choose) {
        super(u.context);
        this.u = u;
        int gold = intervalInk(u);
        bracketLight = new LinearGradient(0,0,0,1,alpha(gold,0),alpha(gold,u.dark ? 60 : 49),Shader.TileMode.CLAMP);
        sources = new InspectorTrackSourcePlot(track,u,this);
        speeds = new InspectorTrackSpeedPlot(track,u,this);
        this.track = track;
        this.choose = choose;
        d = getResources().getDisplayMetrics().density;
        duration = track.playback.durationMs;
        series = track.profile.all;
        start = InspectorTrackRuler.elapsed(0,duration);
        end = InspectorTrackRuler.elapsed(duration,duration);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        paint.setTextSize(11*d);
        paint.setFontFeatureSettings("tnum");
        setTag("puntivia.trackPlot");
        setFocusable(true);
        fade.setDuration(200);
        fade.addUpdateListener(a -> { light = (float)a.getAnimatedValue(); invalidate(); });
    }

    void display(Focus focus, String reading) {
        InspectorTrackIntervals.Clock next = focus.metric == Metric.INTERVALS ? focus.clock : null;
        InspectorTrackSpeeds.Mode previous = speeds.mode();
        boolean showingSources = sources.active();
        previousIndex = focus.adjacent(-1);
        nextIndex = focus.adjacent(1);
        sources.display(focus);
        speeds.display(focus);
        if (showingSources != sources.active() || previous != speeds.mode() || clock != next || filter != focus.filter() || accuracy != (focus.metric == Metric.ACCURACY)) {
            clock = next;
            filter = focus.filter();
            accuracy = focus.metric == Metric.ACCURACY;
            series = spacing() ? focus.series() : track.profile.all;
            if (contextBins != null) prepareBins();
        }
        selection = focus.selection();
        setEnabled(selection >= 0);
        elapsed = selection < 0 ? "" : InspectorTrackRuler.elapsed(
                focus.singlePoint() ? track.stops.get(selection).progressMs : series.pairs.get(selection).progressMs,duration);
        setContentDescription(u.s(sources.active() ? pv_track_sources : speeds.mode() != null ? speeds.mode().title() : clock != null ? clock.title() : accuracy ? pv_track_accuracy_seek : pv_track_pair_seek)+" · "+reading);
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        InspectorTrackRuler.protectScrub(this,w,h);
        span = Math.max(1,w/d-16);
        width = Math.round(span);
        contextBins = track.profile.all.columns(width,duration);
        prepareBins();
        base = h/d-29;
        cuts = new int[width+1];
        for (int i : track.cuts) {
            InspectorTrack.Stop s = track.stops.get(i);
            int x = (int)Math.round((double)s.progressMs/duration*width);
            cuts[x] = Math.max(cuts[x],s.gapBefore ? 1 : 2);
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.SeekBar.class.getName());
        if (!isEnabled()) return;
        info.setScrollable(true);
        if (previousIndex >= 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if (nextIndex >= 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle args) {
        if (isEnabled() && action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && previousIndex >= 0) {
            choose.accept(previousIndex);
            return true;
        }
        if (isEnabled() && action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && nextIndex >= 0) {
            choose.accept(nextIndex);
            return true;
        }
        return super.performAccessibilityAction(action,args);
    }

    private void pick(MotionEvent event) {
        if (sources.active()) {
            if (event.getX()/d >= sources.leading()) choose.accept(sources.pick(event.getX()/d,event.getY()/d));
            return;
        }
        int x = Math.max(0,Math.min(width,Math.round(event.getX()/d-8)));
        // Above the baseline a near miss on a thin stem should not land on a zero next to it.
        float y = event.getY()/d;
        if (spacing() && base-y>7) {
            for (int r=0; r<=6; r++) {
                if (x>=r && hits(x-r,y)) { choose.accept(bins[x-r]); return; }
                if (x+r<=width && hits(x+r,y)) { choose.accept(bins[x+r]); return; }
            }
        }
        // Keep the entire tick tappable, then use the right endpoint of the touched interval.
        int backwardReach = speeds.mode() == InspectorTrackSpeeds.Mode.BETWEEN ? 0 : (clock == null ? width : 3);
        for (int r=0; r<=Math.max(x,width-x); r++) {
            if (r<=backwardReach && x>=r && bins[x-r]>=0) { choose.accept(bins[x-r]); return; }
            if (x+r<=width && bins[x+r]>=0) { choose.accept(bins[x+r]); return; }
        }
    }

    private boolean hits(int x,float y) {
        return bins[x]>=0 && level(series.pairs.get(bins[x]))<=y+6;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                fade.cancel();
                light = 1;
                pick(event);
                invalidate();
                break;
            case MotionEvent.ACTION_MOVE: pick(event); break;
            case MotionEvent.ACTION_UP:
                pick(event);
                performClick();
                fade.start();
                break;
            case MotionEvent.ACTION_CANCEL: fade.start(); break;
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    @Override protected void onDetachedFromWindow() {
        sources.stop();
        speeds.stop();
        fade.cancel();
        light = 0;
        super.onDetachedFromWindow();
    }

    private static int alpha(int rgb, int value) { return (rgb & 0xffffff) | (value<<24); }
    // The map and plot share the same key. Missing labels cannot imply agreement.
    static int tint(InspectorViews u, Filter filter) {
        if (filter == null) return u.sub;
        if (filter == Filter.CHANGED) return u.dark ? 0xffffc086 : 0xff994215;
        if (filter == Filter.SAME) return u.dark ? 0xffa2edf0 : 0xff00606e;
        return InspectorOptics.etch(u);
    }
    private float level(Pair p) {
        double maximum = track.profile.all.maximum();
        return base-(maximum > 0 ? (float)(p.meters/maximum)*(base-9) : 0);
    }
    private void line(Canvas c,float x,float y,float x2,float y2,float weight,int color) {
        paint.setColor(color);
        paint.setStrokeWidth(weight*d);
        c.drawLine(x*d,y*d,x2*d,y2*d,paint);
    }
    private void dot(Canvas c,float x,float y,float radius,int color) {
        paint.setColor(color);
        c.drawCircle(x*d,y*d,radius*d,paint);
    }
    private void stamp(Canvas c,String text,float anchor,int color) {
        paint.setColor(color);
        float left = span-sources.leading() >= 186 ? sources.leading()*d : 0;
        c.drawText(text,left+(getWidth()-left-paint.measureText(text))*anchor,getHeight()-paint.descent(),paint);
    }
    private void plot(Canvas c,int[] bins,Series values,boolean muted) {
        for (int offset=0;offset<bins.length;offset++) {
            if (bins[offset]<0) continue;
            Pair p = values.pairs.get(bins[offset]);
            float x = 8+offset, y = level(p);
            int tone = muted ? alpha(u.sub,43) : tint(u,p.comparison);
            if (p.meters>0) {
                if (muted) { line(c,x,base,x,y,1,tone); continue; }
                line(c,x,base,x,y,1.25f,alpha(tone,209));
                line(c,x,y+(base-y)*.6f,x,y,1.6f,tone);
                line(c,x,base,x,y,4,alpha(tone,20));
                dot(c,x,y,3.7f,alpha(tone,33));
                dot(c,x,y,1.85f,tone);
            } else dot(c,x,base,muted ? 0.7f : 1.25f,tone);
        }
    }
    private void drawAccuracy(Canvas c) {
        Accuracy profile = track.profile.accuracy;
        int ink = radiusInk(u);
        float half = (base-12)/2, mid = base/2;
        line(c,8,mid,8+span,mid,.8f,alpha(ink,92));
        if (profile.count == 0) {
            String note = u.s(pv_track_accuracy_absent);
            paint.setTextSize(12*d);
            paint.setColor(u.sub);
            c.drawText(note,(getWidth()-paint.measureText(note))/2,5*d-paint.ascent(),paint);
            paint.setTextSize(11*d);
        }
        for (int k=0;k<bins.length;k++) {
            if (bins[k]<0) continue;
            Double value = track.stops.get(bins[k]).accuracy;
            float x = k+8;
            if (value == null) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(d);
                dot(c,x,mid,1.65f,u.sub);
                paint.setStyle(Paint.Style.FILL);
                continue;
            }
            if (value == 0) { dot(c,x,mid,1.5f,alpha(ink,207)); continue; }
            float h = half*(float)(value/profile.maximum);
            line(c,x,mid-h,x,mid+h,.85f,alpha(ink,94));
            line(c,x,mid-h*.64f,x,mid+h*.64f,1.4f,alpha(ink,29));
            line(c,x,mid-h*.24f,x,mid+h*.24f,2,alpha(ink,26));
            float cap = Math.min(1.2f,h*.2f);
            line(c,x,mid-h+cap,x,mid-h,1.2f,alpha(ink,178));
            line(c,x,mid+h-cap,x,mid+h,1.2f,alpha(ink,178));
        }
        if (selection < 0) return;
        InspectorTrack.Stop fix = track.stops.get(selection);
        float x = 8+span*fix.progressMs/duration;
        if (light>0) {
            for (int n=28;n>0;n--) line(c,x,0,x,base+8,2*n,alpha(ink,Math.round(2*light)));
        }
        line(c,x,2,x,base+9,1,alpha(ink,153));
        if (fix.accuracy != null && fix.accuracy>0) {
            float h = half*(float)(fix.accuracy/profile.maximum);
            for (int r=9;r>2;r--) line(c,x,mid-h,x,mid+h,2*r,alpha(ink,(10-r)*3));
            line(c,x,mid-h,x,mid+h,2.7f,ink);
            dot(c,x,mid-h,2.8f,ink);
            dot(c,x,mid+h,2.8f,ink);
        }
        dot(c,x,mid,5.1f,ink);
        dot(c,x,mid,3.2f,u.pane);
        if (fix.accuracy != null) dot(c,x,mid,1.65f,ink);
        line(c,x,base+8,x,base+10,3,ink);
    }

    // A stroke lives at the later observation. Only the selected pair occupies the span
    // between observations, always in replay time, never in the other clock's coordinates.
    private void drawIntervals(Canvas c) {
        InspectorTrackIntervals profile = track.profile.intervals;
        Long[] values = profile.get(clock).values;
        float height = base-14, floor = base-5;
        int ink = intervalInk(u), quiet = u.dark ? 0xffe1cba5 : 0xff775331;
        float half = Math.min(3.15f,Math.max(.25f,span/(values.length*3f)));
        for (int k=0;k<bins.length;k++) {
            int index = bins[k];
            if (index < 0 || index == selection) continue;
            Long ms = values[index];
            float x = k+8;
            if (ms == null) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(d);
                dot(c,x,floor,1.5f,u.sub);
                paint.setStyle(Paint.Style.FILL);
            } else if (ms < 0) {
                line(c,x-1.5f,floor-2,x+1.5f,floor+1,1.3f,u.sub);
            } else {
                float y = floor-height*((float)ms/profile.ceilingMs);
                line(c,x-half,y,x+half,y,3.5f,alpha(quiet,24));
                line(c,x-half,y,x+half,y,1.55f,alpha(quiet,199));
            }
        }
        if (selection < 0) return;
        Pair pair = series.pairs.get(selection);
        float x = 8+span*pair.progressMs/duration;
        float from = 8+span*track.stops.get(pair.end-1).progressMs/duration;
        Long ms = values[selection];
        float y = ms == null || ms < 0 ? floor : floor-height*((float)ms/profile.ceilingMs);
        if (x-from >= 2) {
            lightMatrix.setScale(1,base*d);
            bracketLight.setLocalMatrix(lightMatrix);
            paint.setShader(bracketLight);
            paint.setAlpha(255);
            c.drawRect(from*d,0,x*d,base*d,paint);
            paint.setShader(null);
            line(c,from,base-8,from,base+1,1.4f,ink);
            line(c,from,base,x,base,1.45f,ink);
        }
        if (light>0) {
            for (int n=23;n>0;n--) line(c,x,0,x,base+8,2*n,alpha(ink,Math.round(2*light)));
        }
        line(c,x,3,x,base+8,1,alpha(ink,149));
        line(c,x,y,x,base,1.6f,alpha(ink,201));
        line(c,x,base+7,x,base+10,3,ink);
        if (ms == null) {
            dot(c,x,y,3.6f,ink);
            dot(c,x,y,2,u.pane);
        } else if (ms < 0) {
            line(c,x-3,y-3,x+3,y+3,2,ink);
        } else {
            for (int n=14;n>2;n--) line(c,x-4,y,x+4,y,n,alpha(ink,(15-n)*3));
            line(c,x-5,y,x+5,y,3.4f,ink);
            line(c,x-3,y,x+3,y,1.15f,u.dark ? 0xfffff9e9 : 0xffffdfac);
        }
    }

    @Override protected void onDraw(Canvas c) {
        if (bins==null) return;
        boolean flat = !spacing() || track.profile.all.maximum()==0;
        for (int n=1;!flat && n<=3;n++) {
            float y = base-(base-9)*n/3;
            for (float x=8;x<8+span;x+=5) line(c,x,y,x+1,y,0.6f,alpha(u.sub,61));
        }
        float left = 8+sources.leading(), spanX = span-sources.leading();
        line(c,left,base,8+span,base,0.8f,alpha(u.sub,115));
        for (int n=0;n<=60;n++) {
            float x=left+spanX*n/60;
            line(c,x,base+3,x,base+(n%10==0 ? 10 : n%5==0 ? 7 : 5),0.7f,alpha(u.sub,n%10==0 ? 199 : 107));
        }
        if (sources.active()) sources.draw(c,base,d,light);
        else if (speeds.mode() != null) speeds.draw(c,span,base,d,light);
        else if (clock != null) drawIntervals(c);
        else if (accuracy) drawAccuracy(c);
        for (int n=0;n<cuts.length;n++) {
            if (cuts[n]==0) continue;
            float x = sources.active() ? left+spanX*n/width : n+8;
            if (cuts[n]==1) {
                line(c,x-2,base-5,x-2,base-11,1.4f,u.ink);
                line(c,x+2,base-5,x+2,base-11,1.4f,u.ink);
            } else {
                line(c,x-3,base-5,x,base-11,1.4f,u.ink);
                line(c,x+1,base-5,x+4,base-11,1.4f,u.ink);
            }
        }
        if (spacing() && flat && selection>=0) {
            String description = u.s(pv_track_all_equal);
            paint.setColor(u.sub);
            paint.setTextSize(13*d);
            c.drawText(description,(getWidth()-paint.measureText(description))/2,
                    (base*d-paint.ascent()-paint.descent())/2,paint);
            paint.setTextSize(11*d);
        }
        if (spacing()) {
            if (filter!=Filter.ALL) plot(c,contextBins,track.profile.all,true);
            plot(c,bins,series,false);
        }
        stamp(c,start,0,u.sub);
        stamp(c,end,1,u.sub);
        if (selection<0) return;
        if (sources.active()) { stamp(c,elapsed,.5f,sources.ink()); return; }
        if (speeds.mode() != null) { stamp(c,elapsed,.5f,InspectorTrackSpeedPlot.ink(u,speeds.mode())); return; }
        if (clock != null) { stamp(c,elapsed,.5f,intervalInk(u)); return; }
        if (accuracy) { stamp(c,elapsed,.5f,radiusInk(u)); return; }
        Pair p = series.pairs.get(selection);
        float x = 8+span*p.progressMs/duration, y = level(p);
        int tone = tint(u,p.comparison);
        if (light>0) {
            for (int n=28;n>0;n--) line(c,x,0,x,base+8,2*n,alpha(tone,Math.round(2*light)));
        }
        line(c,x,flat ? base-14 : 4,x,base+9,1,alpha(tone,190));
        line(c,x,base,x,y,2.3f,tone);
        for (int r=14;r>5;r--) dot(c,x,y,r,alpha(tone,(15-r)*3));
        dot(c,x,y,5.2f,tone);
        dot(c,x,y,3.1f,u.pane);
        dot(c,x,y,1.5f,tone);
        line(c,x-3,base+10,x+3,base+10,2,tone);
        stamp(c,elapsed,0.5f,tone);
    }
}

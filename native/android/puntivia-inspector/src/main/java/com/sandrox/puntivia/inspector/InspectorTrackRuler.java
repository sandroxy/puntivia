package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.accessibility.*;
import android.widget.SeekBar;

import java.util.Locale;
import java.util.function.LongConsumer;

import static com.sandrox.puntivia.inspector.R.string.*;

/** The upper scale moves under the playhead. The lower strip seeks across the whole recording. */
final class InspectorTrackRuler extends View {
    private final InspectorViews u;
    private final InspectorTrack track;
    private final long duration;
    private final LongConsumer seek;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path needle = new Path();
    private final float d;
    private long ms, origin;
    private double pixelsPerMs;
    private float down;
    private boolean overview;
    private Shader glow;
    private final InspectorTrackTail tail;
    private final Paint needleLight = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator illumination = new ValueAnimator();
    private float brightness;

    void markArrival() {
        illumination.cancel();
        illumination.setFloatValues(0, .85f, 0);
        illumination.setDuration(680);
        illumination.start();
    }

    private void illuminateNeedle(boolean active) {
        if (overview) return;
        illumination.cancel();
        illumination.setFloatValues(brightness, active ? 1 : 0);
        illumination.setDuration(active ? 100 : 160);
        illumination.start();
    }

    @Override protected void onDetachedFromWindow() {
        illumination.cancel();
        brightness = 0;
        super.onDetachedFromWindow();
    }

    InspectorTrackRuler(InspectorViews u, InspectorTrack track, LongConsumer seek) {
        super(u.context);
        this.u = u;
        this.track = track;
        duration = track.playback.durationMs;
        this.seek = seek;
        d = getResources().getDisplayMetrics().density;
        tail = new InspectorTrackTail(d, u.dark);
        int hue = u.dark ? 0xffe8ba : 0xe19030;
        needleLight.setShader(new RadialGradient(0, 0, 1, new int[]{0xff000000 | hue, 0x61000000 | hue, hue},
                new float[]{0, .38f, 1}, Shader.TileMode.CLAMP));
        illumination.setInterpolator(new DecelerateInterpolator());
        illumination.addUpdateListener(frame -> {
            brightness = (float)frame.getAnimatedValue();
            invalidate();
        });
        ink.setTypeface(Typeface.create("monospace", Typeface.NORMAL));
        ink.setTextAlign(Paint.Align.CENTER);
        setContentDescription(u.s(pv_track_seek));
        setTag("puntivia.trackSeek");
        setFocusable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void display(long time) {
        ms = time;
        invalidate();
    }

    // The entire playback shares one precision, including its zero and last frame.
    static String elapsed(long value, long duration) {
        return duration < 1000 ? String.format(Locale.ROOT,"00:00.%03d",value) : scaleTime(value);
    }

    private static String scaleTime(long value) {
        long seconds = value / 1000;
        return seconds >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
                : String.format(Locale.ROOT, "%02d:%02d", seconds/60,seconds%60);
    }

    // A high-sensitivity back gesture can reach into the padded ends of any of the three
    // time controls. Only protect the scrub surface, leaving the outer margin to the system.
    static void protectScrub(View control, int width, int height) {
        if (android.os.Build.VERSION.SDK_INT >= 29)
            control.setSystemGestureExclusionRects(java.util.Collections.singletonList(new Rect(0,0,width,height)));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        protectScrub(this,w,h);
        pixelsPerMs = w / Math.min(90000., Math.max(4000., duration * 1.25));
        int accent = InspectorOptics.etch(u) & 0xffffff;
        glow = new RadialGradient(w/2f, (h-10*d)/2, (h-10*d)/2,
                new int[]{accent | 0x32_000000,accent}, null, Shader.TileMode.CLAMP);
    }

    private void stroke(Canvas c, float x, float y, float end, float width, int color) {
        ink.setColor(color);
        ink.setStrokeWidth(width);
        c.drawLine(x,y,x,end,ink);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), mid = w/2, rail = h-10*d, edge = 3*d;
        int etch = InspectorOptics.etch(u);
        ink.setShader(glow);
        ink.setAlpha(255);
        c.drawRect(0,0,w,rail,ink);
        ink.setShader(null);
        long major = 100;
        for (long candidate : new long[]{100,200,500,1000,2000,5000,10000,15000,30000,60000}) {
            major = candidate;
            if (major * pixelsPerMs >= (duration >= 3600000 ? 68 : 49)*d) break;
        }
        long sub = major/10;
        long half = (long)(mid/pixelsPerMs) + major;
        long left = Math.max(0,ms-half), right = duration - ms < half ? duration : ms + half;
        ink.setTextSize(10*d);
        float foot = rail-24*d;
        for (long time = left/sub*sub; time <= right; time += sub) {
            float x = mid + (float)((time-ms)*pixelsPerMs);
            boolean main = time%major == 0;
            float dim = Math.max(.14f, Math.min(1,Math.min(x,w-x)/(33*d)));
            int col = (time <= ms ? etch : u.sub) & 0xffffff;
            int a = (int)((main ? 242 : 133)*dim);
            stroke(c,x,foot-(main ? 24 : time%(major/2)==0 ? 16 : 9)*d,foot,Math.max(1,d*(main ? 1.25f : .65f)),col | a<<24);
            if (main && x > 0 && x < w) {
                String text = major < 1000 ? String.format(Locale.ROOT,"%.1fs",time/1000.) : scaleTime(time);
                if (ink.measureText(text)/2 <= Math.min(x,w-x)) c.drawText(text,x,foot-30*d,ink);
            }
            if (right-time < sub) break;
        }

        // A thin rail groups repeated coordinates. Individual reports keep their original times.
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setColor((etch & 0xffffff) | 0x48000000);
        ink.setStrokeWidth(3.5f*d);
        for (int k=Math.max(0,track.lastStop(left)); k<track.measured;) {
            InspectorTrack.Stop start = track.stops.get(k);
            if (start.progressMs > right) break;
            InspectorTrack.Repeat group = track.repeatedAt(k,false);
            if (group == null) { k++; continue; }
            long from = Math.max(left,track.stops.get(group.first).progressMs);
            long to = Math.min(right,track.stops.get(group.last).progressMs);
            if (to>from) c.drawLine(mid+(float)((from-ms)*pixelsPerMs),foot+6*d,
                    mid+(float)((to-ms)*pixelsPerMs),foot+6*d,ink);
            k=group.last+1;
        }
        float lastMark = -10*d;
        for (int k = Math.max(0,track.lastStop(left)); k < track.measured; k++) {
            long t = track.stops.get(k).progressMs;
            if (t > right) break;
            float x = mid + (float)((t-ms)*pixelsPerMs);
            if (x-lastMark < 2.4f*d) continue;
            ink.setColor(t <= ms ? etch : u.sub);
            ink.setAlpha(164);
            c.drawCircle(x,foot+6*d,1.15f*d,ink);
            lastMark = x;
        }

        float now = edge + (w-2*edge)*(float)(ms/(double)duration);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeWidth(2.4f*d);
        ink.setColor(u.outline); c.drawLine(edge,rail,w-edge,rail,ink);
        ink.setColor(etch); c.drawLine(edge,rail,now,rail,ink);
        tail.draw(c,edge,now,rail);
        ink.setStrokeCap(Paint.Cap.BUTT);
        float lastSlot = -10*d, lastCut = -10*d;
        for (int index : track.cuts) {
            InspectorTrack.Stop stop = track.stops.get(index);
            long cut = stop.progressMs;
            float x = edge + (w-2*edge)*(float)(cut/(double)duration);
            if (x-lastSlot >= 5*d) {
                stroke(c,x,rail-4*d,rail+4*d,d*3,u.pane);
                if (stop.gapBefore) {
                    stroke(c,x,rail-4*d,rail-d,1.4f*d,u.sub);
                    stroke(c,x,rail+d,rail+4*d,1.4f*d,u.sub);
                } else stroke(c,x,rail-4*d,rail+4*d,d,u.sub);
                lastSlot = x;
            }
            if (cut < left || cut > right) continue;
            x = mid + (float)((cut-ms)*pixelsPerMs);
            if (x-lastCut < 12*d) continue;
            lastCut = x;
            if (stop.gapBefore) {
                ink.setColor(etch); ink.setStrokeWidth(2*d);
                c.drawLine(x-5*d,foot+6*d,x-1.5f*d,foot+6*d,ink);
                c.drawLine(x+1.5f*d,foot+6*d,x+5*d,foot+6*d,ink);
            } else {
                ink.setColor(u.ink); ink.setStrokeWidth(1.4f*d);
                c.drawLine(x-4*d,foot+10*d,x,foot+2*d,ink);
                c.drawLine(x,foot+10*d,x+4*d,foot+2*d,ink);
            }
        }
        tail.drawHead(c,edge,now,rail);
        needle.rewind();
        needle.moveTo(mid-4*d,foot-27*d);
        needle.lineTo(mid,foot-21*d);
        needle.lineTo(mid+4*d,foot-27*d);
        needle.close();
        drawNeedle(c,mid,foot,etch);
        if (brightness > 0) {
            needleLight.setAlpha(Math.round(brightness*(u.dark ? 102 : 92)));
            c.save();
            c.translate(mid,foot-11*d);
            c.scale(16*d,24*d);
            c.drawRect(-1,-1,1,1,needleLight);
            c.restore();
            int hue = u.dark ? 0xfffae7 : 0xb15f10;
            drawNeedle(c,mid,foot,(Math.round(255*brightness) << 24) | hue);
        }
    }

    float needleEnd() { return getHeight()-(10+24-11)*d; }

    private void drawNeedle(Canvas canvas, float mid, float foot, int color) {
        stroke(canvas,mid,foot-24*d,foot+11*d,2*d,color);
        canvas.drawPath(needle,ink);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = event.getX();
                origin = ms;
                overview = event.getY() >= getHeight()-24*d;
                illuminateNeedle(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_CANCEL:
                illuminateNeedle(false);
                seek.accept(origin);
                return true;
            case MotionEvent.ACTION_UP:
                illuminateNeedle(false);
                break;
            case MotionEvent.ACTION_MOVE:
                break;
            default: return true;
        }
        double target = overview ? (event.getX()-3*d)*(double)duration/(getWidth()-6*d)
                : origin+(down-event.getX())/pixelsPerMs;
        seek.accept(Math.min(duration,Math.max(0,Math.round(target))));
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(SeekBar.class.getName());
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
                0, duration/1000f, ms/1000f));
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action, Bundle args) {
        if (action == android.R.id.accessibilityActionSetProgress && args != null
                && args.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) {
            long target = Math.round(args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)*1000.);
            seek.accept(Math.max(0,Math.min(duration,target)));
        } else if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) seek.accept(Math.min(duration,ms+1000));
        else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) seek.accept(Math.max(0,ms-1000));
        else return super.performAccessibilityAction(action,args);
        return true;
    }
}

package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Arrays;
import java.util.function.IntConsumer;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Filter;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.Effect;

/** Opposing rows on the original replay clock and one shared distance scale. */
final class InspectorTrackComparisonPlot extends View {
    static int blue(InspectorViews u) { return u.dark ? 0xffabc7e6 : 0xff405f81; }
    private final int blue,teal,warm,canvas;
    private final float d;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path upper=new Path(),lower=new Path(),accent=new Path(),first=new Path(),last=new Path();
    private final Path cuts=new Path(),holes=new Path();
    private final IntConsumer choose;
    private InspectorTrackProcessing data;
    private int point;
    final InspectorLinePlot vertices;
    private boolean dirty=true,tracking;
    private float width,a,b;

    InspectorTrackComparisonPlot(InspectorViews u,InspectorTrackProcessing data,IntConsumer choose) {
        super(u.context);
        this.data=data;
        this.choose=choose;
        blue=blue(u);
        teal=InspectorTrackPlot.tint(u,Filter.SAME);
        warm=InspectorTrackPlot.tint(u,Filter.CHANGED);
        canvas=u.canvas;
        vertices=new InspectorLinePlot(blue,teal,canvas);
        d=getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(true);
        setTag("puntivia.trackComparisonPlot");
    }

    void display(InspectorTrackProcessing result,int i) {
        if (data!=result) { dirty=true; data=result; }
        point=i;
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldWidth,int oldHeight) {
        InspectorTrackRuler.protectScrub(this,w,h);
        width=Math.max(1,w/d-18);
        a=h/d/2-9; b=a+18;
        dirty=true;
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.SeekBar.class.getName());
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,1,data.track.measured,point+1));
        if (point>0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if (point+1<data.track.measured) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args) {
        if (action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && point+1<data.track.measured) { choose.accept(point+1); return true; }
        if (action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && point>0) { choose.accept(point-1); return true; }
        return super.performAccessibilityAction(action,args);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: getParent().requestDisallowInterceptTouchEvent(true); tracking=true; break;
            case MotionEvent.ACTION_MOVE: break;
            case MotionEvent.ACTION_UP: tracking=false; performClick(); break;
            case MotionEvent.ACTION_CANCEL: tracking=false; invalidate(); return true;
            default: return true;
        }
        choose.accept(data.nearest((event.getX()/d-9)/width));
        invalidate();
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }

    private float x(int i) {
        return 9+width*data.track.stops.get(i).progressMs/data.track.playback.durationMs;
    }
    private void segment(Path path,float x,float y,float to,float end) {
        path.moveTo(x,y); path.lineTo(to,end);
    }
    private static double value(Double[] values,int i) { return i<0 || values[i]==null ? -1 : values[i]; }

    // Keep small links readable beside a large excursion. Both rows use the same scale.
    private float height(Double distance) {
        if (distance==null || data.ceiling<=0) return 1.4f;
        return 1.4f+(a-6)*(float)Math.sqrt(distance/data.ceiling);
    }

    // Only one horizontal stroke per continuous run. Walk the actual predecessor links
    // backwards so an excluded spike can be bridged without bridging a true break.
    private void baseline(Path path,float y,boolean result) {
        int end=data.track.measured-1;
        while (end>0) {
            int start=end;
            if (result) {
                while (data.from[start]>=0) start=data.from[start];
            } else {
                while (data.before[start]!=null) start--;
            }
            if (start<end) segment(path,x(start),y,x(end),y);
            end=Math.min(start,end-1);
        }
    }

    private void build() {
        upper.rewind(); lower.rewind(); accent.rewind(); first.rewind();
        last.rewind(); cuts.rewind(); holes.rewind();
        baseline(first,a,false);
        baseline(last,b,true);
        int n=Math.max(1,(int)(width/2));
        int[] peaks=new int[n+1],lows=new int[n+1],changes=new int[n+1];
        Arrays.fill(peaks,-1); Arrays.fill(lows,-1); Arrays.fill(changes,-1);
        for (int i=0;i<data.track.measured;i++) {
            float p=x(i);
            int k=Math.min(n,Math.round((p-9)/width*n));
            if (peaks[k]<0 || value(data.before,i)>value(data.before,peaks[k])) peaks[k]=i;
            if (!data.effects[i].removed() && (lows[k]<0 || value(data.after,i)>value(data.after,lows[k]))) lows[k]=i;
            if (data.effects[i]!=Effect.KEPT) changes[k]=i;
        }
        for (int i : peaks) if (i>=0) {
            boolean changed=data.before[i]!=null && data.from[i]!=i-1;
            segment(changed ? accent : upper,x(i),a,x(i),a-height(data.before[i]));
        }
        for (int i : lows) if (i>=0) segment(lower,x(i),b,x(i),b+height(data.after[i]));
        for (int i : changes) if (i>=0) {
            float p=x(i);
            if (data.effects[i].cut()) {
                segment(cuts,p-3.1f,b+4,p-.1f,b-4);
                segment(cuts,p+.1f,b+4,p+3.1f,b-4);
            } else holes.addCircle(p,b,2.8f,Path.Direction.CW);
        }
        dirty=false;
    }

    private void stroke(Canvas c,Path path,int color,int alpha,float size) {
        paint.setStyle(Paint.Style.STROKE); paint.setColor(color);
        paint.setAlpha(alpha); paint.setStrokeWidth(size);
        c.drawPath(path,paint);
    }
    private void dot(Canvas c,float p,float y,int color,boolean solid) {
        paint.setColor(color); paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(38); c.drawCircle(p,y,8,paint);
        paint.setAlpha(255); c.drawCircle(p,y,5,paint);
        paint.setColor(canvas); c.drawCircle(p,y,3.4f,paint);
        if (solid) { paint.setColor(color); c.drawCircle(p,y,2,paint); }
    }
    @Override protected void onDraw(Canvas c) {
        if (vertices.draw(this,c,width,d,point)) return;
        if (dirty) build();
        float p=x(point);
        int ink=data.effects[point]==Effect.KEPT ? teal : warm;
        c.save(); c.scale(d,d);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        paint.setShader(new RadialGradient(p,a+9,42,(ink&0xffffff)|(tracking ? 0x48000000 : 0x2b000000),
                ink&0xffffff,Shader.TileMode.CLAMP));
        c.drawRect(0,0,width+18,getHeight()/d,paint); paint.setShader(null);
        paint.setStrokeCap(Paint.Cap.BUTT);
        stroke(c,first,blue,115,1);
        stroke(c,last,teal,122,1);
        paint.setStrokeCap(Paint.Cap.ROUND);
        stroke(c,upper,blue,199,1.5f);
        stroke(c,lower,teal,224,1.5f);
        stroke(c,accent,warm,255,2);
        stroke(c,cuts,warm,255,1.6f);
        stroke(c,holes,warm,255,1.5f);
        paint.setColor(ink); paint.setAlpha(199); paint.setStrokeWidth(1);
        c.drawLine(p,3,p,getHeight()/d-3,paint);
        dot(c,p,a,blue,true);
        if (data.effects[point].cut()) {
            paint.setColor(ink); paint.setAlpha(38); c.drawCircle(p,b,8,paint);
            paint.setColor(canvas); c.drawCircle(p,b,6,paint);
            paint.setColor(ink); paint.setStrokeWidth(2);
            c.drawLine(p-3.6f,b+4.2f,p-.4f,b-4.2f,paint);
            c.drawLine(p+.4f,b+4.2f,p+3.6f,b-4.2f,paint);
        } else dot(c,p,b,ink,!data.effects[point].removed());
        c.restore();
    }
}

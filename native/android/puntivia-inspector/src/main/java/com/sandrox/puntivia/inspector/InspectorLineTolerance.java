package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Piecewise linear in meters. The marks give short distances more room. */
final class InspectorLineTolerance extends View {
    private static final int[] STEPS={0,1,2,5,10,20,50};
    private final InspectorViews u;
    private final DoubleConsumer adjust;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final int color;
    private double value;
    private boolean pending,working;
    private final Runnable notifyProgress=()->{ working=true; invalidate(); };
    InspectorLineTolerance(InspectorViews u,DoubleConsumer adjust) {
        super(u.context);
        this.u=u;
        this.adjust=adjust;
        setTag("puntivia.trackTolerance");
        setFocusable(true);
        d=getResources().getDisplayMetrics().density;
        color=InspectorTrackPlot.tint(u,InspectorTrackProfile.Filter.SAME);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        paint.setFontFeatureSettings("tnum");
    }

    static String decimal(double value) { return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }
    static String caption(double value) {
        String text=decimal(value);
        return (text.length()>9 ? String.format(Locale.ROOT,"%.3g",value) : text)+" m";
    }
    void display(double meters,boolean pending) {
        this.value=meters;
        if (this.pending!=pending) {
            this.pending=pending;
            if (pending) postDelayed(notifyProgress,150);
            else { removeCallbacks(notifyProgress); working=false; }
        }
        setContentDescription(u.s(pv_track_line_tolerance)+" · "+decimal(value)+" m");
        invalidate();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.SeekBar.class.getName());
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (value>0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }

    @Override public boolean performAccessibilityAction(int action,Bundle args) {
        if (action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) { adjust.accept((Math.rint(value*10)+1)/10); return true; }
        if (action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && value>0) {
            adjust.accept(Math.max(0,(Math.rint(value*10)-1)/10)); return true;
        }
        return super.performAccessibilityAction(action,args);
    }

    @Override protected void onSizeChanged(int w,int h,int a,int b) { InspectorTrackRuler.protectScrub(this,w,h); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (e.getY()<26*d) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE: break;
            case MotionEvent.ACTION_UP: performClick(); break;
            default: return true;
        }
        double x=Math.max(0,Math.min(6,(e.getX()/d-14)*6/Math.max(1,getWidth()/d-28)));
        int i=Math.min(5,(int)x);
        adjust.accept(Math.round((STEPS[i]+(x-i)*(STEPS[i+1]-STEPS[i]))*10)/10.0);
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }

    @Override protected void onDraw(Canvas c) {
        c.save(); c.scale(d,d);
        float w=getWidth()/d, length=w-28;
        float v=(float)Math.min(50,value);
        int i=0;
        while (i<5 && v>STEPS[i+1]) i++;
        float x=14+length*(i+(v-STEPS[i])/(STEPS[i+1]-STEPS[i]))/6;
        paint.setColor(u.sub); paint.setTextSize(13); paint.setTextAlign(Paint.Align.LEFT);
        c.drawText(u.s(working ? pv_track_line_updating : pv_track_line_tolerance),0,19,paint);
        paint.setColor(color); paint.setTextSize(19); paint.setTextAlign(Paint.Align.RIGHT);
        String text=caption(value);
        if (paint.measureText(text)>w/2) paint.setTextSize(19*w/(2*paint.measureText(text)));
        c.drawText(text,w,21,paint);
        paint.setColor(u.outline);
        c.drawRect(14,39,w-14,40.4f,paint);
        paint.setColor(color);
        c.drawRect(14,39,x,40.6f,paint);
        paint.setTextAlign(Paint.Align.CENTER); paint.setTextSize(11);
        for (int j=0;j<=30;j++) {
            float p=14+length*j/30;
            boolean major=j%5==0;
            paint.setColor(p<=x+.1f ? color : u.sub); paint.setAlpha(major ? 204 : 82);
            c.drawRect(p-.5f,50,p+.5f,major ? 60 : 54,paint);
            if (major) {
                paint.setAlpha(255);
                c.drawText(STEPS[j/5]+(j==30 && value>50 ? "+" : ""),p,75,paint);
            }
        }
        paint.setColor(color); paint.setAlpha(23); c.drawCircle(x,40,13,paint);
        paint.setAlpha(255); c.drawCircle(x,40,7.5f,paint);
        paint.setColor(u.canvas); c.drawCircle(x,40,5.5f,paint);
        paint.setColor(color); c.drawCircle(x,40,3.5f,paint);
        c.restore();
    }
}

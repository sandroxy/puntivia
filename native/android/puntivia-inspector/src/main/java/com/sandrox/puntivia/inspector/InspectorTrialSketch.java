package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.View;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Filter;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Rule decisions use order. A line detail uses one aspect-preserving geographic scale. */
final class InspectorTrialSketch extends View {
    private final InspectorTrial trial;
    private final int blue,teal,warm,paper,focus;
    private final float d;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String before,after;
    private final double[] x,y;
    private final boolean rules;
    final boolean coincident;
    private final Path path=new Path();
    private ValueAnimator motion;
    private float pose;

    InspectorTrialSketch(InspectorViews u,InspectorTrial trial,InspectorTrack track) {
        super(u.context);
        this.trial=trial;
        d=getResources().getDisplayMetrics().density;
        blue=InspectorTrackComparisonPlot.blue(u);
        teal=InspectorTrackPlot.tint(u,Filter.SAME);
        warm=InspectorTrackPlot.tint(u,Filter.CHANGED);
        paper=u.canvas;
        before=u.s(pv_trial_before);
        after=u.s(pv_trial_after);
        rules=trial.base==InspectorTrial.Base.RULES;
        focus=java.util.Arrays.binarySearch(trial.samples,trial.report);
        x=new double[trial.samples.length];
        y=new double[x.length];
        double west=0,east=0,north=-90,south=90,lon=0;
        for(int i=0;i<x.length;i++) {
            InspectorTrack.Stop p=track.stops.get(track.reports.stop(trial.samples[i]));
            if(i>0) x[i]=x[i-1]+Math.IEEEremainder(p.coordinate.longitude-lon,360);
            lon=p.coordinate.longitude;
            west=Math.min(west,x[i]); east=Math.max(east,x[i]);
            y[i]=p.coordinate.latitude;
            north=Math.max(north,y[i]); south=Math.min(south,y[i]);
        }
        double cosine=Math.cos(Math.toRadians((north+south)*.5));
        coincident=!rules && x.length>1 && east==west && north==south;
        for(int i=0;i<x.length;i++) {
            x[i]=(x[i]-(west+east)*.5)*cosine;
            y[i]=(north+south)*.5-y[i];
        }
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setTextSize(12);
        ink.setTypeface(Typeface.DEFAULT_BOLD);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if(android.os.Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) { pose=1; return; }
        motion=ValueAnimator.ofFloat(0,1);
        motion.setDuration(510);
        motion.setStartDelay(115);
        motion.addUpdateListener(a->{pose=(float)a.getAnimatedValue(); invalidate();});
        motion.start();
    }

    @Override protected void onDetachedFromWindow() {
        if(motion!=null) motion.cancel();
        super.onDetachedFromWindow();
    }

    private void brush(int color,float width,float alpha) {
        ink.setStyle(width==0 ? Paint.Style.FILL : Paint.Style.STROKE);
        ink.setColor(color);
        ink.setStrokeWidth(width);
        ink.setAlpha(Math.round(255*alpha));
    }

    private void dot(Canvas c,float px,float py,int color,float r,boolean hollow,float opacity) {
        brush(hollow ? paper : color,0,opacity);
        c.drawCircle(px,py,r,ink);
        if(hollow) {
            brush(color,1.6f,opacity);
            c.drawCircle(px,py,r,ink);
        }
    }

    private void light(Canvas c,float px,float py,int color,float opacity) {
        for(int i=5;i>0;i--) {
            brush(color,0,opacity*.045f);
            c.drawCircle(px,py,6+2*i,ink);
        }
        brush(color,1,opacity*.65f);
        c.drawCircle(px,py,8,ink);
    }

    @Override protected void onDraw(android.graphics.Canvas c) {
        float width=getWidth()/d,h=getHeight()/d;
        c.save();
        c.scale(d,d);
        if(rules) decisions(c,width,h);
        else geometry(c,width,h);
        c.restore();
    }

    private void decisions(Canvas c,float w,float h) {
        float left=Math.min(w*.42f,Math.max(ink.measureText(before),ink.measureText(after))+30);
        float right=w-26,dy=(h-44)*pose,top=22;
        float step=(right-left)/Math.max(1,x.length-1);
        if(x.length==1) left=(right+left)/2;
        brush(blue,0,1);
        c.drawText(before,0,top+4,ink);
        brush(teal,0,pose);
        c.drawText(after,0,top+dy+4,ink);
        brush(blue,1.5f,.72f);
        c.drawLine(left,top,left+step*(x.length-1),top,ink);
        int previous=-1;
        for(int i=0;i<x.length;i++) {
            float px=left+step*i;
            brush(blue,1,pose*.26f);
            if(dy>12) c.drawLine(px,top+6,px,top+dy-6,ink);
            if(i==focus) light(c,px,top,blue,1);
            dot(c,px,top,blue,i==focus ? 4 : 3,false,1);
            if((trial.retained & (1<<i))==0) continue;
            if((trial.links & (1<<i))!=0) {
                brush(teal,2,pose);
                c.drawLine(left+step*previous,top+dy,px,top+dy,ink);
            } else if(previous==i-1 && i>0) {
                brush(warm,1.6f,pose);
                for(int k=-1;k<=1;k+=2) {
                    float cx=px-step/2+k*2.5f;
                    c.drawLine(cx-2,top+dy+5,cx+2,top+dy-5,ink);
                }
            }
            previous=i;
        }
        for(int i=0;i<x.length;i++) {
            float px=left+step*i;
            boolean removed=(trial.retained & (1<<i))==0;
            int color=removed ? warm : teal;
            // Separate the excluded excursion from the link that bypasses it.
            float py=top+dy-(removed && i==1 && (trial.links&4)!=0 ? 14*pose : 0);
            if(i==focus) light(c,px,py,color,pose);
            dot(c,px,py,color,i==focus ? 4 : 3,removed,pose);
        }
    }

    private void geometry(Canvas c,float w,float h) {
        double dx=0,dy=0;
        for(int i=0;i<x.length;i++) { dx=Math.max(dx,Math.abs(x[i])); dy=Math.max(dy,Math.abs(y[i])); }
        float reveal=Math.min(1,pose*1.6f),chord=Math.max(0,pose*2-1);
        double scale=Math.min((w*.5-20)/Math.max(1e-12,dx),(h*.5-16)/Math.max(1e-12,dy))*(.72+.28*reveal);
        path.rewind();
        float start=0,sy=0,end=0,ey=0;
        for(int i=0;i<x.length;i++) {
            end=coincident ? 18+(w-36)*i/(x.length-1) : (float)(w*.5+x[i]*scale);
            ey=(float)(h*.5+y[i]*scale);
            if(i==0) { start=end; sy=ey; path.moveTo(start,sy); }
            else path.lineTo(end,ey);
        }
        brush(blue,6,reveal*.08f); c.drawPath(path,ink);
        brush(blue,1.45f,reveal*.84f); c.drawPath(path,ink);
        if(!coincident && x.length>1) {
            brush(teal,6,chord*.12f); c.drawLine(start,sy,end,ey,ink);
            brush(teal,2.25f,chord); c.drawLine(start,sy,end,ey,ink);
        }
        for(int i=0;i<x.length;i++) {
            float px=coincident ? 18+(w-36)*i/(x.length-1) : (float)(w*.5+x[i]*scale);
            float py=(float)(h*.5+y[i]*scale);
            boolean edge=i==0 || i==x.length-1;
            int color=trial.decision==InspectorTrial.Decision.OUTSIDE ? warm : edge ? teal : blue;
            if(i==focus) light(c,px,py,color,reveal);
            dot(c,px,py,color,edge || i==focus ? 4 : 2.3f,!edge && pose>.56f || color==warm,reveal);
        }
    }
}

package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import java.util.ArrayList;
import java.util.List;

import static com.sandrox.puntivia.inspector.InspectorTrackReports.*;

/** Folds a span of reports into its actual position in the review. X encodes order, never duration. */
final class InspectorReportFlow extends View {
    private final InspectorViews ui;
    private final float density;
    private final int blue, used, skipped, failed;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path lens = new Path();
    private final Shader wash, halo;
    private final Span focus;
    private final int total;
    private final List<Mark> marks = new ArrayList<>();
    private final float destination;
    private boolean marked, archiving;
    private float pose;
    private ValueAnimator motion;

    private static final class Mark {
        final float middle;
        final Counts counts;
        final boolean inside;

        Mark(InspectorTrackReports reports, Span span, boolean inside) {
            middle = (span.first+span.last)*0.5f;
            counts = reports.counts(span);
            this.inside = inside;
        }
    }

    InspectorReportFlow(InspectorViews ui, InspectorTrackReports reports, Span focus, boolean expanded, float from) {
        super(ui.context);
        this.ui = ui;
        this.focus = focus;
        total = reports.all.count();
        pose = from;
        destination = expanded ? 1 : 0;
        density = getResources().getDisplayMetrics().density;
        blue = InspectorRequestDistribution.blue(ui);
        used = ui.dark ? 0xff89dfc1 : 0xff126b59;
        skipped = ui.dark ? 0xfff3b377 : 0xff914807;
        failed = ui.dark ? 0xffff9084 : 0xffa12f31;
        wash = new LinearGradient(0,0,0,37,alpha(blue,5),alpha(blue,48),Shader.TileMode.CLAMP);
        halo = new RadialGradient(0,0,13,alpha(blue,80),alpha(blue,0),Shader.TileMode.CLAMP);
        // Endpoints stay exact, including on a very long recording. Bound work per animation frame.
        add(reports,focus.first+1,focus.last-1,42,true);
        add(reports,1,focus.first-1,Math.max(1,54*(focus.first-1)/total),false);
        add(reports,focus.last+1,total,Math.max(1,54*(total-focus.last)/total),false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    static InspectorReportFlow marked(InspectorViews ui, InspectorTrackReports reports, InspectorReviewMark item) {
        InspectorReportFlow flow=new InspectorReportFlow(ui,reports,new Span(item.first,item.last),false,0);
        flow.marked=true;
        return flow;
    }

    static InspectorReportFlow archiving(InspectorViews ui,InspectorTrackReports reports,InspectorReviewMark item) {
        InspectorReportFlow flow=new InspectorReportFlow(ui,reports,new Span(item.first,item.last),true,0);
        flow.archiving=true;
        return flow;
    }

    void unfold(boolean open) {
        if(motion!=null) motion.cancel();
        motion=ValueAnimator.ofFloat(pose,open ? 1f : 0f);
        motion.setDuration(open ? 440 : 260);
        motion.setInterpolator(new DecelerateInterpolator(1.35f));
        motion.addUpdateListener(a->{
            pose=(float)a.getAnimatedValue();
            if(focus.count()>1) {
                getLayoutParams().height=ui.dp(38)+Math.round(56*density*pose);
                requestLayout();
            }
            invalidate();
        });
        motion.start();
    }

    private void add(InspectorTrackReports reports, int first, int last, int limit, boolean inside) {
        int count = last-first+1, bins = Math.min(count,limit);
        for (int i=0; i<bins; i++) {
            Span span = new Span(first+count*i/bins,first+count*(i+1)/bins-1);
            marks.add(new Mark(reports,span,inside));
        }
    }

    private static int alpha(int rgb,int a) { return (rgb & 0xffffff)|(a<<24); }
    float pose() { return pose; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (marked || pose==destination) return;
        motion = ValueAnimator.ofFloat(pose,destination);
        motion.setDuration(archiving ? 520 : pose<0 ? 420 : 380);
        motion.setInterpolator(new DecelerateInterpolator(1.35f));
        motion.addUpdateListener(a -> {
            pose = (float)a.getAnimatedValue();
            invalidate();
        });
        motion.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (motion!=null) motion.cancel();
        super.onDetachedFromWindow();
    }

    private void fill(int color) {
        pen.setStyle(Paint.Style.FILL);
        pen.setShader(null);
        pen.setColor(color);
    }

    private void pin(Canvas c, float x, float y) {
        c.save();
        c.translate(x,y);
        fill(blue);
        pen.setShader(halo);
        c.drawCircle(0,0,13,pen);
        fill(blue);
        c.drawCircle(0,0,5.4f,pen);
        fill(ui.surface);
        c.drawCircle(0,0,3.9f,pen);
        fill(used);
        c.drawCircle(0,0,2.6f,pen);
        c.restore();
    }

    private void mark(Canvas c,float x,float y,Counts counts,float opacity,boolean dense) {
        int a = Math.round(255*opacity);
        float amount = counts.accepted+counts.discarded+counts.failed;
        if (dense || amount>1) {
            if (counts.accepted>0) {
                fill(alpha(used,a));
                c.drawRoundRect(x-1.35f,y-2-10*counts.accepted/amount,x+1.35f,y+0.5f,1.3f,1.3f,pen);
            }
            if (counts.discarded>0) {
                fill(alpha(skipped,a));
                c.drawRoundRect(x-1.35f,y-0.5f,x+1.35f,y+2+10*counts.discarded/amount,1.3f,1.3f,pen);
            }
            if (counts.failed>0) {
                fill(alpha(failed,a));
                c.drawCircle(x,y,2.25f,pen);
            }
        } else {
            fill(alpha(counts.accepted>0 ? used : counts.failed>0 ? failed : skipped,a));
            if (counts.discarded>0) {
                fill(alpha(ui.surface,a));
                c.drawCircle(x,y,3.2f,pen);
                fill(alpha(skipped,a));
                pen.setStyle(Paint.Style.STROKE);
                pen.setStrokeWidth(1.55f);
            }
            c.drawCircle(x,y,3.2f,pen);
        }
    }

    /** The upper row never moves. The lower row contains only receipts between the two anchors. */
    private void drawMarked(Canvas c,float w,float d) {
        float unit=d/Math.max(1,total-1),y=19;
        float x=total==1 ? w/2 : 16+unit*(focus.first-1),z=x+unit*(focus.count()-1);
        fill(alpha(blue,64));
        c.drawRect(16,y-.5f,w-16,y+.5f,pen);
        for(Mark m:marks) {
            float cx=16+(m.middle-1)*unit;
            if(Math.min(Math.abs(cx-x),Math.abs(cx-z))>4) mark(c,cx,y,m.counts,m.inside ? .86f : .5f,true);
        }
        if(focus.count()==1) {
            // One measured stop has no interval to unfold. Keep the light on its original tick.
            c.save();
            c.scale(1+.26f*pose,1+.26f*pose,x,y);
            pin(c,x,y);
            c.restore();
            return;
        }
        if(pose>0) {
            float a=x+(16-x)*pose,b=z+(w-16-z)*pose;
            float bottom=y+56*pose,half=y+28*pose;
            lens.rewind();
            lens.moveTo(x,y);
            lens.cubicTo(x,half,a,half,a,bottom);
            lens.lineTo(b,bottom);
            lens.cubicTo(b,half,z,half,z,y);
            fill(blue);
            pen.setShader(wash);
            c.drawPath(lens,pen);
            fill(alpha(blue,Math.round(158*Math.min(1,pose*3))));
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1);
            c.drawPath(lens,pen);
            float step=(b-a)/(focus.count()-1);
            for(Mark m:marks) if(m.inside) {
                float cx=a+(m.middle-focus.first)*step;
                float opacity=pose*Math.min(1,Math.max(0,(Math.min(cx-a,b-cx)-5)/4));
                mark(c,cx,bottom,m.counts,opacity,step<12);
            }
            pin(c,b-a<10 ? (a+b)/2 : a,bottom);
            if(b-a>=10) pin(c,b,bottom);
        }
        pin(c,z-x<10 ? (x+z)/2 : x,y);
        if(z-x>=10) pin(c,z,y);
    }

    /** Keep the selected reports legible while the rest of the request opens around them. */
    private void drawArchive(Canvas c,float w,float d) {
        boolean single=focus.count()==1;
        float half=single ? 0 : Math.min(d/2,Math.max(d*.27f,9*(focus.count()-1)));
        float a=w/2-half,b=w/2+half,step=2*half/Math.max(1,focus.count()-1);
        float unit=d/Math.max(1,total-1),x=16+unit*(focus.first-1),z=16+unit*(focus.last-1);
        float left=a+(x-a)*pose,right=b+(z-b)*pose,top=16,y=top+48*pose,mid=(top+y)/2;
        if(pose>0) {
            lens.rewind();
            lens.moveTo(a,top);
            lens.cubicTo(a,mid,left,mid,left,y);
            if(!single) {
                lens.lineTo(right,y);
                lens.cubicTo(right,mid,b,mid,b,top);
                fill(blue);
                pen.setShader(wash);
                pen.setAlpha(Math.round(255*pose));
                c.drawPath(lens,pen);
            }
            fill(alpha(blue,Math.round(155*pose)));
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1);
            c.drawPath(lens,pen);
            fill(alpha(blue,Math.round(76*pose)));
            c.drawRect(left-(left-16)*pose,y-.5f,right+(w-16-right)*pose,y+.5f,pen);
            for(Mark m:marks) {
                float target=16+(m.middle-1)*unit;
                float cx=target<x ? left-(x-target)*pose : target>z ? right+(target-z)*pose :
                        left+(right-left)*(m.middle-focus.first)/Math.max(1,focus.count()-1);
                float visible=Math.min(1,Math.max(0,(Math.min(Math.abs(cx-left),Math.abs(cx-right))-5)/4));
                if(visible>0) mark(c,cx,y,m.counts,pose*visible*(m.inside ? .85f : .58f),true);
            }
            pin(c,right-left<10 ? (left+right)/2 : left,y);
            if(right-left>=10) pin(c,right,y);
        }
        fill(alpha(blue,134));
        c.drawRect(a,top-.5f,b,top+.5f,pen);
        for(Mark m:marks) if(m.inside) {
            float cx=a+step*(m.middle-focus.first);
            mark(c,cx,top,m.counts,Math.min(1,Math.max(0,(Math.min(cx-a,b-cx)-5)/4)),step<12);
        }
        pin(c,a,top);
        if(!single) pin(c,b,top);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth()/density, d = w-32;
        if (d<=0) return;
        c.save();
        c.scale(density,density);
        if (marked || archiving) {
            if(archiving) drawArchive(c,w,d); else drawMarked(c,w,d);
            c.restore();
            return;
        }
        float opening = 1+Math.min(0,pose), zoom = Math.max(0,pose);
        float y = 5+opening*26, unit = d/Math.max(1,total-1);
        boolean single = focus.first==focus.last;
        float a = single ? w/2 : 16, b = w-a;
        float left = a+(16+unit*(focus.first-1)-a)*zoom;
        float right = b+(16+unit*(focus.last-1)-b)*zoom;
        if (total==1) left=right=w/2;
        lens.rewind();
        float rise = Math.min(13,(y-1)*0.48f);
        lens.moveTo(a,1);
        lens.cubicTo(a,1+rise,left,y-rise,left,y);
        lens.lineTo(right,y);
        lens.cubicTo(right,y-rise,b,1+rise,b,1);
        if (!single) {
            fill(blue);
            pen.setShader(wash);
            c.drawPath(lens,pen);
        }
        fill(alpha(blue,136));
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1);
        c.drawPath(lens,pen);
        if (zoom>0 && right-left<10) {
            float mid=(left+right)*0.5f;
            fill(alpha(blue,Math.round(206*zoom)));
            c.drawRoundRect(mid-1,y-11,mid+1,y+11,1,1,pen);
        }
        fill(alpha(blue,Math.round(72*zoom)));
        c.drawRect(16,y-.5f,w-16,y+.5f,pen);
        for (Mark m:marks) {
            float x, opacity = zoom*.45f;
            if (m.inside) {
                float fraction=(m.middle-focus.first)/(focus.last-focus.first);
                x=left+(right-left)*(0.5f+(fraction-0.5f)*opening);
                opacity = opening*Math.min(1,Math.max(0,(Math.min(x-left,right-x)-4)/2));
            } else {
                if (zoom<=0) continue;
                x=m.middle<focus.first ? left-(focus.first-m.middle)*unit*zoom : right+(m.middle-focus.last)*unit*zoom;
            }
            boolean dense = m.inside ? (right-left)/(focus.count()-1)<12 : unit<12;
            mark(c,x,y,m.counts,opacity,dense);
        }
        pin(c,right-left<10 ? (left+right)*0.5f : left,y);
        if (right-left>=10) pin(c,right,y);
        c.restore();
    }
}

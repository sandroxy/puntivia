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
        if (pose==destination) return;
        motion = ValueAnimator.ofFloat(pose,destination);
        motion.setDuration(pose<0 ? 420 : 380);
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

    @Override protected void onDraw(Canvas c) {
        float w = getWidth()/density, d = w-32;
        if (d<=0) return;
        c.save();
        c.scale(density,density);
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

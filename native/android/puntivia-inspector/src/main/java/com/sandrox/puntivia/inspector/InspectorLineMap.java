package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import java.util.HashSet;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.Layer;

/** The player owns projection. A tolerance change only updates paths and vertex weights. */
final class InspectorLineMap {
    private final Path full=new Path(),rawNodes=new Path(),reduced=new Path(),common=new Path();
    private final Path arriving=new Path(),leaving=new Path(),strip=new Path();
    private final int blue,teal,edge;
    private final float d;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private InspectorTrackLine line,prior;
    private Layer layer=Layer.OVERLAY;
    private int point;
    private long started;
    private boolean dirty=true,rebuild=true;

    InspectorLineMap(InspectorViews u,float density,int edge) {
        this.edge=edge;
        d=density;
        blue=InspectorTrackComparisonPlot.blue(u);
        teal=InspectorTrackPlot.tint(u,InspectorTrackProfile.Filter.SAME);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void display(InspectorTrackLine value,Layer layer,int point) {
        if (line==null || line.groups!=value.groups) {
            if (line==null || line.source!=value.source) invalidate();
            if (!dirty && layer!=Layer.ORIGINAL && (Build.VERSION.SDK_INT<26 || ValueAnimator.areAnimatorsEnabled())) {
                prior=line;
                started=SystemClock.uptimeMillis();
            }
            line=value;
            rebuild=true;
        }
        this.layer=layer;
        this.point=point;
    }

    void invalidate() {
        dirty=true;
        rebuild=true;
        prior=null;
        started=0;
    }

    private long key(Point p,float size) {
        return ((long)Math.round(p.x/(size*d))<<32)|(Math.round(p.y/(size*d))&0xffffffffL);
    }

    private void build(Point[] points) {
        if (dirty) { full.rewind(); rawNodes.rewind(); }
        reduced.rewind(); common.rewind(); arriving.rewind(); leaving.rewind();
        // Bound the mark density, not the observations or the geometry of each segment.
        HashSet<Long> occupied=new HashSet<>();
        if (dirty) {
            for (int[] group : line.source.groups) {
                Point a=points[group[0]];
                full.moveTo(a.x,a.y);
                for (int i : group) {
                    Point p=points[i];
                    if (!a.equals(p)) { full.lineTo(p.x,p.y); a=p; }
                    if (occupied.add(key(p,4))) rawNodes.addCircle(p.x,p.y,2.35f*d,Path.Direction.CW);
                }
            }
            occupied.clear();
        }
        for (int[] group : line.groups) {
            Point b=points[group[0]];
            reduced.moveTo(b.x,b.y);
            for (int i : group) {
                Point p=points[i];
                if (!b.equals(p)) { reduced.lineTo(p.x,p.y); b=p; }
                if (occupied.add(key(p,6))) {
                    Path path=prior!=null && !prior.kept[i] ? arriving : common;
                    path.addCircle(p.x,p.y,3.3f*d,Path.Direction.CW);
                }
            }
        }
        if (prior!=null) {
            for (int[] group : prior.groups) for (int i : group) {
                if (!line.kept[i] && occupied.add(key(points[i],6)))
                    leaving.addCircle(points[i].x,points[i].y,3.3f*d,Path.Direction.CW);
            }
        }
        dirty=false;
        rebuild=false;
    }

    // Never fill a loop, crossing, reversal or broad area as if it were a travelled surface.
    private boolean ribbon(Point[] points,InspectorTrackLine.Span span) {
        Point a=points[span.start],b=points[span.end];
        double dx=(double)b.x-a.x,dy=(double)b.y-a.y,length=Math.hypot(dx,dy);
        if (length<=6*d) return false;
        strip.rewind();
        strip.moveTo(a.x,a.y);
        double last=0,side=0;
        for (int i=span.start+1;i<span.end;i++) {
            if (line.source.rank[i]<0) continue;
            double x=(double)points[i].x-a.x,y=(double)points[i].y-a.y;
            double along=(x*dx+y*dy)/length, offset=(x*dy-y*dx)/length;
            if (along<last || along>length || Math.abs(offset)>Math.min(48*d,length*.5) || side*offset<0) return false;
            last=along;
            if (offset!=0) side=offset;
            strip.lineTo(points[i].x,points[i].y);
        }
        strip.lineTo(b.x,b.y);
        strip.close();
        return true;
    }

    private int tint(int color,int alpha) { return (color&0xffffff)|(alpha<<24); }
    private void stroke(Canvas c,Path path,int color,float size) {
        paint.setStyle(Paint.Style.STROKE); paint.setColor(color); paint.setStrokeWidth(size*d);
        c.drawPath(path,paint);
    }
    private void dot(Canvas c,Point p,float r,int ink) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(ink);
        c.drawCircle(p.x,p.y,r*d,paint);
    }
    private void fill(Canvas c,Path path,int ink) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(ink); c.drawPath(path,paint);
    }
    private void nodes(Canvas c,Path path,float opacity) {
        if (opacity<=0 || path.isEmpty()) return;
        stroke(c,path,tint(edge,Math.round(opacity*255)),2);
        fill(c,path,tint(teal,Math.round(opacity*255)));
    }

    void draw(View view,Canvas c,Point[] points,Path gaps) {
        if (rebuild) build(points);
        if (!line.source.processed) stroke(c,gaps,tint(blue,140),1.5f);
        InspectorTrackLine.Span span=line.spans[point];
        if (layer==Layer.OVERLAY && span!=null && span.skipped>0 && ribbon(points,span))
            fill(c,strip,tint(teal,38));
        if (layer!=Layer.RESULT) {
            stroke(c,full,edge,layer==Layer.ORIGINAL ? 6 : 4.6f);
            stroke(c,full,layer==Layer.ORIGINAL ? blue : tint(blue,199),layer==Layer.ORIGINAL ? 3.4f : 2.3f);
            fill(c,rawNodes,blue);
        }
        if (layer!=Layer.ORIGINAL) {
            stroke(c,reduced,edge,5.8f);
            stroke(c,reduced,teal,3.5f);
            float u=Math.min(1,(SystemClock.uptimeMillis()-started)/240f);
            float f=u*u*(3-2*u);
            nodes(c,common,1);
            nodes(c,arriving,f);
            nodes(c,leaving,1-f);
            if (u<1 && (!arriving.isEmpty() || !leaving.isEmpty())) view.postInvalidateOnAnimation();
            else prior=null;
        }
        if (span!=null && layer!=Layer.ORIGINAL) {
            if (layer==Layer.OVERLAY && span.skipped>0) {
                Point last=null;
                for (int i=span.start+1;i<span.end;i++) {
                    if (line.source.rank[i]<0 || line.kept[i]) continue;
                    Point p=points[i];
                    if (last!=null && Math.hypot(p.x-last.x,p.y-last.y)<5*d) continue;
                    dot(c,p,3.4f,edge); dot(c,p,2.3f,blue);
                    last=p;
                }
            }
            endpoint(c,points[span.start]);
            endpoint(c,points[span.end]);
        }
        if (line.source.rank[point]<0 || (layer==Layer.RESULT && !line.kept[point])) return;
        Point p=points[point];
        int color=layer==Layer.ORIGINAL || !line.kept[point] ? blue : teal;
        dot(c,p,16,tint(color,46)); dot(c,p,8.5f,edge); dot(c,p,7,color); dot(c,p,5,edge); dot(c,p,3,color);
    }

    private void endpoint(Canvas c,Point p) {
        dot(c,p,11,tint(teal,41)); dot(c,p,5.8f,edge); dot(c,p,4.6f,teal); dot(c,p,2,edge);
    }
}

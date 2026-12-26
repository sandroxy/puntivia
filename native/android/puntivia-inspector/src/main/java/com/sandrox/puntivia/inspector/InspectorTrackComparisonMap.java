package com.sandrox.puntivia.inspector;

import android.graphics.*;
import java.util.HashSet;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.*;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Filter;

/** Cache the two alternatives against the existing projection, never against a new SDK map. */
final class InspectorTrackComparisonMap {
    final InspectorTrackProcessing data;
    Layer layer = Layer.OVERLAY;
    int point;
    private final int warm,teal,blue,edge;
    private final float d;
    private final Path retained=new Path(), removed=new Path(), singles=new Path(), holes=new Path();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean dirty=true;

    InspectorTrackComparisonMap(InspectorTrackProcessing data,InspectorViews u,float density,int edge) {
        this.data=data;
        this.edge=edge;
        d=density;
        warm=InspectorTrackPlot.tint(u,Filter.CHANGED);
        teal=InspectorTrackPlot.tint(u,Filter.SAME);
        blue=InspectorTrackComparisonPlot.blue(u);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    void invalidate() { dirty=true; }

    private void build(Point[] projected) {
        retained.rewind(); removed.rewind(); singles.rewind(); holes.rewind();
        // Stationary records stay individually addressable, but share a rendered mark.
        HashSet<Point> excluded=new HashSet<>(), starts=new HashSet<>();
        int last=-1;
        for (int i=0;i<projected.length;i++) {
            Point p=projected[i];
            int a=data.from[i];
            if (a>=0) {
                if (last!=a) retained.moveTo(projected[a].x,projected[a].y);
                if (!p.equals(projected[a])) retained.lineTo(p.x,p.y);
                last=i;
            }
            if (data.before[i]!=null && a!=i-1 && !p.equals(projected[i-1])) {
                removed.moveTo(projected[i-1].x,projected[i-1].y);
                removed.lineTo(p.x,p.y);
            }
            if (data.effects[i].removed()) {
                if (excluded.add(p)) holes.addCircle(p.x,p.y,3.5f*d,Path.Direction.CW);
            } else if (a<0 && starts.add(p)) singles.addCircle(p.x,p.y,2.6f*d,Path.Direction.CW);
        }
        dirty=false;
    }

    private void line(Canvas c,Path path,int color,int alpha,float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(color);
        paint.setAlpha(alpha);
        paint.setStrokeWidth(width*d);
        c.drawPath(path,paint);
    }

    void draw(Canvas c,Point[] projected,Path original,Path gaps) {
        if (dirty) build(projected);
        if (layer!=Layer.RESULT) line(c,gaps,blue,166,1.6f);
        if (layer==Layer.ORIGINAL) {
            line(c,original,edge,255,6);
            line(c,original,blue,255,3.4f);
        } else {
            if (layer==Layer.OVERLAY) {
                line(c,removed,edge,204,4.6f);
                line(c,removed,warm,204,2.3f);
            }
            line(c,retained,edge,255,6);
            line(c,retained,teal,255,3.6f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(teal);
            c.drawPath(singles,paint);
            if (layer==Layer.OVERLAY) {
                line(c,holes,edge,255,3.4f);
                line(c,holes,warm,255,1.8f);
            }
        }
        boolean excluded=data.effects[point].removed();
        if (layer==Layer.RESULT && excluded) return;
        Point p=projected[point];
        int ink=layer==Layer.ORIGINAL ? blue : layer==Layer.OVERLAY && data.effects[point]!=Effect.KEPT ? warm : teal;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ink); paint.setAlpha(48);
        c.drawCircle(p.x,p.y,16*d,paint);
        paint.setColor(edge);
        c.drawCircle(p.x,p.y,8.5f*d,paint);
        paint.setColor(ink); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2*d);
        c.drawCircle(p.x,p.y,6.7f*d,paint);
        if (!excluded || layer==Layer.ORIGINAL) {
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(p.x,p.y,3.8f*d,paint);
        }
    }
}

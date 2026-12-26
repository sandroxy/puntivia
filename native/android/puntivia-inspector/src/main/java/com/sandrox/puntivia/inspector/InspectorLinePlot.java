package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;

/** One clock in two rows. The top row stays fixed as drawing vertices fade out and back in. */
final class InspectorLinePlot {
    private final int blue,teal,canvas;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private InspectorTrackLine line;
    private long started;
    private static final class Mark {
        int raw=-1,vertex=-1;
        float from,to;
        float amount(float t) { return to+(from-to)*(1-t)*(1-t)*(1+2*t); }
    }
    private Mark[] marks;
    private float width;
    InspectorLinePlot(int blue,int teal,int canvas) { this.blue=blue; this.teal=teal; this.canvas=canvas; }
    private float phase() { return Math.min(1,(SystemClock.uptimeMillis()-started)/240f); }
    void display(InspectorTrackLine result) {
        if (line==result || (line!=null && result!=null && line.groups==result.groups)) return;
        boolean same=line!=null && result!=null && line.source==result.source;
        line=result;
        if (!same) { width=0; marks=null; }
        else if (width>0) update(Build.VERSION.SDK_INT<26 || ValueAnimator.areAnimatorsEnabled());
    }

    private int bucket(int i) { return Math.min(marks.length-1,(int)(width*line.source.times[i]/4)); }

    // Group coincident marks only for display. The original row cannot change with tolerance.
    private void update(boolean animate) {
        float t=phase();
        if (!animate) {
            marks=new Mark[(int)(width/4)+1];
            for (int k=0;k<marks.length;k++) marks[k]=new Mark();
            for (int[] group : line.source.groups) for (int i : group) {
                Mark mark=marks[bucket(i)];
                if (mark.raw<0) mark.raw=i;
            }
        }
        for (Mark mark : marks) { mark.from=mark.amount(t); mark.to=0; }
        for (int[] group : line.groups) for (int i : group) {
            Mark mark=marks[bucket(i)];
            if (mark.to==0) { mark.vertex=i; mark.to=1; }
        }
        started=animate ? SystemClock.uptimeMillis() : 0;
    }
    private float x(int i) { return 9+width*(float)line.source.times[i]; }
    private int tint(int color,int alpha) { return (color&0xffffff)|(alpha<<24); }
    private void link(Canvas c,float x,float y,float to,float bottom,int ink,float size) {
        paint.setColor(ink); paint.setStrokeWidth(size); c.drawLine(x,y,to,bottom,paint);
    }
    private void disc(Canvas c,float p,float y,float r,int color) { paint.setColor(color); c.drawCircle(p,y,r,paint); }
    private void light(Canvas c,float p,float y,int color) {
        paint.setColor(Color.WHITE);
        paint.setShader(new RadialGradient(p,y,18,tint(color,66),tint(color,0),Shader.TileMode.CLAMP));
        c.drawCircle(p,y,18,paint);
        paint.setShader(null);
    }
    boolean draw(View view,Canvas c,float width,float density,int point) {
        if (line==null) return false;
        if (this.width!=width || marks==null) { this.width=width; update(false); }
        c.save(); c.scale(density,density);
        float t=phase(),p=x(point),top=18,low=48;
        if (t<1) view.postInvalidateOnAnimation();
        InspectorTrackLine.Span span=line.spans[point];
        if (span!=null) {
            float a=x(span.start),b=x(span.end);
            paint.setColor(Color.WHITE);
            paint.setShader(new LinearGradient(a,top,a,low,tint(blue,14),tint(teal,41),Shader.TileMode.CLAMP));
            c.drawRect(a,top,b,low,paint); paint.setShader(null);
            link(c,a,low,b,low,teal,1.8f);
            light(c,a,low,teal); light(c,b,low,teal);
            link(c,a,top,a,low,tint(teal,115),1); link(c,b,top,b,low,tint(teal,115),1);
        }
        light(c,p,top,blue);
        for (int[] group : line.source.groups) {
            if (group.length>1) {
                float a=x(group[0]),b=x(group[group.length-1]);
                link(c,a,top,b,top,tint(blue,90),1); link(c,a,low,b,low,tint(teal,102),1);
            }
        }
        for (Mark mark : marks) {
            if (mark.raw<0) continue;
            boolean selected=span!=null && span.start<=mark.raw && mark.raw<=span.end;
            disc(c,x(mark.raw),top,selected ? 2.4f : 1.75f,tint(blue,selected ? 255 : 173));
            float amount=mark.amount(t);
            if (amount>0 && mark.vertex>=0)
                disc(c,x(mark.vertex),low,2.65f*(float)Math.sqrt(amount),tint(teal,Math.round(224*amount)));
        }
        if (span!=null) {
            disc(c,x(span.start),low,4.1f,teal); disc(c,x(span.start),low,2.1f,canvas);
            disc(c,x(span.end),low,4.1f,teal); disc(c,x(span.end),low,2.1f,canvas);
        }
        link(c,p,5,p,60,tint(blue,108),1);
        disc(c,p,top,5.4f,blue); disc(c,p,top,3.6f,canvas);
        if (line.source.rank[point]>=0) disc(c,p,top,2,blue);
        c.restore();
        return true;
    }
}

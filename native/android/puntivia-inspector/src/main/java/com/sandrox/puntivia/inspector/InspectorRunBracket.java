package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.List;

/** A vertical bracket indicates membership, not elapsed time. Anchor each node to its timestamp. */
final class InspectorRunBracket extends LinearLayout {
    private final InspectorViews ui;
    private final boolean start,end,independent;
    private final int summary;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final Rect bounds=new Rect();
    private final List<View> times=new ArrayList<>();
    private final List<Integer> colors=new ArrayList<>();
    private final float unit;
    private int focus=-1;
    private float fraction;
    private View label;

    InspectorRunBracket(InspectorViews ui,boolean start,boolean end,boolean independent,int summary) {
        super(ui.context);
        this.ui=ui;
        this.start=start;
        this.end=end;
        this.independent=independent;
        this.summary=summary;
        unit=getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }
    void clearNodes() { times.clear(); colors.clear(); focus=-1; }
    void node(View anchor,int ink,boolean highlighted) {
        if(highlighted) focus=times.size();
        times.add(anchor);
        colors.add(ink);
    }
    void progress(float value) { fraction=value;invalidate(); }
    void summary(View v) { label=v; }
    private float middle(View anchor) {
        anchor.getDrawingRect(bounds);
        offsetDescendantRectToMyCoords(anchor,bounds);
        return bounds.exactCenterY();
    }
    private void tone(int color,float alpha) {
        paint.setColor(color);
        paint.setAlpha(Math.round(Color.alpha(color)*alpha));
    }
    private void dot(Canvas c,float x,float y,int ink,float amount,boolean large) {
        paint.setStyle(Paint.Style.FILL);
        if(large) {
            tone(ink,.085f*amount); c.drawCircle(x,y,unit*10,paint);
            tone(ink,.16f*amount); c.drawCircle(x,y,unit*6,paint);
        }
        tone(ink,amount);
        c.drawCircle(x,y,(large ? 3.6f : 2.8f)*unit,paint);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float x=14*unit,y=middle(label),top=12*unit,bottom=getHeight()-top,bend=6*unit;
        if(fraction>0) {
            paint.setStyle(Paint.Style.FILL);
            tone(InspectorRequestDistribution.blue(ui),(ui.dark ? .074f : .047f)*fraction);
            c.drawRoundRect(0,2*unit,getWidth(),getHeight()-2*unit,16*unit,16*unit,paint);
        }
        if(independent) {
            paint.setStyle(Paint.Style.STROKE);
            tone(summary,1);paint.setStrokeWidth(1.6f*unit);
            path.reset();path.moveTo(x,y-bend);path.lineTo(x+bend,y);path.lineTo(x,y+bend);path.lineTo(x-bend,y);path.close();
            c.drawPath(path,paint);
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(unit*1.45f);
        tone(ui.sub,.43f+.17f*fraction);
        path.reset();
        if(start) {
            path.moveTo(x+bend,top);
            path.quadTo(x,top,x,top+bend);
        } else {
            path.moveTo(x,top);path.lineTo(x,top+unit*2);path.moveTo(x,top+bend);
        }
        path.lineTo(x,bottom-bend);
        if(end) path.quadTo(x,bottom,x+bend,bottom);
        else { path.moveTo(x,bottom-unit*2);path.lineTo(x,bottom); }
        c.drawPath(path,paint);
        float anchor=y;
        if(fraction>0) for(int i=0;i<times.size();i++) {
            float target=middle(times.get(i));
            if(i==focus) anchor=y+(target-y)*fraction;
            else if(target<bottom) dot(c,x,target,colors.get(i),fraction,colors.get(i)!=ui.sub);
        }
        if(focus>=0 || fraction<1) dot(c,x,Math.min(bottom-bend,anchor),summary,focus>=0 ? 1 : 1-fraction,summary!=ui.sub);
    }
}

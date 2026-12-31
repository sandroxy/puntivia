package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Every lane keeps the same x coordinates as the service axis, including sub-pixel intervals. */
final class InspectorServiceRail extends View {
    private final InspectorServiceRun run;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final InspectorViews ui;
    private final float unit;
    private final int row;
    private final int ink;
    private float folded;

    InspectorServiceRail(InspectorViews ui,InspectorServiceRun run,int row,int ink) {
        super(ui.context);
        this.ui=ui;
        this.run=run;
        this.row=row;
        this.ink=ink;
        unit=getResources().getDisplayMetrics().density;
        paint.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void fold(float progress) { folded=progress;invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        boolean axis=row<0;
        float length=Math.max(0,getWidth()-10*unit);
        canvas.translate(5*unit,getHeight()/2f);
        stroke(canvas,0,length,axis ? 3 : 1,ui.sub,axis ? .34f : .20f);
        paint.setStrokeWidth(1.3f*unit);
        paint.setAlpha(axis ? 160 : 72);
        float cap=(axis ? 5.5f : 3)*unit;
        canvas.drawLine(0,-cap,0,cap,paint);
        canvas.drawLine(length,-cap,length,cap,paint);
        if(axis && folded>0 && run.requests.size()>1) {
            int first=(run.current/6)*6;
            for(int i=first;i<Math.min(first+6,run.requests.size());i++) {
                if(i!=run.current) interval(canvas,length,i,ui.sub,.32f*folded,false);
            }
        }
        interval(canvas,length,axis ? run.current : row,ink,1,axis);
    }
    private void interval(Canvas canvas,float length,int index,int color,float alpha,boolean axis) {
        InspectorServiceRun.Span span=run.span(run.requests.get(index));
        if(span==null) return;
        float a=span.from*length,b=span.to*length;
        stroke(canvas,a,b,14,color,.045f*alpha);
        stroke(canvas,a,b,9,color,.12f*alpha);
        stroke(canvas,a,b,5,color,.22f*alpha);
        stroke(canvas,a,b,axis ? 3.5f : 2.5f,color,alpha);
        float r=(axis ? 3.6f : 2.4f)*unit;
        canvas.drawCircle(a,0,r,paint);
        canvas.drawCircle(b,0,r,paint);
        if(axis) {
            paint.setColor(0xffffffff);
            canvas.drawCircle(a,0,r-2*unit,paint);
            canvas.drawCircle(b,0,r-2*unit,paint);
        }
    }
    private void stroke(Canvas canvas,float x,float end,float width,int color,float alpha) {
        paint.setColor(color);
        paint.setAlpha(Math.round(255*alpha));
        paint.setStrokeWidth(width*unit);
        canvas.drawLine(x,0,end,0,paint);
    }
}

package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;

/** Static, unscaled registration dots behind the sketch. All ink is independent of the map SDK. */
final class InspectorRecordingMarks extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line=new Path();
    private final InspectorViews ui;
    private final int ink;
    private final RadialGradient wash;
    private final boolean timeline;
    private InspectorRecordingPreview preview;

    InspectorRecordingMarks(InspectorViews ui,boolean timeline) {
        super(ui.context);
        this.timeline=timeline;
        this.ui=ui;
        ink=ui.dark ? 0xff9aeaf3 : 0xff006878;
        wash=new RadialGradient(0,0,43,ui.dark ? 0x2239cadf : 0x1f43b4bd,ui.dark ? 0x0039cadf : 0x0043b4bd,
                Shader.TileMode.CLAMP);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void display(InspectorRecordingPreview value) {
        preview=value;
        line.reset();
        if (preview!=null && !timeline) {
            for(int i=0;i<preview.points();i++) {
                if(preview.starts(i)) line.moveTo(x(i),y(i)); else line.lineTo(x(i),y(i));
            }
        }
        invalidate();
    }

    private float x(int i) { return preview.x(i)*0.5f-40; }
    private float y(int i) { return preview.y(i)*0.5f-30; }

    @Override protected void onDraw(Canvas canvas) {
        if (preview==null) return;
        float density=getResources().getDisplayMetrics().density;
        canvas.save();
        canvas.scale(density,density);
        float width=getWidth()/density, height=getHeight()/density;
        if (timeline) ticks(canvas,width,height);
        else {
            float scale=Math.min((width-14)/80,(height-14)/60);
            canvas.translate(width/2,height/2);
            canvas.scale(scale,scale);
            sketch(canvas);
        }
        canvas.restore();
    }

    private void sketch(Canvas c) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ui.sub);
        paint.setAlpha(61);
        for(int i=-4;i<=4;i++) for(int j=-3;j<=3;j++)
            c.drawCircle(i*10,j*10,i==0 || j==0 ? .85f : .63f,paint);
        paint.setColor(ui.sub);
        if (preview.points()==0) { c.drawRoundRect(-7,-1,7,1,1,1,paint); return; }
        paint.setShader(wash);
        c.drawCircle(0,0,43,paint);
        paint.setShader(null);
        paint.setColor(ink);
        int last=preview.points()-1;
        for(int i=0;i<=last;i++) if (preview.starts(i) && (i==last || preview.starts(i+1)))
            c.drawCircle(x(i),y(i),1.8f,paint);
        paint.setStyle(Paint.Style.STROKE);
        if(ui.dark) {
            paint.setColor(0x2639cadf);
            paint.setStrokeWidth(5);
            c.drawPath(line,paint);
        }
        paint.setColor(ink);
        paint.setStrokeWidth(1.85f);
        c.drawPath(line,paint);
        float a=x(0), b=y(0), u=x(last), v=y(last);
        paint.setStyle(Paint.Style.FILL);
        if(Math.hypot(a-u,b-v)<10) {
            paint.setAlpha(33);
            c.drawCircle(a,b,7,paint);
            paint.setColor(ui.canvas);
            c.drawCircle(a,b,4.7f,paint);
            paint.setColor(ink);
            c.drawCircle(a,b,3.35f,paint);
        } else {
            paint.setColor(ui.canvas);
            c.drawCircle(a,b,4,paint);
            paint.setColor(ink);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            c.drawCircle(a,b,3.8f,paint);
            paint.setColor(ui.canvas);
            c.drawRoundRect(u-3.7f,v-3.7f,u+3.7f,v+3.7f,1.6f,1.6f,paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ink);
            c.drawRoundRect(u-3.7f,v-3.7f,u+3.7f,v+3.7f,1.6f,1.6f,paint);
        }
    }

    private void ticks(Canvas c,float width,float height) {
        int n=InspectorRecordingPreview.BINS;
        float unit=width/n,y=height*.55f,start=-1,cross=-10;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ui.sub);
        paint.setAlpha(82);
        c.drawRect(0,y-.4f,width,y+.4f,paint);
        for(int i=0;i<n;i++) {
            float x=(i+.5f)*unit;
            int flags=preview.data[2*i]&255,a=flags&63,d=preview.data[2*i+1]&255;
            paint.setStrokeWidth(Math.min(1.75f,unit*.59f));
            if ((flags&InspectorRecordingPreview.PAUSE)!=0) {
                if (start<0) start=i*unit;
                if (i+1==n || preview.data[(i+1)*2]>=0) {
                    float end=(i+1)*unit;
                    paint.setColor(ui.sub);
                    paint.setAlpha(26);
                    c.drawRoundRect(start,y-8,end,y+8,2,2,paint);
                    if(end-start>=10) {
                        paint.setAlpha(199);
                        float mid=(start+end)/2;
                        c.drawLine(mid-1.45f,y-2.7f,mid-1.45f,y+2.7f,paint);
                        c.drawLine(mid+1.45f,y-2.7f,mid+1.45f,y+2.7f,paint);
                    }
                    start=-1;
                }
            }
            if(a>0) {
                paint.setColor(ink);
                boolean dense=i>0 && i+1<n && (preview.data[2*i-2]&63)>0 && (preview.data[2*i+2]&63)>0;
                if (dense) paint.setStrokeWidth(Math.min(1.35f,unit*.48f));
                float top=y-6.7f-.8f*(float)(Math.log1p(a)/Math.log(2));
                c.drawLine(x,y-1.3f,x,top,paint);
                if(!dense && unit>=3) c.drawCircle(x,top,1.15f,paint);
            }
            if(d>0) {
                paint.setColor(InspectorOptics.etch(ui));
                c.drawLine(x,y+1.4f,x,y+4.7f+.51f*(float)(Math.log1p(d)/Math.log(2)),paint);
            }
            if ((flags&InspectorRecordingPreview.ERROR)!=0 && x-cross>=7) {
                paint.setColor(ui.bad);
                paint.setStrokeWidth(1.4f);
                c.drawLine(x-1.8f,y-2,x+1.8f,y+2,paint);
                c.drawLine(x-1.8f,y+2,x+1.8f,y-2,paint);
                cross=x;
            }
        }
    }
}

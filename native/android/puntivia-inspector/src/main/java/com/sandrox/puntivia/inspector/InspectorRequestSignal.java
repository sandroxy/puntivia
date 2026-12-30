package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;

/** A single report sits inside a known lifetime. Separate sides show adopted and rejected receipts. */
final class InspectorRequestSignal extends View {
    final int used, skipped, error;
    private final InspectorViews ui;
    private final boolean compact;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final Shader upper, lower;
    private Shader beam;
    private InspectorRequestReading.Card card;

    InspectorRequestSignal(InspectorViews ui, boolean compact) {
        super(ui.context);
        this.ui=ui;
        this.compact=compact;
        density=getResources().getDisplayMetrics().density;
        used=ui.dark ? 0xff89dfc1 : 0xff126b59;
        skipped=ui.dark ? 0xfff3b377 : 0xff914807;
        error=ui.dark ? 0xffff9084 : 0xffa12f31;
        upper=fade(used,0,-10);
        lower=fade(skipped,0,10);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    private Shader fade(int color, float x, float y) {
        return new LinearGradient(0,0,x,y,(color & 0xffffff)|0x44000000,color,Shader.TileMode.CLAMP);
    }
    private float low,high;
    void display(InspectorRequestReading.Card value, Long from, Long until) {
        low=value.timing==null || from==null ? 0 : (float)value.timing.fraction(from);
        high=value.timing==null || until==null ? 1 : (float)value.timing.fraction(until);
        card=value;
        beam=null;
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) { beam=null; }
    @Override protected void onDraw(Canvas c) {
        if (card==null || getWidth()<density*24) return;
        float width=getWidth()/density;
        c.save();
        c.translate(0,getHeight()*.5f);
        c.scale(density,density);
        if ((low>0 || high<1) && high>low && (!compact || card.arrival!=null)) {
            float edge=compact ? 4 : 0, extent=width-2*edge, h=compact ? 8 : 15;
            float start=edge+low*extent, end=edge+high*extent;
            int blue=ui.dark ? 0xff92caee : 0xff2c6684;
            ink.setColor(InspectorHistoryRail.tint(blue,34));
            c.drawRoundRect(start,-h,end,h,3,3,ink);
            ink.setColor(InspectorHistoryRail.tint(blue,144));
            if (low>0) c.drawRect(start-.6f,-h,start+.6f,h,ink);
            if (high<1) c.drawRect(end-.6f,-h,end+.6f,h,ink);
        }
        ink.setColor(ui.outline);
        if (compact) {
            if (card.arrival!=null) {
                int color=card.accepted>0 ? used : card.discarded>0 ? skipped : error;
                float x=4+(width-8)*card.arrival.floatValue();
                c.drawRect(4,-.5f,width-4,.5f,ink);
                if (beam==null) beam=fade(color,x,0);
                ink.setShader(beam);
                c.drawRect(4,-.65f,x,.65f,ink);
                ink.setShader(null);
                ink.setColor(color);
                ink.setAlpha(31);
                c.drawCircle(x,0,7,ink);
                ink.setColor(color);
                c.drawCircle(x,0,3.3f,ink);
                ink.setColor(ui.canvas);
                c.drawCircle(x,0,1.25f,ink);
            }
        } else {
            float step=width/InspectorRecordingPreview.BINS;
            c.drawRect(0,-.5f,width,.5f,ink);
            for (int i=0;i<InspectorRecordingPreview.BINS;i++) {
                int flags=card.preview.data[2*i]&255;
                float x=(i+.5f)*step;
                pulse(c,x,step,flags&63,-1,used,upper);
                pulse(c,x,step,card.preview.data[2*i+1]&255,1,skipped,lower);
                if ((flags&InspectorRecordingPreview.ERROR)!=0) {
                    ink.setColor(error);
                    c.drawCircle(x,0,2,ink);
                }
            }
        }
        c.restore();
    }
    private void pulse(Canvas c,float x,float step,int count,int side,int color,Shader gradient) {
        if (count==0) return;
        float h=Math.min(13,4.2f+2*(float)(Math.log1p(count)/Math.log(2)));
        float radius=Math.min(1.5f,step*.38f), tip=side*(h+1);
        ink.setColor(color);
        ink.setShader(gradient);
        c.drawRoundRect(x-radius,Math.min(tip,side),x+radius,Math.max(tip,side),radius,radius,ink);
        ink.setShader(null);
        if (step>3.8f) c.drawCircle(x,tip-side,1.35f,ink);
    }
}

package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Project the two ends of one subscription onto the full recording's wall clock. */
final class InspectorCaptureRibbon extends View {
    private final InspectorCaptureLinks capture;
    private final int index,blue,muted;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path veil=new Path();
    private final Shader wash,glow;
    private float progress=1;
    private ValueAnimator motion;
    private boolean animate;

    InspectorCaptureRibbon(InspectorViews ui, InspectorCaptureLinks capture,int index,boolean animate) {
        super(ui.context);
        this.capture=capture;
        this.index=index;
        this.animate=animate;
        blue=InspectorRequestDistribution.blue(ui);
        muted=ui.sub;
        wash=new LinearGradient(0,10,0,40,alpha(blue,61),alpha(blue,6),Shader.TileMode.CLAMP);
        glow=new RadialGradient(0,40,8,alpha(blue,122),alpha(blue,0),Shader.TileMode.CLAMP);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private static int alpha(int c,int a) { return (c&0xffffff)|(a<<24); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if(!animate) return;
        animate=false;
        motion=ValueAnimator.ofFloat(0,1);
        motion.setDuration(480);
        motion.setInterpolator(new DecelerateInterpolator());
        motion.addUpdateListener(a->{progress=a.getAnimatedFraction();invalidate();});
        motion.start();
    }
    @Override protected void onDetachedFromWindow() {
        if(motion!=null) { motion.cancel(); motion=null; progress=1; }
        super.onDetachedFromWindow();
    }

    private float x(long time,float width) {
        return 8+width*(time-capture.item.started)/(capture.item.updated-capture.item.started);
    }

    @Override protected void onDraw(Canvas c) {
        float d=getResources().getDisplayMetrics().density,w=getWidth()/d-16;
        if(w<=0 || !capture.drawable()) return;
        InspectorCaptureLinks.Part part=capture.parts.get(index);
        float left=8+(x(part.start,w)-8)*progress, right=8+w+(x(part.end,w)-8-w)*progress;
        c.save();
        c.scale(d,d);
        veil.rewind();
        veil.moveTo(8,40);
        veil.cubicTo(8,24,left,26,left,10);
        veil.lineTo(right,10);
        veil.cubicTo(right,26,8+w,24,8+w,40);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blue);
        paint.setShader(wash);
        c.drawPath(veil,paint);
        paint.setShader(null);
        paint.setColor(alpha(blue,133));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        c.drawPath(veil,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(muted,Math.round(92*progress)));
        for(InspectorCaptureLinks.Part p:capture.parts) {
            if(p==part) continue;
            float start=x(p.start,w), width=x(p.end,w)-start,gap=Math.min(1.4f,width/4);
            c.drawRoundRect(start+gap,7,start+gap+Math.max(1,width-2*gap),13,3,3,paint);
        }
        paint.setColor(blue);
        c.drawRoundRect(left,6,Math.max(left+1,right),14,4,4,paint);
        paint.setColor(alpha(blue,112));
        c.drawRect(8,39.5f,8+w,40.5f,paint);
        paint.setColor(blue);
        c.translate(8,0);
        for(int i=0;i<2;i++) {
            paint.setShader(glow);
            c.drawCircle(0,40,8,paint);
            paint.setShader(null);
            c.drawCircle(0,40,3.2f,paint);
            c.translate(w,0);
        }
        c.restore();
    }
}

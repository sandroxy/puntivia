package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** The compact and full views share a clock. The selected subset is painted over the retained signal. */
final class InspectorRequestDistribution extends View {
    private final InspectorRequestEvidence evidence;
    private final boolean compact;
    private final InspectorViews ui;
    private final float d;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int used,skipped,error,blue;
    private final Shader upper,lower,topLight,bottomLight,window,marker;
    private boolean unfold;
    private final boolean connected;
    private ValueAnimator opening;
    private float progress=1;

    InspectorRequestDistribution(InspectorViews ui, InspectorRequestEvidence evidence,boolean compact,boolean unfold,boolean connected) {
        super(ui.context);
        this.ui=ui;
        this.evidence=evidence;
        this.compact=compact;
        this.unfold=unfold;
        this.connected=connected;
        d=getResources().getDisplayMetrics().density;
        used=ui.dark ? 0xff89dfc1 : 0xff126b59;
        skipped=ui.dark ? 0xfff3b377 : 0xff914807;
        error=ui.dark ? 0xffff9084 : 0xffa12f31;
        blue=blue(ui);
        upper=gradient(used,-1);
        lower=gradient(skipped,1);
        topLight=glow(used);
        bottomLight=glow(skipped);
        window=new LinearGradient(0,-39,0,39,new int[]{alpha(blue,13),alpha(blue,54),alpha(blue,13)},null,Shader.TileMode.CLAMP);
        marker=new LinearGradient(-7,0,7,0,new int[]{alpha(blue,0),alpha(blue,61),alpha(blue,0)},null,Shader.TileMode.CLAMP);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    static int blue(InspectorViews ui) { return ui.dark ? 0xff97d7ff : 0xff286589; }
    private static int alpha(int rgb,int a) { return (rgb & 0xffffff)|(a<<24); }
    private static Shader gradient(int color,int sign) {
        return new LinearGradient(0,0,0,sign,alpha(color,82),color,Shader.TileMode.CLAMP);
    }
    private static Shader glow(int color) {
        return new RadialGradient(0,0,7,alpha(color,64),alpha(color,0),Shader.TileMode.CLAMP);
    }
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if(!unfold) return;
        unfold=false;
        progress=0;
        opening=ValueAnimator.ofFloat(0,1);
        opening.setDuration(380);
        opening.setInterpolator(new DecelerateInterpolator());
        opening.addUpdateListener(animation -> {
            progress=animation.getAnimatedFraction();
            invalidate();
        });
        opening.start();
    }
    @Override protected void onDetachedFromWindow() {
        if(opening!=null) {
            opening.cancel();
            opening=null;
            progress=1;
        }
        super.onDetachedFromWindow();
    }
    @Override protected void onDraw(Canvas c) {
        float width=getWidth()/d-16, mid=getHeight()/(2*d);
        if(width<=0) return;
        c.save();
        float right=width;
        width*=.67f+.33f*progress;
        float pivot=evidence.focus==null ? 0 : evidence.focus.floatValue();
        float origin=8+(right-width)*pivot;
        if(connected) {
            paint.setColor(alpha(blue,138));
            c.drawRect(0,(mid-.5f)*d,origin*d,(mid+.5f)*d,paint);
        }
        c.translate(origin*d,mid*d);
        c.scale(d,d);
        mid*=.42f+.58f*progress;
        InspectorHistoryFilter f=evidence.link.filter;
        boolean selected=!compact && evidence.link.narrowed();
        if(selected && evidence.end>evidence.start) {
            float a=f.from==null ? 0 : width*(float)evidence.fraction(f.from);
            float b=f.until==null ? width : width*(float)evidence.fraction(f.until);
            if(b>a && (a>0 || b<width)) {
                paint.setShader(window);
                c.drawRoundRect(a,3-mid,Math.max(a+1,b),mid-3,4,4,paint);
                paint.setShader(null);
                paint.setColor(alpha(blue,138));
                if(a>0)c.drawRect(a-.5f,3-mid,a+.5f,mid-3,paint);
                if(b<width)c.drawRect(b-.5f,3-mid,b+.5f,mid-3,paint);
            }
        }
        paint.setColor(ui.outline);
        c.drawRect(0,-.5f,width,.5f,paint);
        float step=width/evidence.bins.length;
        for(int i=0;i<evidence.bins.length;i++) {
            if(!compact && i%8==0) {
                paint.setColor(ui.outline);
                c.drawRect(i*step-.5f,-4,i*step+.5f,4,paint);
            }
            if(evidence.bins[i].count()==0)continue;
            float x=(i+.5f)*step;
            drawBin(c,x,step,evidence.bins[i],selected ? 59 : 255);
            if(selected) drawBin(c,x,step,evidence.matches[i],255);
        }
        if(evidence.focus!=null) {
            c.translate(evidence.focus.floatValue()*width,0);
            paint.setColor(blue);
            paint.setShader(marker);
            c.drawRect(-7,2-mid,7,mid-2,paint);
            paint.setShader(null);
            float gap=Math.min(mid-3,compact ? 6 : 10);
            c.drawRect(-.8f,2-mid,.8f,-gap,paint);
            c.drawRect(-.8f,gap,.8f,mid-2,paint);
            c.drawCircle(0,0,compact ? 4.5f : 5.4f,paint);
            paint.setColor(ui.surface);
            c.drawCircle(0,0,compact ? 3.2f : 3.8f,paint);
            paint.setColor("accepted".equals(evidence.anchorKind) ? used
                    : "discarded".equals(evidence.anchorKind) ? skipped : error);
            c.drawCircle(0,0,compact ? 1.95f : 2.45f,paint);
        }
        c.restore();
    }

    private void drawBin(Canvas c,float x,float step,InspectorRequestEvidence.Bin bin,int opacity) {
        paint.setAlpha(opacity);
        float w=Math.min(compact ? 2.4f : 3.6f,step*.74f);
        if(bin.used>0) pulse(c,x,w,bin.used,-1,upper,topLight);
        if(bin.skipped>0) pulse(c,x,w,bin.skipped,1,lower,bottomLight);
        if(bin.errors>0) {
            paint.setColor(alpha(error,opacity));
            c.drawCircle(x,0,Math.min(2.6f,step*.47f),paint);
        }
    }
    private void pulse(Canvas c,float x,float w,int count,int sign,Shader fill,Shader glow) {
        float h=(float)Math.min(33,5+5.2*Math.log1p(count)/Math.log(2))*(compact ? .39f : .39f+.61f*progress);
        float tip=sign*(h+1);
        c.save();
        c.translate(x,0);
        c.scale(1,h+1);
        paint.setShader(fill);
        c.drawRoundRect(-w/2,Math.min(tip,sign)/(h+1),w/2,Math.max(tip,sign)/(h+1),w/2,w/(2*(h+1)),paint);
        c.restore();
        if(!compact) {
            c.save();
            c.translate(x,tip-sign*w/2);
            paint.setShader(glow);
            c.drawCircle(0,0,7,paint);
            c.restore();
        }
        paint.setShader(null);
    }
}

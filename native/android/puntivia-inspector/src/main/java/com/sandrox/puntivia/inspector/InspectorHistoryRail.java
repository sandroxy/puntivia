package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorHistoryActivity.*;

/** Day overview or expanded selection, with both layers on the same elapsed-time axis. */
final class InspectorHistoryRail extends View {
    private final InspectorViews ui;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int green, blue;
    private final float density;
    private final Consumer<Span> change;
    private Strip strip;
    private Span selection;
    private float startX,startY;
    private boolean left,dragging;
    private Shader light;

    InspectorHistoryRail(InspectorViews ui, Strip strip, Consumer<Span> change) {
        super(ui.context);
        this.ui=ui;
        this.strip=strip;
        this.change=change;
        density=getResources().getDisplayMetrics().density;
        green=ui.dark ? 0xff89dfc1 : 0xff126b59;
        blue=ui.dark ? 0xff92caee : 0xff2c6684;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setMinimumHeight(ui.dp(change==null ? 34 : 64));
        if (change!=null) setTag("puntivia.historyBrush");
    }
    void select(Strip strip, Span selection) {
        this.strip=strip;
        this.selection=selection;
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        float half=h/(2*density)-3;
        light=new LinearGradient(0,-half,0,half,new int[]{tint(blue,8),tint(blue,54),tint(blue,8)},null,Shader.TileMode.CLAMP);
    }
    static int tint(int color,int alpha) { return (color & 0xffffff)|(alpha<<24); }

    @Override protected void onDraw(Canvas c) {
        if (strip==null) return;
        float width=getWidth()/density-16, y=getHeight()/(2*density), w=width/BINS;
        if(width<=0 || y<=3) return;
        float a=0,b=width;
        c.save();
        c.translate(8*density,y*density);
        c.scale(density,density);
        if(selection!=null) {
            a=(float)strip.bounds.fraction(selection.from)*width;
            b=(float)strip.bounds.fraction(selection.until)*width;
            ink.setColor(Color.WHITE);
            ink.setShader(light);
            c.drawRoundRect(a,3-y,Math.max(b,a+1),y-3,5,5,ink);
            ink.setShader(null);
        }
        ink.setColor(tint(ui.sub,76));
        for(int i=0;i<=24;i++) {
            float x=i*width/24, h=i%6==0 ? 6 : 2;
            c.drawRect(x-.4f,-h,x+.4f,h,ink);
        }
        ink.setColor(ui.outline);
        c.drawRect(0,-.4f,width,.4f,ink);
        for(int i=0;i<BINS;i++) {
            float x=i*w;
            boolean dim=x+w<a || x>b;
            if (strip.active[i]) {
                ink.setColor(tint(blue,dim ? 58 : 166));
                c.drawRect(x,-1.7f,x+w+.4f,1.7f,ink);
                if ((i==0 || !strip.active[i-1]) && (i==BINS-1 || !strip.active[i+1])) {
                    ink.setColor(tint(blue,dim ? 74 : 212));
                    c.drawCircle(x+w/2,0,2.4f,ink);
                }
            }
            int count=strip.counts[i];
            if(count>0) {
                float h=3+(change==null ? 9 : 21)*Math.min(1,(float)(Math.log1p(count)/Math.log(2))/8);
                ink.setColor(tint(green,dim ? 9 : 26));
                c.drawRoundRect(x-w*.35f,-h-2,x+w*1.35f,h+2,2,2,ink);
                ink.setColor(tint(green,dim ? 79 : 224));
                float widthOfMark=Math.max(1.5f,w*.8f), center=x+w/2;
                c.drawRoundRect(center-widthOfMark/2,-h,center+widthOfMark/2,h,1,1,ink);
                if ((i==0 || strip.counts[i-1]==0) && (i==BINS-1 || strip.counts[i+1]==0)) {
                    ink.setColor(tint(green,dim ? 14 : 36));
                    c.drawCircle(center,0,5.5f,ink);
                    ink.setColor(tint(green,dim ? 96 : 255));
                    c.drawCircle(center,0,2.5f,ink);
                    ink.setColor(tint(ui.surface,dim ? 110 : 236));
                    c.drawCircle(center,0,1,ink);
                }
            }
        }
        if(change!=null) {
            float gap=Math.max(0,(12-(b-a))/2);
            handle(c,a,y,-gap);
            handle(c,b,y,gap);
        }
        c.restore();
    }
    private void handle(Canvas c,float x,float y,float offset) {
        ink.setColor(tint(blue,36));
        c.drawRoundRect(x-5,7-y,x+5,y-7,5,5,ink);
        ink.setColor(blue);
        c.drawRoundRect(x-1,7-y,x+1,y-7,1,1,ink);
        x+=offset;
        c.drawRoundRect(x-5,-6,x+5,6,5,5,ink);
        ink.setColor(ui.surface);
        c.drawRoundRect(x-1,-3,x+1,3,1,1,ink);
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(change==null || selection==null) return false;
        float x=event.getX(), y=event.getY(), width=Math.max(1,getWidth()-16*density);
        Span bounds=strip.bounds;
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX=x; startY=y; dragging=false;
                left=x-8*density < width*(bounds.fraction(selection.from)+bounds.fraction(selection.until))*.5;
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!dragging) {
                    if(Math.abs(x-startX)<3*density || Math.abs(y-startY)>Math.abs(x-startX)) return true;
                    dragging=true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            case MotionEvent.ACTION_UP:
                if(!dragging && Math.abs(y-startY)>Math.max(3*density,Math.abs(x-startX))) return true;
                break;
            default: return true;
        }
        double fraction=Math.max(0,Math.min(1,(x-8*density)/width));
        long unit=bounds.snap();
        long next=bounds.from+Math.round(fraction*(bounds.until-bounds.from)/unit)*unit;
        Span updated=selection.adjust(left,Math.min(bounds.until,next),bounds.unit());
        if (selection.from!=updated.from || selection.until!=updated.until) change.accept(updated);
        return true;
    }
}

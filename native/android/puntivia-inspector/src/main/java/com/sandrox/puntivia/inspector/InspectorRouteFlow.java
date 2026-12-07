package com.sandrox.puntivia.inspector;

import android.view.View;
import android.view.ViewGroup;

/** Packs the complete journey without forcing transit legs into equal-width grid cells. */
final class InspectorRouteFlow extends ViewGroup {
    private final int gap;
    InspectorRouteFlow(InspectorViews ui) { super(ui.context); gap=ui.dp(6); }
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int width=MeasureSpec.getSize(widthSpec),x=0,y=0,line=0;
        for(int i=0;i<getChildCount();i++) {
            View child=getChildAt(i);child.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.AT_MOST),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
            if(x>0&&x+child.getMeasuredWidth()>width){x=0;y+=line+gap;line=0;}
            x+=child.getMeasuredWidth()+gap;line=Math.max(line,child.getMeasuredHeight());
        }
        setMeasuredDimension(width,resolveSize(y+line,heightSpec));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
        int x=0,y=0,line=0,width=right-left;
        for(int i=0;i<getChildCount();i++) {
            View child=getChildAt(i);int w=child.getMeasuredWidth(),h=child.getMeasuredHeight();
            if(x>0&&x+w>width){x=0;y+=line+gap;line=0;}
            child.layout(x,y,x+w,y+h);x+=w+gap;line=Math.max(line,h);
        }
    }
}

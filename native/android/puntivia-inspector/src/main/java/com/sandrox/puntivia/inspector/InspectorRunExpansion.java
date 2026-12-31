package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.widget.ScrollView;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import java.util.List;

/** Unfold from the service clock without rescaling text, timestamps or the x axis of the lanes. */
final class InspectorRunExpansion implements View.OnAttachStateChangeListener {
    private final LinearLayout content;
    private final View arrow;
    private final InspectorServiceRail axis;
    private final List<View> tracks;
    private final ValueAnimator animation=ValueAnimator.ofFloat(0,1);
    private float progress;
    private boolean expanded;
    private int fullHeight;
    private final ScrollView scroll;
    private int startY,targetY,lastY;
    private float origin;

    InspectorRunExpansion(LinearLayout content,View arrow,InspectorServiceRail axis,List<View> tracks,InspectorToolSurface surface) {
        this.content=content;
        scroll=surface==null ? null : surface.scroll;
        this.arrow=arrow;
        this.axis=axis;
        this.tracks=tracks;
        expanded=content.getVisibility()==View.VISIBLE;
        progress=expanded ? 1 : 0;
        animation.setInterpolator(new PathInterpolator(.32f,0,.18f,1));
        animation.addUpdateListener(frame->display((float)frame.getAnimatedValue()));
        content.addOnAttachStateChangeListener(this);
    }
    void show(boolean visible) {
        expanded=visible;
        animation.cancel();
        int width=((View)content.getParent()).getWidth();
        if(width==0 || !content.isAttachedToWindow()) {
            display(expanded ? 1 : 0);
            return;
        }
        content.setVisibility(View.VISIBLE);
        ViewGroup parent=(ViewGroup)content.getParent();
        width-=parent.getPaddingLeft()+parent.getPaddingRight();
        content.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        fullHeight=content.getMeasuredHeight();
        if(expanded && scroll!=null) {
            Rect bounds=new Rect();
            parent.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(parent,bounds);
            startY=lastY=scroll.getScrollY();
            // Journal brackets have their own inset. A second inset exposes the bottom of the preceding date.
            targetY=parent instanceof InspectorRunBracket ? bounds.top
                    : Math.max(0,bounds.top-scroll.getChildAt(0).getPaddingTop());
            origin=progress;
        }
        if(Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) {
            display(expanded ? 1 : 0);
            if(expanded && scroll!=null) content.post(()->{
                if(content.isAttachedToWindow() && expanded) scroll.scrollTo(0,targetY);
            });
            return;
        }
        animation.setFloatValues(progress,expanded ? 1 : 0);
        animation.setDuration(Math.max(1,Math.round(330*(expanded ? 1-progress : progress))));
        animation.start();
    }
    private void display(float amount) {
        progress=amount;
        boolean done=amount==(expanded ? 1 : 0);
        arrow.setRotation(-180*amount);
        if(content.getParent() instanceof InspectorRunBracket)
            ((InspectorRunBracket)content.getParent()).progress(amount);
        if(axis!=null) axis.fold(1-amount);
        content.setVisibility(done && !expanded ? View.GONE : View.VISIBLE);
        content.setAlpha(Math.min(1,amount*2));
        ViewGroup.LayoutParams p=content.getLayoutParams();
        p.height=done ? ViewGroup.LayoutParams.WRAP_CONTENT : Math.round(fullHeight*amount);
        content.setLayoutParams(p);
        if(expanded && scroll!=null && content.isAttachedToWindow() && origin<1) {
            // Stop assisting as soon as the reader starts moving the page independently.
            if(scroll.getScrollY()!=lastY) origin=1;
            else {
                scroll.scrollTo(0,startY+Math.round((targetY-startY)*(amount-origin)/(1-origin)));
                lastY=scroll.getScrollY();
            }
        }
        // Pack the tracks together at the top of the reveal. Reveal their labels only as rows separate.
        for(View track:tracks) {
            LinearLayout lane=(LinearLayout)track.getParent();
            lane.setTranslationY(-(1-amount)*lane.getTop());
            lane.getChildAt(0).setAlpha(Math.max(0,2*amount-1));
        }
    }
    @Override public void onViewDetachedFromWindow(View v) {
        if(animation.isStarted()) {
            animation.cancel();
            origin=1;
            display(expanded ? 1 : 0);
        }
    }
    @Override public void onViewAttachedToWindow(View v) {}
}

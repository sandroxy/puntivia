package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.Gravity;
import android.widget.*;

/** Extends the thumbnail axis into a separate, full-width touch target. */
final class InspectorPinBranch extends LinearLayout {
    private final InspectorViews ui;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final int blue;
    private float progress=1;
    private ValueAnimator animation;

    InspectorPinBranch(InspectorToolLayout layout,InspectorPinFocus focus) {
        super(layout.u.context);
        ui=layout.u;
        blue=InspectorRequestDistribution.blue(ui);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(ui.dp(54));
        setPadding(ui.dp(67),ui.dp(5),ui.dp(18),ui.dp(9));
        setWillNotDraw(false);
        setClipToPadding(false);
        LinearLayout labels=ui.column();
        layout.flexible(this,labels);
        TextView title=layout.text(focus.title(ui),15,blue,true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(title);
        layout.gap(labels,3);
        String context=focus.context(ui),value=focus.value(ui);
        labels.addView(new InspectorPinSummary.Metadata(layout,13,context==null ? value : context,
                context==null ? null : value,ui.sub));
        LayoutParams arrow=layout.lp(14,14);
        arrow.leftMargin=ui.dp(8);
        addView(ui.icon(R.drawable.pv_chevron,blue),arrow);
    }

    @Override protected void onSizeChanged(int w,int h,int oldWidth,int oldHeight) {
        super.onSizeChanged(w,h,oldWidth,oldHeight);
        float x=ui.dp(34),end=ui.dp(54),y=h/2f-ui.dp(2),r=Math.min(ui.dp(9),y);
        path.rewind();
        path.moveTo(x,0);
        path.lineTo(x,y-r);
        path.quadTo(x,y,x+r,y);
        path.lineTo(end,y);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float y=getHeight()/2f-ui.dp(2);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(getResources().getDisplayMetrics().density*1.25f);
        pen.setColor(blue);
        pen.setAlpha(116);
        canvas.drawPath(path,pen);
        pen.setStyle(Paint.Style.FILL);
        pen.setAlpha(36);
        canvas.drawCircle(ui.dp(54),y,ui.dp(6),pen);
        pen.setAlpha(255);
        canvas.drawCircle(ui.dp(54),y,ui.dp(3),pen);
    }

    @Override protected void onMeasure(int width,int height) {
        super.onMeasure(width,height);
        if(progress<1) setMeasuredDimension(getMeasuredWidth(),Math.round(getMeasuredHeight()*progress));
    }

    void unfold(boolean visible) {
        progress=visible ? 0 : 1;
        animation=ValueAnimator.ofFloat(progress,1-progress);
        animation.setDuration(visible ? 340 : 200);
        animation.setInterpolator(new android.view.animation.LinearInterpolator());
        animation.addUpdateListener(a->{
            // Lead with the connector. Reveal the labels together once both lines
            // fit, and fade them before the fold on the way back.
            float time=(float)a.getAnimatedValue(),remaining=1-time;
            progress=1-remaining*remaining*remaining;
            setAlpha(progress);
            float content=Math.max(0,(time-0.6f)/0.4f);
            for(int i=0;i<getChildCount();i++) getChildAt(i).setAlpha(content);
            requestLayout();
            if(time==0 && !visible) setVisibility(GONE);
        });
        post(()->{ if(isAttachedToWindow()) animation.start(); });
    }

    void replace() {
        setAlpha(0);
        animate().alpha(1).setDuration(200).start();
    }

    @Override protected void onDetachedFromWindow() {
        if(animation!=null) animation.end();
        animate().cancel();
        setAlpha(1);
        super.onDetachedFromWindow();
    }
}

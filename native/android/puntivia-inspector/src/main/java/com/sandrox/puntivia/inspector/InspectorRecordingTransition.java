package com.sandrox.puntivia.inspector;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

/** Reproject the last minute from its map control into the recording panel and back.
 * Only the surface and ruler move. Text and the native map never scale. */
final class InspectorRecordingTransition implements ViewTreeObserver.OnPreDrawListener {
    private final InspectorRecordingScreen screen;
    private final InspectorRecordingReturn origin;
    private final View face, panel;
    private final InspectorReceiptScale scale, moving;
    private final ValueAnimator animator = ValueAnimator.ofFloat(0,1);
    private boolean active;
    private Runnable completion;

    InspectorRecordingTransition(InspectorRecordingScreen screen, InspectorRecordingReturn origin,
                                 View panel, InspectorReceiptScale scale) {
        this.screen=screen;
        this.origin=origin;
        this.panel=panel;
        this.scale=scale;
        face=new View(screen.u.context);
        face.setBackground(InspectorOptics.material(screen.u,InspectorOptics.Material.FACE,23));
        moving=new InspectorReceiptScale(screen.u,screen.recording);
        moving.setTag(null);
        moving.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { finish(); }
        });
    }

    void start(Runnable close) {
        finish();
        active=true;
        completion=close;
        if (!origin.isAttachedToWindow() || origin.scale.getVisibility()!=View.VISIBLE || screen.recording.ended() ||
                (Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled())) {
            finish();
            return;
        }
        screen.canvas.addView(moving,new FrameLayout.LayoutParams(-1,-1));
        screen.canvas.getViewTreeObserver().addOnPreDrawListener(this);
    }

    // The map and its full-screen dialog have different window origins.
    private Rect bounds(View view) {
        int[] screenXY=new int[2], originXY=new int[2];
        view.getLocationOnScreen(screenXY);
        screen.canvas.getLocationOnScreen(originXY);
        Rect box=new Rect(0,0,view.getWidth(),view.getHeight());
        box.offset(screenXY[0]-originXY[0],screenXY[1]-originXY[1]);
        return box;
    }

    @Override public boolean onPreDraw() {
        screen.canvas.getViewTreeObserver().removeOnPreDrawListener(this);
        if (!active) return true;
        Rect from=bounds(origin), to=bounds(panel), small=bounds(origin.scale), large=bounds(scale);
        float d=scale.getResources().getDisplayMetrics().density;
        if (small.isEmpty() || !to.contains(large) || !from.contains(small) ||
                !new Rect(0,0,moving.getWidth(),moving.getHeight()).contains(from)) {
            finish();
            return true;
        }
        screen.surface.getOverlay().add(face);
        scale.setAlpha(0);
        boolean reverse=completion!=null;
        animator.setDuration(reverse ? 330 : 480);
        animator.setInterpolator(new android.view.animation.LinearInterpolator());
        animator.addUpdateListener(animation -> {
            float step=(float)animation.getAnimatedValue();
            float phase=reverse ? 1-step : step;
            // Controls keep their final size. Reveal them only after the material
            // and ruler have reached that size, then reverse the order on close.
            float f=ease(phase/.73f);
            face.layout(lerp(from.left,to.left,f),lerp(from.top,to.top,f),
                    lerp(from.right,to.right,f),lerp(from.bottom,to.bottom,f));
            float first=small.left+4*d,last=large.left+23*d;
            float w=small.width()-8*d;
            moving.placeAxis(first+(last-first)*f,small.exactCenterY()+(large.top+30*d-small.exactCenterY())*f,
                    w+(large.width()-46*d-w)*f,f);
            screen.frame.setAlpha(ease((phase-.73f)/.27f));
        });
        animator.start();
        return true;
    }

    private static float ease(float time) {
        float t=Math.max(0,Math.min(1,time));
        return t*t*(3-2*t);
    }

    private static int lerp(int a,int b,float f) { return a+Math.round((b-a)*f); }

    void finish() {
        if (!active) return;
        active=false;
        if (screen.canvas.getViewTreeObserver().isAlive())
            screen.canvas.getViewTreeObserver().removeOnPreDrawListener(this);
        animator.removeAllUpdateListeners();
        animator.cancel();
        screen.surface.getOverlay().remove(face);
        screen.canvas.removeView(moving);
        screen.frame.setAlpha(1);
        scale.setAlpha(1);
        Runnable close=completion;
        completion=null;
        if (close!=null) close.run();
    }

    boolean closing() { return completion!=null; }
}

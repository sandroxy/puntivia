package com.sandrox.puntivia.inspector;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.FrameLayout;

/** Only one observation moves between the receipt and playback clocks. The scales never interpolate. */
final class InspectorReviewTransition extends View implements ViewTreeObserver.OnPreDrawListener {
    private final FrameLayout canvas;
    private final View summary, player;
    private final float d;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int startColor, endColor;
    private final ValueAnimator animator=ValueAnimator.ofFloat(0,1);
    private final ViewGroupOverlay background;
    private final View face;
    private InspectorReceiptScale scale;
    private View source,destination;
    private InspectorTrackRuler ruler;
    private long received;
    private float fraction, x, y, length;
    private boolean done;

    InspectorReviewTransition(InspectorViews u,InspectorRecordingScreen screen,View player) {
        super(u.context);
        canvas=screen.canvas;
        summary=screen.frame;
        background=screen.surface.getOverlay();
        face=new View(u.context);
        face.setBackground(InspectorOptics.material(u,InspectorOptics.Material.FACE,23));
        this.player=player;
        d=getResources().getDisplayMetrics().density;
        startColor=u.dark ? 0xff9aeaf3 : 0xff006878;
        endColor=InspectorOptics.etch(u);
        ink.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void begin(View source,View destination,InspectorReceiptScale scale,InspectorTrackRuler ruler,long received) {
        this.source=source;
        this.destination=destination;
        this.scale=scale;
        this.ruler=ruler;
        this.received=received;
        if (Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) { finish(); return; }
        player.setAlpha(0);
        summary.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        canvas.addView(this,new FrameLayout.LayoutParams(-1,-1));
        canvas.getViewTreeObserver().addOnPreDrawListener(this);
    }

    private Rect bounds(View v) {
        Rect box=new Rect(0,0,v.getWidth(),v.getHeight());
        canvas.offsetDescendantRectToMyCoords(v,box);
        return box;
    }

    @Override public boolean onPreDraw() {
        canvas.getViewTreeObserver().removeOnPreDrawListener(this);
        if (done) return true;
        PointF origin=scale.position(received);
        Rect visible=new Rect();
        if (origin==null || !scale.getLocalVisibleRect(visible) || visible.top>11*d || visible.bottom<30*d
                || !ruler.isShown() || ruler.getWidth()==0) { finish(); return true; }
        Rect a=bounds(scale), b=bounds(ruler), from=bounds(source), to=bounds(destination);
        float sx=a.left+origin.x, sy=a.top+origin.y;
        float tx=b.exactCenterX(), ty=b.top+ruler.needleEnd();
        // Keep one solid face between the SDK map and both sets of readings.
        face.layout(from.left,from.top,from.right,from.bottom);
        face.setPivotY(0);
        background.add(face);
        ruler.setAlpha(0);
        glow.setShader(new RadialGradient(0,0,18*d,new int[]{0x64000000 | (startColor&0xffffff),startColor&0xffffff},
                null,Shader.TileMode.CLAMP));
        animator.setDuration(460);
        animator.setInterpolator(null);
        animator.addUpdateListener(value -> {
            float t=value.getAnimatedFraction(), move=smooth((t-.12f)/.62f);
            float resize=smooth((t-.22f)/.46f);
            face.setTranslationY((to.top-from.top)*resize);
            face.setScaleY(1+resize*(to.height()-from.height())/from.height());
            x=sx+(tx-sx)*move;
            y=sy+(ty-sy)*move;
            length=(19+19*move)*d;
            fraction=move;
            setAlpha(smooth(t/.14f)*(1-smooth((t-.78f)/.22f)));
            summary.setAlpha(1-smooth((t-.10f)/.34f));
            player.setAlpha(smooth((t-.44f)/.48f));
            ruler.setAlpha(smooth((t-.72f)/.26f));
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) { finish(); }
        });
        animator.start();
        return true;
    }

    private static float smooth(float t) {
        float v=Math.max(0,Math.min(1,t));
        return v*v*(3-2*v);
    }

    @Override protected void onDraw(Canvas c) {
        c.translate(x,y-length*.55f);
        c.drawCircle(0,0,18*d,glow);
        ink.setColor(Color.rgb(blend(16),blend(8),blend(0)));
        ink.setStrokeWidth(2*d);
        c.drawLine(0,length*.55f,0,-length*.45f,ink);
        c.drawCircle(0,-length*.45f,(2.35f-1.35f*fraction)*d,ink);
    }

    private int blend(int shift) {
        return Math.round(((startColor>>shift)&255)*(1-fraction)+((endColor>>shift)&255)*fraction);
    }

    void finish() {
        if (done) return;
        done=true;
        if (canvas.getViewTreeObserver().isAlive()) canvas.getViewTreeObserver().removeOnPreDrawListener(this);
        animator.cancel();
        animator.removeAllUpdateListeners();
        background.remove(face);
        ruler.setAlpha(1);
        canvas.removeView(this);
        summary.setVisibility(INVISIBLE);
        summary.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        summary.setAlpha(1);
        player.setAlpha(1);
    }
}

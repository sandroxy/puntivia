package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;

/** Screen-space index around the SDK's device marker. Its diameter never represents accuracy. */
final class InspectorReticle extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path engraving = new Path();
    private final int ink;
    private final float scale;
    private final int half;
    private Shader glow;

    InspectorReticle(InspectorViews u) {
        super(u.context);
        scale = getResources().getDisplayMetrics().density;
        half = u.dp(71);
        ink = InspectorOptics.etch(u);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setVisibility(INVISIBLE);
        setClickable(false);
        setFocusable(false);
    }
    int diameter() { return 2 * half; }
    void place(Point centre,int width,int top,int bottom) {
        if (centre == null || centre.x < half || centre.x > width - half
                || centre.y < top + half || centre.y > bottom - half) {
            setVisibility(INVISIBLE);
            return;
        }
        setX(centre.x - half);
        setY(centre.y - half);
        setVisibility(VISIBLE);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        engraving.rewind();
        engraving.addCircle(0,0,58,Path.Direction.CW);
        engraving.addCircle(0,0,26,Path.Direction.CW);
        for (int i=0;i<60;i++) {
            double angle = Math.PI*i/30;
            float x = (float)Math.cos(angle),y = (float)Math.sin(angle);
            int start = i%15==0 ? 42 : i%5==0 ? 46 : 49;
            int end = i%15==0 ? 70 : 52;
            engraving.moveTo(x*start,y*start);
            engraving.lineTo(x*end,y*end);
        }
        glow = new RadialGradient(0,0,64,new int[]{ink & 0xffffff, (ink & 0xffffff)|0x38_000000, ink & 0xffffff},
                new float[]{0,.46f,1},Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas canvas) {
        canvas.translate(half,half);
        canvas.scale(scale,scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(glow);
        canvas.drawCircle(0,0,64,paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x780e181d);
        paint.setStrokeWidth(1.75f);
        canvas.drawPath(engraving,paint);
        paint.setColor(ink);
        paint.setStrokeWidth(.85f);
        canvas.drawPath(engraving,paint);
    }
}

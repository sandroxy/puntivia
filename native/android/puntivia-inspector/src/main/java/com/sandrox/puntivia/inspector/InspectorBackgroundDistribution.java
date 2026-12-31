package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.Period;
import com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.Phase;
import com.sandrox.puntivia.inspector.InspectorBackgroundTimeline.Column;
import java.util.function.IntConsumer;

/** The lower ruler expands the selected interval without moving the overview's receipt axis. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic only, requires a frozen receipt snapshot.
final class InspectorBackgroundDistribution extends View {
    private final InspectorViews ui;
    private final InspectorBackgroundSnapshot data;
    private final float density;
    private final int rim, used, skipped;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private Column[] upper, lower;
    private Period part;
    private float width, progress;
    private float downX, downY;
    private boolean tapping;
    private ValueAnimator animation;
    private Period compact;
    private Long highlight;
    private boolean trace;
    private Period framed;
    private InspectorReviewMark reading;

    static InspectorBackgroundDistribution framed(InspectorViews ui, InspectorBackgroundSnapshot data,
                                                   Period part, InspectorReviewMark reading) {
        InspectorBackgroundDistribution view=miniature(ui,data,data.entire,false,null);
        view.framed=part;
        view.reading=reading;
        return view;
    }
    private float settling;

    /** Keep absolute receipt positions when the interval ruler settles into the report header. */
    static InspectorBackgroundDistribution miniature(InspectorViews ui, InspectorBackgroundSnapshot data,
            Period period, boolean trace, Long highlight) {
        InspectorBackgroundDistribution view = new InspectorBackgroundDistribution(ui, data, null);
        view.compact = period;
        view.trace = trace;
        view.highlight = highlight;
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!trace) return;
        animation = ValueAnimator.ofFloat(1, 0);
        animation.setDuration(highlight == null ? 380 : 640);
        animation.addUpdateListener(value -> {
            settling = (float) value.getAnimatedValue();
            invalidate();
        });
        animation.start();
    }


    InspectorBackgroundDistribution(InspectorViews ui, InspectorBackgroundSnapshot data, IntConsumer select) {
        super(ui.context);
        this.ui = ui;
        this.data = data;
        density = getResources().getDisplayMetrics().density;
        rim = ui.dark ? 0xff91c9ff : 0xff4070a6;
        used = InspectorBackgroundStrip.acceptedColor(ui);
        skipped = InspectorBackgroundStrip.skippedColor(ui);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (select != null && data.periods.size() > 1) {
            setOnClickListener(view -> {
                if (!tapping) return;
                tapping = false;
                double ratio = Math.max(0, Math.min(1, (downX / density - 5) / width));
                long time = data.entire.start + (long) (ratio * data.entire.duration());
                int index = data.periods.size() - 1;
                while (index > 0 && data.periods.get(index).start > time) index--;
                select.accept(index);
            });
        }
        // Every segment has a separate accessible target below, including subpixel ones.
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setTag("puntivia.backgroundDistribution");
    }

    // Let View dispatch clicks and ScrollView intercept vertical drags. A swipe within
    // the ruler must not select the interval underneath its starting point.
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            tapping = isClickable() && width > 0 && downY <= 73 * density;
            if (!tapping) return false;
        } else if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1
                || Math.abs(event.getX() - downX) >= 9 * density || Math.abs(event.getY() - downY) >= 9 * density) {
            tapping = false;
        }
        return super.dispatchTouchEvent(event);
    }

    void focus(Period next, boolean animate) {
        if (animation != null) animation.cancel();
        if (next != null) {
            part = next;
            if (upper != null) lower = data.columns(part, upper.length);
        }
        float target = next == null ? 0 : 1;
        if (!animate || progress == target || !isAttachedToWindow()) {
            progress = target;
            requestLayout();
            invalidate();
            return;
        }
        animation = ValueAnimator.ofFloat(progress, target);
        animation.setDuration(360);
        animation.setInterpolator(new AccelerateDecelerateInterpolator());
        animation.addUpdateListener(value -> {
            progress = (float) value.getAnimatedValue();
            requestLayout();
            invalidate();
        });
        animation.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animation != null) animation.end();
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round((compact == null ? 77 + 103 * progress : framed!=null ? 30+68*progress : trace ? 48 : 30) * density));
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        if (w == oldWidth && upper != null) return;
        width = Math.max(1, w / density - 10);
        upper = data.columns(compact == null ? data.entire : compact, (int) (width / 3));
        if (part != null) lower = data.columns(part, upper.length);
    }

    private float x(long time) {
        return width * (time - data.entire.start) / Math.max(1, data.entire.duration());
    }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(density, density);
        c.translate(5, 0);
        if (compact != null) {
            drawMiniature(c);
            if(framed!=null) drawInterval(c);
            c.restore();
            return;
        }
        for (Period p : data.periods) {
            float a = x(p.start), b = x(p.end);
            if (p.phase == Phase.BACKGROUND) {
                gradient(c, a, 8, b, 70, rim, 82, 8);
                line(c, a, 8, b, 8, 1, rim);
                edge(c, a);
                edge(c, b);
            } else if (p.phase.idle()) {
                pause(c, a, b, 8, 62);
            } else if (p.phase == Phase.UNKNOWN) hatch(c, a, b, 8);
        }
        if (!data.complete) hatch(c, 0, width, 8);
        ruler(c, upper, 0, width, 40, 1);
        if (part != null && progress > 0) expansion(c);
        c.restore();
    }

    // Both rulers are in receipt time. Waits before the first and after the last report stay visible.
    private void drawInterval(Canvas c) {
        float a=x(framed.start), b=x(framed.end), foot=Math.min(5,(b-a)*.5f);
        int edge=InspectorOptics.etch(ui);
        for(int side=0;side<2;side++) {
            float x=side==0 ? a : b, tip=side==0 ? x+foot : x-foot;
            line(c,x,2,x,28,1.45f,edge);
            line(c,x,2,tip,2,1.45f,edge);
            line(c,x,28,tip,28,1.45f,edge);
        }
        if(progress<=0 || lower==null) return;
        float left=a*(1-progress),right=b+(width-b)*progress, y=28+32*progress;
        int tint=framed.phase==Phase.BACKGROUND ? rim : used;
        c.saveLayerAlpha(-5,26,width+5,y+38,(int)(255*progress));
        path.rewind();
        path.moveTo(a,28);
        path.cubicTo(a,28+progress*16,left,y-progress*15,left,y);
        path.lineTo(right,y);
        path.cubicTo(right,y-progress*15,b,28+progress*16,b,28);
        paint.setShader(wash(28,y,tint,61,10));
        c.drawPath(path,paint);
        paint.setShader(null);
        paint.setColor(alpha(tint,158));
        paint.setStrokeWidth(.9f);
        paint.setStyle(Paint.Style.STROKE);
        c.drawPath(path,paint);
        paint.setStyle(Paint.Style.FILL);
        ruler(c,lower,left,right-left,y+18,.58f);
        if(reading!=null) {
            int blue=InspectorRequestDistribution.blue(ui);
            float previous=-12;
            for(int side=0;side<2;side++) {
                int number=side==0 ? reading.first : reading.last;
                long time=data.rows.get(framed.first+number-1).time;
                float x=left+(right-left)*(time-framed.start)/Math.max(1,framed.duration());
                if(x-previous<=5) continue;
                line(c,x,y+3,x,y+33,1.4f,blue);
                dot(c,x,y+18,6,alpha(blue,56));
                dot(c,x,y+18,3,blue);
                previous=x;
            }
        }
        c.restore();
    }

    private void drawMiniature(Canvas c) {
        float mid = trace ? 24 : 15;
        float span = mid - 3;
        c.save();
        c.clipRect(-4, 0, width + 4, mid * 2);
        if (compact == data.entire) {
            for (Period p : data.periods) {
                float a = x(p.start), b = x(p.end);
                if (p.phase == Phase.BACKGROUND) miniatureBand(c, a, b, mid * 2 - 3);
                if (p.phase.idle()) pause(c, a, b, 3, mid * 2 - 6);
                if (p.phase == Phase.UNKNOWN) hatch(c, a, b, 3);
            }
        } else if (compact.phase == Phase.BACKGROUND) miniatureBand(c, 0, width, mid * 2 - 3);
        if (!data.complete || (compact != data.entire && compact.phase == Phase.UNKNOWN)) hatch(c, 0, width, 3);
        if (highlight != null) {
            float x = width * (highlight - compact.start) / Math.max(1, compact.duration());
            line(c, x, 3, x, mid * 2 - 3, 1, alpha(ui.ink, 140));
            dot(c, x, mid, 4 + 5 * settling, alpha(used, 46 + (int) (46 * settling)));
            dot(c, x, mid, 2.4f, ui.ink);
        }
        c.restore();
        ruler(c, upper, 0, width, mid, (span - 2) / 25 + .16f * settling);
    }

    private void miniatureBand(Canvas c, float a, float b, float bottom) {
        gradient(c, a, 3, b, bottom, rim, 70, 5);
        line(c, a, 3, b, 3, 1, alpha(rim, 210));
    }

    private void edge(Canvas c, float x) {
        gradient(c, x - .4f, 8, x + .4f, 70, rim, 229, 38);
        line(c, x, 8, x, 13, 1.7f, rim);
    }

    private void expansion(Canvas c) {
        int color = part.phase == Phase.BACKGROUND ? rim : part.phase == Phase.FOREGROUND ? used : ui.sub;
        float a = x(part.start), b = x(part.end);
        float left = a * (1 - progress), right = b + (width - b) * progress;
        float y = 72 + 42 * progress;
        float high = 70 + 23 * progress, low = y - 18 * progress;
        c.saveLayerAlpha(-5, 5, width + 5, y + 66, (int) (255 * progress));
        path.rewind();
        path.moveTo(a, 70);
        path.cubicTo(a, high, left, low, left, y);
        path.lineTo(right, y);
        path.cubicTo(right, low, b, high, b, 70);
        paint.setColor(color);
        paint.setShader(wash(70, y, color, 76, 9));
        c.drawPath(path, paint);
        paint.setShader(null);
        paint.setColor(alpha(color, 166));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.8f);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
        line(c, a, 70, b, 70, 1.5f, color);
        end(c, a, color);
        end(c, b, color);
        gradient(c, left, y, right, y + 64, color, 41, 0);
        if (part.phase.idle()) pause(c, left, right, y, 64);
        if (!data.complete || part.phase == Phase.UNKNOWN) hatch(c, left, right, y);
        ruler(c, lower, left, right - left, y + 32, 1);
        c.restore();
    }

    private void end(Canvas c, float edge, int color) {
        line(c, edge, 9, edge, 70, .8f, alpha(color, 173));
        dot(c, edge, 70, 2.3f, color);
    }

    private void pause(Canvas c, float a, float b, float y, float h) {
        paint.setColor(alpha(ui.sub,26));
        c.drawRoundRect(a, y, b, y+h, 3, 3, paint);
        if (b - a >= 10) {
            float x=(a+b)/2, mid=y+h/2;
            line(c,x-2,mid-5,x-2,mid+5,1.8f,alpha(ui.sub,198));
            line(c,x+2,mid-5,x+2,mid+5,1.8f,alpha(ui.sub,198));
        }
    }

    private void hatch(Canvas c, float a, float b, float y) {
        c.save();
        c.clipRect(a, y, b, y + 62);
        for (float i = a - 31; i < b; i += 9)
            line(c, i, y + 62, i + 31, y, .65f, alpha(ui.sub, 58));
        c.restore();
    }

    private void ruler(Canvas c, Column[] columns, float left, float span, float y, float scale) {
        if (compact == null) for (int i = 0; i <= 40; i++) {
            float x = left + span * i / 40;
            if (i % 10 == 0) {
                for (int j = -3; j <= 3; j++) dot(c, x, y + j * 8, .72f, alpha(ui.sub, 92));
            } else line(c, x, y - 1, x, y + (i % 5 == 0 ? 5 : 2), .75f, alpha(ui.sub, 102));
        }
        line(c, left, y, left + span, y, .75f, alpha(ui.sub, 120));
        for (int i = 0; i < columns.length; i++) {
            float x = left + span * i / (columns.length - 1);
            Column col = columns[i];
            if (col.accepted > 0) {
                float top = y - (15 + Math.min(4, col.accepted - 1) * 2) * scale;
                line(c, x, y - 1, x, top, 1.45f, used);
                dot(c, x, top, 1 + .95f * scale, used);
            }
            if (col.discarded > 0)
                line(c, x, y + 1, x, y + (13 + Math.min(4, col.discarded - 1) * 2) * scale, 1.65f, skipped);
            if (col.errors > 0) {
                line(c, x - 2.7f, y - 2.7f, x + 2.7f, y + 2.7f, 1.7f, ui.bad);
                line(c, x - 2.7f, y + 2.7f, x + 2.7f, y - 2.7f, 1.7f, ui.bad);
            }
        }
    }

    private void gradient(Canvas c, float a, float y, float b, float bottom, int color, int from, int to) {
        paint.setColor(color);
        paint.setShader(wash(y, bottom, color, from, to));
        c.drawRect(a, y, b, bottom, paint);
        paint.setShader(null);
    }

    private LinearGradient wash(float y, float end, int color, int from, int to) {
        return new LinearGradient(0, y, 0, end, alpha(color, from), alpha(color, to), Shader.TileMode.CLAMP);
    }

    private void line(Canvas c, float x, float y, float u, float v, float stroke, int color) {
        paint.setColor(color);
        paint.setStrokeWidth(stroke);
        c.drawLine(x, y, u, v, paint);
    }

    private void dot(Canvas c, float x, float y, float radius, int color) {
        paint.setColor(color);
        c.drawCircle(x, y, radius, paint);
    }

    private static int alpha(int color, int alpha) { return (color & 0xffffff) | (alpha << 24); }
}

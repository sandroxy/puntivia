package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The blue interval behind the marks describes visibility only, even when it contains no marks. */
final class InspectorBackgroundStrip {
    final LinearLayout view;
    private final InspectorViews ui;
    private final InspectorHistoryText clock;
    private final TextView left, right;
    private final Plot plot;
    private InspectorBackgroundTimeline timeline;
    private InspectorBackgroundTimeline.Visibility visibility;
    private Long stopped;
    private boolean presented;
    private final Runnable tick = this::refresh;

    InspectorBackgroundStrip(InspectorToolLayout layout, InspectorHistoryText clock) {
        this.clock = clock;
        ui = layout.u;
        view = ui.column();
        view.setTag("puntivia.backgroundTimeline");
        LinearLayout legend = ui.row();
        legend.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(legend, layout.text(ui.s(pv_background_distribution), 12, ui.sub, true));
        View band = new View(ui.context);
        int blue = ui.dark ? 0xff98cdff : 0xff305f8f;
        GradientDrawable key = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                ui.dark ? new int[]{0x995ba3ee,0x293e86cc} : new int[]{0x996a9bd6,0x223b7dc4});
        key.setCornerRadius(ui.dp(2));
        band.setBackground(key);
        legend.addView(band, layout.lp(13, 10));
        TextView name = layout.text(ui.s(pv_background_interval), 12, blue, false);
        name.setPadding(ui.dp(5),0,0,0);
        legend.addView(name);
        view.addView(legend);
        plot = new Plot();
        plot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.addView(plot, layout.lp(-1, 96));
        LinearLayout scale = ui.row();
        left = layout.text("",11,ui.sub,false);
        right = layout.text("",11,ui.sub,false);
        for (TextView text : new TextView[]{left, right}) {
            text.setTypeface(Typeface.MONOSPACE);
            text.setSingleLine();
            if (android.os.Build.VERSION.SDK_INT >= 26)
                text.setAutoSizeTextTypeUniformWithConfiguration(9,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            layout.flexible(scale,text);
        }
        right.setGravity(Gravity.END);
        view.addView(scale);
    }

    void display(InspectorBackgroundTimeline value, InspectorBackgroundTask.Run run) {
        timeline = value;
        stopped = run == null ? null : run.ended;
        visibility = run == null ? null : run.visibility;
        refresh();
    }

    static int acceptedColor(InspectorViews ui) { return ui.dark ? 0xff91ecf1 : 0xff006676; }
    static int skippedColor(InspectorViews ui) { return ui.dark ? 0xffe0ba86 : 0xff865320; }

    static View key(InspectorViews ui, int label) {
        return new View(ui.context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float scale = getResources().getDisplayMetrics().density;
                c.save();
                c.scale(scale, scale);
                paint.setStrokeWidth(1.5f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                if (label == pv_history_error) {
                    paint.setColor(ui.bad);
                    c.drawLine(2, 4, 8, 10, paint);
                    c.drawLine(2, 10, 8, 4, paint);
                } else {
                    boolean used = label == pv_history_accepted;
                    int y = used ? 11 : 3;
                    paint.setColor(ui.sub);
                    paint.setAlpha(140);
                    c.drawLine(1, y, 9, y, paint);
                    paint.setColor(used ? acceptedColor(ui) : skippedColor(ui));
                    c.drawLine(5, y, 5, used ? 3 : 11, paint);
                    if (used) c.drawCircle(5, 3, 1.7f, paint);
                }
                c.restore();
            }
        };
    }

    private void setClock(TextView field, String value) {
        if (!android.text.TextUtils.equals(field.getText(), value)) field.setText(value);
    }

    private void refresh() {
        plot.removeCallbacks(tick);
        if (!presented) return;
        InspectorBackgroundTimeline.Window data = null;
        if (timeline != null && visibility != null) {
            long until = stopped == null ? System.currentTimeMillis() : stopped;
            data = timeline.window(visibility,until,Math.max(2,plot.getWidth()/ui.dp(3)));
            if (stopped == null) plot.postDelayed(tick, 250);
        }
        plot.window = data;
        plot.invalidate();
        setClock(left, data == null ? "" : clock.readingTime(data.start, false));
        setClock(right, data == null ? "" : clock.readingTime(data.end, false));
        ((View)left.getParent()).setVisibility(data == null ? View.GONE : View.VISIBLE);
    }

    private final class Plot extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int accepted = acceptedColor(ui);
        final int skipped = skippedColor(ui);
        final int rim = ui.dark ? 0xff91caff : 0xff416fa7;
        final Paint caption = new Paint(Paint.ANTI_ALIAS_FLAG);
        final LinearGradient edge = new LinearGradient(0, 13, 0, 91, rim, rim & 0xffffff, Shader.TileMode.CLAMP);
        final LinearGradient wash = new LinearGradient(0,13,0,91,ui.dark
                ? new int[]{0x4f4c95e8,0x244881bf,0x004781b9}
                : new int[]{0x525583cb,0x255780c3,0x005780c3},null,Shader.TileMode.CLAMP);
        InspectorBackgroundTimeline.Window window;

        Plot() {
            super(ui.context);
            paint.setStrokeCap(Paint.Cap.ROUND);
            caption.setColor(ui.dark ? rim : 0xff295280);
            caption.setTextAlign(Paint.Align.CENTER);
            caption.setTypeface(Typeface.MONOSPACE);
            caption.setTextSize(10.5f);
        }
        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            presented = visible;
            refresh();
        }
        @Override protected void onDetachedFromWindow() {
            presented = false;
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
            if (w != oldw) refresh();
        }
        void line(Canvas c,float x,float y,float u,float v,float width,int color,float opacity) {
            paint.setColor(color);
            paint.setAlpha(Math.round(255*opacity));
            paint.setStrokeWidth(width);
            c.drawLine(x,y,u,v,paint);
        }
        private boolean motionEnabled() {
            return stopped == null && (android.os.Build.VERSION.SDK_INT < 26
                || android.animation.ValueAnimator.areAnimatorsEnabled());
        }
        private void edge(Canvas c, float x, float opacity) {
            paint.setShader(edge);
            line(c, x, 13, x, 91, .8f, rim, .86f * opacity);
            paint.setShader(null);
            line(c, x, 13, x, 18, 1.7f, rim, opacity);
        }
        private void band(Canvas c, InspectorBackgroundTimeline.Band span, float width) {
            float a = width * window.fraction(span.start), b = width * window.fraction(span.end);
            float mid = (a + b) / 2, gap = 0;
            float opacity = motionEnabled() && span.returned
                ? Math.min(1, .48f + (window.end - span.end) / 1100f) : 1;
            paint.setAlpha(Math.round(255 * opacity));
            paint.setShader(wash);
            c.drawRect(a, 13, b, 91, paint);
            paint.setShader(null);
            String text = span.duration();
            if (text != null && b - a >= caption.measureText(text) + 25) {
                caption.setAlpha(Math.round(255 * opacity));
                gap = caption.measureText(text) / 2 + 5;
                c.drawText(text, mid, 12 - (caption.ascent() + caption.descent()) / 2, caption);
            }
            line(c, a, 13, mid - gap, 13, 1, rim, .82f * opacity);
            line(c, mid + gap, 13, b, 13, 1, rim, .82f * opacity);
            if (span.entered) edge(c, a, opacity);
            if (span.returned) edge(c, b, opacity);
        }

        @Override protected void onDraw(Canvas c) {
            float scale = getResources().getDisplayMetrics().density;
            float width = getWidth()/scale-10;
            if (width <= 0) return;
            c.save();
            c.scale(scale,scale);
            c.translate(5,0);
            if (window != null)
                for (InspectorBackgroundTimeline.Band span : window.bands)
                    band(c, span, width);
            float y = 59;
            for (int i=0;i<=40;i++) {
                float x = width*i/40;
                boolean major = i%10==0;
                if (major) for(int row=27;row<89;row+=8)
                    line(c,x,row,x,row+.2f,1.15f,ui.sub,.3f);
                else line(c,x,y-1,x,y+(i%5==0 ? 5 : 2),.7f,ui.sub,.38f);
            }
            line(c,0,y,width,y,.75f,ui.sub,.47f);
            if (window != null) marks(c,width,y);
            c.restore();
        }

        private void marks(Canvas c,float width,float y) {
            float cross = -10;
            for (int i=0; i<window.columns.length; i++) {
                InspectorBackgroundTimeline.Column col = window.columns[i];
                if (col == null) continue;
                float x = width*i/(window.columns.length-1);
                if (col.accepted > 0) {
                    float top = y-25-Math.min(10,4*(float)Math.log(col.accepted));
                    if (ui.dark) line(c,x,y-2,x,top,5,accepted,.09f);
                    line(c,x,y-2,x,top,1.65f,accepted,.94f);
                    paint.setColor(accepted);
                    c.drawCircle(x,top,1.6f,paint);
                }
                if (col.discarded > 0)
                    line(c,x,y+2,x,y+13+Math.min(7,3*(float)Math.log(col.discarded)),1.6f,skipped,1);
                if (col.errors > 0 && x-cross >= 7) {
                    line(c,x-2.4f,y-2.4f,x+2.4f,y+2.4f,1.7f,ui.bad,1);
                    line(c,x-2.4f,y+2.4f,x+2.4f,y-2.4f,1.7f,ui.bad,1);
                    cross = x;
                }
            }
            InspectorBackgroundTimeline.Mark mark = window.latest;
            if (mark == null || !motionEnabled()) return;
            float strength = 1-(window.end-mark.time)/950f;
            if (strength <= 0) return;
            float x = width*window.fraction(mark.time);
            int color = mark.category.equals("accepted") ? accepted : mark.category.equals("discarded") ? skipped : ui.bad;
            float radius = Math.min(17, Math.min(x, width - x) + 5);
            c.translate(x, y);
            c.scale(radius / 17, 1);
            paint.setShader(new RadialGradient(0, 0, 17, color, color & 0xffffff, Shader.TileMode.CLAMP));
            paint.setAlpha(Math.round(strength * 107));
            c.drawCircle(0, 0, 17, paint);
            paint.setShader(null);
        }
    }
}

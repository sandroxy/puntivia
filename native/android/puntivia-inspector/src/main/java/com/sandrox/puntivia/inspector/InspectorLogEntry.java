package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A day is one timeline. Recycled rows repaint the line and the dot on the same axis. */
final class InspectorLogEntry extends LinearLayout {
    private final InspectorViews u;
    private final TextView time,subtitle,reading;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean first,last;
    private int ink;
    InspectorLogEntry(InspectorToolLayout layout) {
        super(layout.u.context);
        u = layout.u;
        setWillNotDraw(false);
        // The weighted text column has no common baseline with the trailing reading.
        // Measure it once, at its final width.
        setBaselineAligned(false);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(u.dp(22),u.dp(12),0,u.dp(12));
        setMinimumHeight(u.dp(80));
        LinearLayout words = u.column();
        time = u.text(20,u.ink,false);
        time.setTypeface(u.numericSerif);
        words.addView(time);
        layout.gap(words,5);
        subtitle = u.text(13,u.sub,false);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(subtitle);
        layout.flexible(this,words);
        reading = u.text(17,u.ink,false);
        reading.setTypeface(u.numericSerif);
        reading.setPadding(u.dp(8),0,u.dp(10),0);
        addView(reading);
        addView(u.icon(R.drawable.pv_chevron,u.sub),layout.lp(12,16));
    }
    void bind(InspectorHistoryDatabase.Record r, boolean first, boolean last,
              String heading,String status,String description,String value) {
        this.first = first;
        this.last = last;
        ink = r.category().equals("error") || r.outcome.equals("failed") ? u.bad
                : r.isRequest() ? u.sub : r.category().equals("accepted") ? u.success
                : u.dark ? 0xffe4bf75 : 0xff78531c;
        time.setText(heading);
        subtitle.setText(status + "  ·  " + description);
        reading.setText(value);
        reading.setTextColor(r.isRequest() ? u.sub : ink);
        reading.setTextSize(r.isRequest() ? 14 : 17);
        reading.setVisibility(value == null ? GONE : VISIBLE);
        setTag("puntivia.historyRecord." + r.id);
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float y = ((LinearLayout)time.getParent()).getTop() + time.getTop() + time.getHeight()/2f;
        drawAxis(canvas, paint, u, y, getHeight(), first, last, ink);
    }

    static LinearLayout event(InspectorViews views, boolean first, boolean last, boolean failed) {
        return event(views,first,last,failed,null);
    }

    static LinearLayout event(InspectorViews views, boolean first, boolean last, boolean failed, View time) {
        LinearLayout container = new LinearLayout(views.context) {
            private final Rect bounds = new Rect();
            private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (time != null) {
                    time.getDrawingRect(bounds);
                    offsetDescendantRectToMyCoords(time,bounds);
                }
                drawAxis(canvas, stroke, views, time == null ? getHeight()/2f : bounds.exactCenterY(), getHeight(), first, last,
                        failed ? views.bad : views.sub);
            }
        };
        container.setOrientation(VERTICAL);
        container.setWillNotDraw(false);
        container.setPadding(views.dp(22), 0, 0, 0);
        return container;
    }

    private static void drawAxis(Canvas canvas, Paint paint, InspectorViews u, float y, int height,
                                 boolean first, boolean last, int ink) {
        float x = u.dp(4);
        paint.setStrokeWidth(u.dp(1));
        paint.setColor(u.outline);
        canvas.drawLine(x,first ? y : 0,x,last ? y : height,paint);
        paint.setColor(ink);
        canvas.drawCircle(x,y,u.dp(7)*.5f,paint);
    }
}

package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The two timestamps refer to one device fix. Connect the measured row centres,
 * including when a translated label wraps or the text size changes. */
final class InspectorMapTimeline extends LinearLayout {
    private final InspectorViews ui;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextView sampled, received, interval;
    private final LinearLayout first, last;
    private boolean missing;

    InspectorMapTimeline(InspectorViews ui) {
        super(ui.context);
        this.ui = ui;
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        sampled = ui.text(15, ui.ink, false);
        received = ui.text(15, ui.ink, false);
        first = event(pv_sampled, "sampled", sampled);
        last = event(pv_received, "received", received);
        interval = ui.text(12, ui.muted, false);
        interval.setTag("puntivia.mapInterval");
        interval.setPadding(ui.dp(18), ui.dp(6), 0, ui.dp(4));
        addView(interval);
    }

    private LinearLayout event(int label, String id, TextView value) {
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(36));
        row.setPadding(ui.dp(18), ui.dp(7), 0, ui.dp(7));
        TextView name = ui.text(13, ui.sub, false);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setText(label);
        name.setPadding(0, 0, ui.dp(12), 0);
        row.addView(name, new LayoutParams(0, WRAP_CONTENT, 1));
        value.setTypeface(Typeface.MONOSPACE);
        value.setTag("puntivia.mapFact." + id);
        row.addView(value);
        addView(row, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return row;
    }

    void render(InspectorFormat.MapSample sample) {
        setVisibility(sample == null ? GONE : VISIBLE);
        if (sample == null) return;
        if (missing != (sample.sampled == null)) {
            missing = sample.sampled == null;
            sampled.setTextColor(missing ? ui.muted : ui.ink);
            sampled.setTypeface(missing ? Typeface.DEFAULT : Typeface.MONOSPACE);
            sampled.setTextSize(missing ? 13 : 15);
            invalidate();
        }
        sampled.setText(missing ? ui.s(pv_field_absent) : sample.sampled);
        received.setText(sample.received);
        interval.setText(sample.interval);
        interval.setVisibility(sample.interval == null ? GONE : VISIBLE);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x = ui.dp(3);
        float y1 = first.getTop() + first.getHeight() / 2f;
        float y2 = last.getTop() + last.getHeight() / 2f;
        paint.setColor(ui.muted);
        paint.setAlpha(128);
        paint.setStrokeWidth(ui.dp(1));
        canvas.drawLine(x, y1, x, y2, paint);
        int accent = InspectorOptics.etch(ui);
        paint.setColor(missing ? ui.muted : accent);
        canvas.drawCircle(x, y1, ui.dp(3), paint);
        paint.setColor(accent);
        canvas.drawCircle(x, y2, ui.dp(3), paint);
    }
}

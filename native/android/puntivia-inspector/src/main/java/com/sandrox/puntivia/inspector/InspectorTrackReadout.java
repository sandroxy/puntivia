package com.sandrox.puntivia.inspector;

import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.sandrox.puntivia.inspector.R.string.*;

/** The two clocks share a fixed width so a changing section or fix count cannot move them. */
final class InspectorTrackReadout extends LinearLayout {
    private final InspectorViews u;
    private final long duration;
    final String durationText;
    final TextView elapsed, section, total;
    private final TextPaint statusPaint;
    private final float textSize, timeWidth;
    private String full = "", compact = "", minimum = "";
    private long lastUnit = -1;

    InspectorTrackReadout(InspectorViews u, long duration) {
        super(u.context);
        this.u = u;
        this.duration = duration;
        // A compact status can have a different baseline. Keep the playback buttons stationary.
        setBaselineAligned(false);
        setGravity(Gravity.CENTER_VERTICAL);
        elapsed = label("trackElapsed", Gravity.LEFT, false);
        section = label("trackSection", Gravity.CENTER, true);
        total = label("trackTotal", Gravity.RIGHT, false);
        durationText = InspectorTrackRuler.elapsed(duration, duration);
        total.setText(durationText);
        textSize = total.getTextSize();
        timeWidth = (float)Math.ceil(total.getPaint().measureText(durationText)) + 1;
        statusPaint = new TextPaint(section.getPaint());
        // CJK fallback glyphs can exceed the Latin font's reported line height.
        setMinimumHeight(Math.max(u.dp(20), (int)Math.ceil(textSize * 1.5f)));
        section.setPadding(u.dp(6), 0, u.dp(6), 0);
    }

    private TextView label(String id, int gravity, boolean status) {
        TextView label = u.text(12, status ? InspectorOptics.etch(u) : u.sub, status);
        label.setTag("puntivia." + id);
        label.setGravity(gravity);
        label.setSingleLine();
        addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, status ? 1 : 0));
        return label;
    }

    void display(long progress) {
        long unit = duration < 1000 ? progress : progress / 1000;
        if (unit == lastUnit) return;
        lastUnit = unit;
        elapsed.setText(InspectorTrackRuler.elapsed(progress, duration));
    }

    void showSection(int ordinal, int count, int repeated) {
        String ratio = ordinal + "/" + count;
        minimum = ratio;
        if (repeated > 0) {
            String detail = count == 1 ? u.s(pv_track_count, repeated) : ratio;
            full = u.s(pv_track_same) + " · " + detail;
            compact = u.s(pv_track_same_short) + (count == 1 ? " ×" + repeated : " · " + ratio);
        } else {
            full = u.s(pv_track_section, ordinal, count);
            compact = ratio;
        }
        section.setContentDescription(full);
        requestLayout();
    }

    void showResume(int ordinal,int count,String reason,String pause) {
        String ratio=ordinal+"/"+count;
        String suffix=pause==null ? "" : " "+pause;
        minimum=ratio;
        compact=ratio+" · "+reason;
        full=compact+suffix;
        section.setContentDescription(full);
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int side = Math.min((int)timeWidth, Math.round(width * .28f));
        elapsed.getLayoutParams().width = total.getLayoutParams().width = side;
        float size = textSize * Math.min(1, side / timeWidth);
        elapsed.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        total.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        int middle = Math.max(0, width - 2 * side - section.getPaddingLeft() - section.getPaddingRight());
        String value = statusPaint.measureText(full) <= middle ? full : compact;
        if (statusPaint.measureText(value)*.65f > middle) value = minimum;
        if (!value.contentEquals(section.getText())) section.setText(value);
        float scale = Math.min(1, middle / Math.max(1, statusPaint.measureText(value)));
        section.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize * Math.max(.65f, scale));
        super.onMeasure(widthSpec, heightSpec);
    }
}

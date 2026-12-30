package com.sandrox.puntivia.inspector;

import android.view.*;
import android.widget.*;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Request metadata stays distinct from the counts and marks drawn from retained observations. */
final class InspectorRequestEntry extends LinearLayout {
    private final InspectorViews ui;
    private final TextView time, duration, count, unit, result, quantities;
    private final LinearLayout clock, amount;
    private final InspectorRecordingMarks sketch;
    private boolean stacked, multiple;
    private int naturalWidth;
    private final InspectorRequestSignal ticks, signal;

    InspectorRequestEntry(InspectorToolLayout layout) {
        super(layout.u.context);
        ui = layout.u;
        setOrientation(VERTICAL);
        LinearLayout heading = ui.row();
        heading.setBaselineAligned(false);
        time = ui.text(22,ui.ink,false);
        time.setTypeface(ui.numericSerif);
        time.setMaxLines(1);
        clock=ui.row();
        clock.setBaselineAligned(false);
        clock.addView(time);
        duration = ui.text(12,ui.sub,true);
        duration.setPadding(ui.dp(8),0,ui.dp(8),0);
        clock.addView(duration);
        heading.addView(clock);
        signal = new InspectorRequestSignal(ui,true);
        heading.addView(signal,new LayoutParams(0,ui.dp(18),1));
        amount=ui.row();
        amount.setGravity(Gravity.BOTTOM);
        count=ui.text(21,ui.ink,false);
        count.setTypeface(ui.numericSerif);
        amount.addView(count);
        unit=ui.text(12,ui.ink,true);
        unit.setPadding(ui.dp(4),0,ui.dp(8),0);
        amount.addView(unit);
        heading.addView(amount);
        heading.addView(ui.icon(R.drawable.pv_chevron,ui.sub),layout.lp(12,16));
        addView(heading);
        layout.gap(this,6);
        LinearLayout body = ui.row(), words = ui.column();
        result = ui.text(13,ui.sub,false);
        words.addView(result);
        ticks = new InspectorRequestSignal(ui,false);
        words.addView(ticks,new LayoutParams(-1,ui.dp(32)));
        quantities = ui.text(13,ui.ink,true);
        quantities.setPadding(0,ui.dp(4),0,0);
        words.addView(quantities);
        layout.flexible(body,words);
        sketch = new InspectorRecordingMarks(ui,false);
        LayoutParams frame = layout.lp(88,68);
        frame.leftMargin = ui.dp(10);
        body.addView(sketch,frame);
        addView(body);
    }

    private int widthOf(TextView label) {
        return label.getVisibility()==GONE ? 0
                : (int)Math.ceil(label.getPaint().measureText(label.getText().toString()));
    }

    // Keep the time and count intact. On compact rows put the duration and unit under their values.
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        boolean compact=MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED
                && MeasureSpec.getSize(widthSpec)<naturalWidth;
        if (compact!=stacked) {
            stacked=compact;
            clock.setOrientation(compact ? VERTICAL : HORIZONTAL);
            amount.setOrientation(compact ? VERTICAL : HORIZONTAL);
            amount.setGravity(compact ? Gravity.END : Gravity.BOTTOM);
            duration.setPadding(compact ? 0 : ui.dp(8),0,ui.dp(8),0);
            time.setTextSize(compact ? 18 : 22);
            count.setTextSize(compact ? 21 : multiple ? 28 : 21);
        }
        super.onMeasure(widthSpec,heightSpec);
    }

    private String elapsed(long ms) {
        if (ms < 1000) return ms+" ms";
        if (ms < 60000) return String.format(Locale.ROOT,"%.1f s",ms/1000.0);
        long seconds = ms/1000;
        return seconds < 3600 ? ui.s(pv_reading_minutes,seconds/60,seconds%60)
                : ui.s(pv_reading_hours,seconds/3600,seconds/60%60);
    }

    private void part(SpannableStringBuilder value, String label, int color) {
        if (value.length()>0) value.append("    ");
        value.append(label,new ForegroundColorSpan(color),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    void bind(InspectorHistoryText text, InspectorRequestReading.Card card, Integer matches,
              boolean precise, boolean last, Long from, Long until) {
        InspectorHistoryDatabase.Record r = card.request;
        multiple=card.retained>1;
        int inset=ui.dp(multiple ? 14 : 11);
        setPadding(0,inset,0,inset);
        setTag("puntivia.historyRequest."+r.id);
        setBackground(last ? null : InspectorOptics.rule(ui.outline,1));
        time.setText(text.readingTime(r.receivedAtMs,precise));
        String end = r.fields.get("endedAtMs");
        long span = end == null ? -1 : Long.parseLong(end)-r.receivedAtMs;
        duration.setVisibility(span < 0 ? GONE : VISIBLE);
        if (span >= 0) duration.setText(elapsed(span));
        boolean failed = "failed".equals(r.outcome);
        String status = text.status(r);
        if (failed && "timeout".equals(r.fields.get("errorCode")) && "firstFix".equals(r.fields.get("errorStage")))
            status = ui.s(pv_first_timeout);
        else if (failed && r.fields.containsKey("nativeCode")) status += " · "+r.fields.get("nativeCode");
        String total = r.fields.get("callbackCount");
        boolean mismatch = total!=null && !Integer.toString(card.retained).equals(total);
        int color=card.retained==0 ? ui.sub : ui.ink;
        count.setTextColor(color);
        unit.setTextColor(color);
        time.setTextSize(22);
        count.setTextSize(multiple ? 28 : 21);
        count.setText(String.format(Locale.ROOT,"%,d",card.retained));
        unit.setText(mismatch ? pv_reading_kept : card.retained==1 ? pv_reading_single : pv_reading_received);
        naturalWidth=widthOf(time)+widthOf(duration)+widthOf(count)+widthOf(unit)+ui.dp(44)
                +(card.arrival==null ? 0 : ui.dp(30));
        if (stacked) {
            time.setTextSize(18);
            count.setTextSize(21);
        }
        List<String> parts = new ArrayList<>();
        parts.add(ui.s("map".equals(r.fields.get("origin")) ? pv_reading_map : pv_reading_caller));
        parts.add(ui.s("single".equals(r.fields.get("profile")) ? pv_profile_once : pv_profile_watch));
        if (card.samePosition) parts.add(ui.s(pv_reading_same));
        if (card.retained==1 && card.accepted==1) {
            if (card.source!=null) parts.add(ObservationChartFace.label(ui,card.source.toLowerCase(Locale.ROOT)));
            if (card.accuracy!=null) parts.add(String.format(Locale.ROOT,"±%.1f m",card.accuracy));
        }
        if (card.retained==0 && !"0".equals(total)) parts.add(ui.s(pv_reading_no_detail));
        parts.add(status);
        result.setText(String.join(" · ",parts));
        result.setTextColor(failed ? ui.bad : ui.sub);
        signal.display(card,from,until);
        sketch.setVisibility(card.preview.points()>1 ? VISIBLE : GONE);
        sketch.display(card.preview);
        ticks.setVisibility(multiple ? VISIBLE : GONE);
        ticks.display(card,from,until);
        SpannableStringBuilder value = new SpannableStringBuilder();
        if (mismatch) part(value,ui.s(pv_reading_total,total),ui.sub);
        if (multiple && card.accepted>0) part(value,ui.s(pv_reading_used,card.accepted),ticks.used);
        if (card.discarded>0) part(value,ui.s(pv_reading_skipped,card.discarded),ticks.skipped);
        int errors=card.retained-card.accepted-card.discarded;
        if (errors>0) part(value,ui.s(pv_reading_error,errors),ticks.error);
        if (from!=null && r.receivedAtMs<from) part(value,ui.s(pv_history_span_earlier),ui.accent);
        if (matches!=null) {
            String label=matches==0 && (from!=null || until!=null)
                    ? ui.s(pv_history_span_no_receipt) : ui.s(pv_reading_matched,matches);
            part(value,label,ui.accent);
        }
        quantities.setText(value);
        quantities.setVisibility(value.length()==0 ? GONE : VISIBLE);
    }
}

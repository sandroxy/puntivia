package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.TypedValue;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Space;
import android.widget.ImageView;
import java.util.Locale;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A read-only instrument attached to the existing map and playback clock. */
final class InspectorTrackAnalysis extends LinearLayout {
    interface Listener { void display(Filter filter, Pair pair, boolean seek); }
    private final InspectorTrack track;
    private final InspectorViews u;
    private final InspectorHistoryText history;
    private final InspectorTrackPlot plot;
    private final TextView spacing, number, interval, labels, peak, summary;
    private final ImageView previous, next;
    private final LinearLayout legend;
    private final TextPaint measure = new TextPaint();
    private final String[] titles = new String[Filter.values().length];
    private final float legendSize, sourceSize;
    private String firstSource = "", secondSource;
    private int legendWidth = -1;
    private final Listener change;
    private Filter filter = Filter.ALL;
    private int selection = -1, anchor;
    private boolean atReading;

    InspectorTrackAnalysis(InspectorViews u, InspectorTrack track, InspectorHistoryText history,
                           Listener change, Runnable inspect) {
        super(u.context);
        this.u = u;
        this.track = track;
        this.history = history;
        this.change = change;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(u.dp(16),u.dp(14),u.dp(16),u.dp(14));
        spacing = label(12,InspectorOptics.etch(u),Gravity.LEFT);
        number = label(30,u.ink,Gravity.LEFT);
        number.setTag("puntivia.trackPairDistance");
        number.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        interval = label(12,u.sub,Gravity.RIGHT);
        labels = u.text(15,u.ink,true);
        labels.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        sourceSize = labels.getTextSize();
        labels.setTag("puntivia.trackPairLabels");
        row(spacing,interval,19);
        row(number,labels,39);
        addView(new Space(u.context),new LayoutParams(-1,u.dp(2)));
        plot = new InspectorTrackPlot(u,track,this::select);
        addView(plot,new LayoutParams(-1,u.dp(92)));
        legend = u.row();
        legend.setBaselineAligned(false);
        int[] keys = {pv_track_all_pairs,pv_track_changed,pv_track_unchanged};
        legendSize = Math.min(u.dp(16),TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,13,
                getResources().getDisplayMetrics()));
        for (Filter f : Filter.values()) {
            TextView tab = u.text(13,u.sub,true);
            tab.setGravity(Gravity.CENTER);
            tab.setMaxLines(2);
            tab.setPadding(u.dp(3),0,u.dp(3),0);
            titles[f.ordinal()] = u.s(keys[f.ordinal()])+"  "+track.profile.series(f).pairs.size();
            tab.setText(titles[f.ordinal()]);
            tab.setContentDescription(u.s(pv_track_comparison)+", "+tab.getText());
            u.markAction(tab,"trackFilter"+f.ordinal());
            tab.setOnClickListener(v -> compare(f,false));
            tab.setForeground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x16000000),
                    null,u.shape(android.graphics.Color.WHITE,16,false)));
            legend.addView(tab,new LayoutParams(0,-1,1));
        }
        LayoutParams tabs = new LayoutParams(-1,u.dp(44));
        tabs.topMargin = u.dp(3);
        addView(legend,tabs);
        LinearLayout actions = u.row();
        actions.setBaselineAligned(false);
        previous = step(false);
        next = step(true);
        summary = control("PairInfo",pv_track_pair_info,inspect);
        peak = control("Peak",pv_track_pair_jump,() -> select(series().peak));
        actions.addView(previous,u.square(48));
        actions.addView(summary,slot(.57f));
        actions.addView(peak,slot(.43f));
        actions.addView(new Space(u.context),new LayoutParams(u.dp(8),1));
        actions.addView(next,u.square(48));
        LayoutParams footer = new LayoutParams(-1,u.dp(48));
        footer.topMargin = u.dp(7);
        addView(actions,footer);
    }

    private void row(TextView left, TextView right, int height) {
        LinearLayout row = u.row();
        row.setBaselineAligned(false);
        row.addView(left,new LayoutParams(0,-1,.48f));
        row.addView(new Space(u.context),new LayoutParams(u.dp(4),1));
        row.addView(right,new LayoutParams(0,-1,.52f));
        addView(row,new LayoutParams(-1,u.dp(height)));
    }

    private LayoutParams slot(float weight) {
        LayoutParams lp = new LayoutParams(0,-1,weight);
        lp.leftMargin = u.dp(8);
        return lp;
    }

    private TextView label(int size,int color,int gravity) {
        TextView label = u.text(size,color,true);
        label.setGravity(gravity|Gravity.CENTER_VERTICAL);
        label.setMaxLines(1);
        if (Build.VERSION.SDK_INT>=26) {
            label.setAutoSizeTextTypeUniformWithConfiguration(u.dp(Math.max(9,size*3/5)),
                    Math.max(u.dp(size),Math.round(label.getTextSize())),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        }
        return label;
    }

    private TextView control(String id,int title,Runnable action) {
        TextView button = u.text(13,u.ink,true);
        button.setGravity(Gravity.CENTER);
        button.setPadding(u.dp(4),0,u.dp(4),0);
        u.markAction(button,"track"+id);
        InspectorActionButton.style(button,u,false,false,10,InspectorActionButton.Elevation.ON_FACE);
        button.setContentDescription(u.s(title));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private ImageView step(boolean forward) {
        ImageView image = new ImageView(u.context);
        image.setImageResource(forward ? R.drawable.pv_track_next : R.drawable.pv_track_previous);
        image.setContentDescription(u.s(forward ? pv_track_pair_newer : pv_track_pair_older));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(u.dp(13),u.dp(13),u.dp(13),u.dp(13));
        u.markAction(image,forward ? "trackPairNext" : "trackPairPrevious");
        InspectorActionButton.style(image,u,false,false,24,InspectorActionButton.Elevation.ON_FACE);
        image.setOnClickListener(v -> select(selection+(forward ? 1 : -1)));
        return image;
    }

    private Series series() { return track.profile.series(filter); }
    Pair pair() { return selection < 0 ? null : series().pairs.get(selection); }

    void enter(int index) {
        anchor = index;
        atReading = false;
        compare(Filter.ALL,true);
    }

    private void compare(Filter value,boolean entering) {
        if (!entering && value == filter) return;
        filter = value;
        int ink = InspectorTrackPlot.tint(u,filter);
        for (int i=0;i<legend.getChildCount();i++) {
            boolean active = i == filter.ordinal();
            TextView item = (TextView)legend.getChildAt(i);
            item.setSelected(active);
            item.setTextColor(active ? ink : u.sub);
        }
        updateActions();
        selection = series().near(anchor,track.stops);
        refresh(!entering);
        invalidate();
    }

    // All source labels use the same type size. Wrap every count together before shrinking a single tab.
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
        if (width > 0 && width != legendWidth) {
            legendWidth = width;
            float slot = width/3f-u.dp(8);
            measure.set(((TextView)legend.getChildAt(0)).getPaint());
            measure.setTextSize(legendSize);
            float widest = 0;
            for (String title : titles) widest = Math.max(widest,measure.measureText(title));
            boolean stacked = widest*u.dp(11) > slot*legendSize;
            if (stacked) {
                widest = 0;
                for (String title : titles) for (String part : title.split("  "))
                    widest = Math.max(widest,measure.measureText(part));
            }
            float size = Math.min(stacked ? u.dp(13) : legendSize,legendSize*slot/widest);
            for (int i=0;i<titles.length;i++) {
                TextView tab = (TextView)legend.getChildAt(i);
                tab.setText(stacked ? titles[i].replace("  ","\n") : titles[i]);
                tab.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
            }
            updateActions();
            layOutSources();
        }
        super.onMeasure(widthSpec,heightSpec);
    }

    private void updateActions() {
        double total = track.profile.all.meters;
        String caption = u.s(filter==Filter.ALL ? pv_track_pair_total : pv_track_coverage);
        String reading = filter==Filter.ALL ? distance(total) : total==0 ? "—" : percent(series().meters/total);
        double maximum = series().maximum();
        String value = maximum>0 ? distance(maximum) : "";
        String[][] words = {{caption,reading+" ↗"},maximum>0 ? new String[]{u.s(pv_track_pair_peak),value}
                : new String[]{u.s(pv_track_pair_peak)}};
        float inner = legendWidth-u.dp(120);
        if (inner<=0) return;
        float[] room = {inner*.57f-u.dp(10),inner*.43f-u.dp(10)};
        measure.set(summary.getPaint());
        measure.setTextSize(u.dp(13));
        boolean stacked = actionSize(words,room,false)<u.dp(1)*0.7f+u.dp(10);
        float size = actionSize(words,room,stacked);
        TextView[] buttons = {summary,peak};
        for (int i=0;i<buttons.length;i++) {
            buttons[i].setMaxLines(stacked ? 2 : 1);
            buttons[i].setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
            buttons[i].setText(android.text.TextUtils.join(stacked ? "\n" : " ",words[i]));
        }
        summary.setContentDescription(u.s(pv_track_pair_info)+", "+caption+" "+reading);
        peak.setEnabled(maximum>0);
        peak.setContentDescription(u.s(pv_track_pair_jump)+(maximum>0 ? ", "+value : ""));
    }

    private float actionSize(String[][] words,float[] room,boolean stacked) {
        float scale = 1;
        for (int i=0;i<words.length;i++) {
            String[] lines = stacked ? words[i] : new String[]{android.text.TextUtils.join(" ",words[i])};
            for (String line : lines) scale = Math.min(scale,room[i]/measure.measureText(line));
        }
        return Math.max(1,measure.getTextSize()*scale);
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);
        float x = legend.getLeft()+legend.getWidth()*(filter.ordinal()+.5f)/3;
        float y = legend.getBottom()-u.dp(1);
        rule.setColor(u.outline);
        rule.setStrokeWidth(u.dp(1));
        canvas.drawLine(legend.getLeft(),y,legend.getRight(),y,rule);
        rule.setColor(InspectorTrackPlot.tint(u,filter));
        rule.setStrokeWidth(u.dp(2));
        canvas.drawLine(x-u.dp(20),y,x+u.dp(20),y,rule);
    }
    private final android.graphics.Paint rule = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    private void select(int position) {
        if (position<0 || position>=series().pairs.size()) return;
        if (selection==position && atReading) return;
        selection = position;
        refresh(true);
    }

    private String sourceName(String raw) {
        if ("network".equalsIgnoreCase(raw)) return u.s(pv_track_network_unspecified);
        return history.source(raw);
    }

    // Break only at the arrow when a pair will not fit at a readable size.
    private void layOutSources() {
        float room = (legendWidth-u.dp(4))*.52f-1;
        String line = secondSource == null ? firstSource : firstSource+" → "+secondSource;
        measure.set(labels.getPaint());
        measure.setTextSize(sourceSize);
        float width = measure.measureText(line);
        boolean split = room > 0 && secondSource != null && width*u.dp(12) > room*sourceSize;
        if (split) width = Math.max(measure.measureText(firstSource),measure.measureText("→ "+secondSource));
        float size = room > 0 && width > 0 ? sourceSize*Math.min(1f,room/width) : sourceSize;
        labels.setTextSize(TypedValue.COMPLEX_UNIT_PX,split ? Math.min(size,u.dp(15)) : size);
        labels.setMaxLines(split ? 2 : 1);
        labels.setText(split ? firstSource+"\n→ "+secondSource : line);
        labels.setContentDescription(line);
    }

    private void refresh(boolean seek) {
        previous.setEnabled(selection>0);
        next.setEnabled(selection>=0 && selection+1<series().pairs.size());
        Pair p = pair();
        if (p != null) {
            InspectorTrack.Stop a=track.stops.get(p.end-1), b=track.stops.get(p.end);
            if (seek) { anchor = p.end; atReading = true; }
            spacing.setText(u.s(pv_track_pair)+"  ·  "+p.end+" → "+(p.end+1));
            interval.setText(u.s(track.receiptTimeline ? pv_track_receipt_delta : pv_track_sample_delta)
                    +"  "+String.format(Locale.ROOT,"%d.%03d s",(b.timeMs-a.timeMs)/1000,(b.timeMs-a.timeMs)%1000));
            String text = distance(p.meters);
            SpannableString face = new SpannableString(text);
            int offset = text.lastIndexOf(' ');
            face.setSpan(new RelativeSizeSpan(.6f),offset,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            face.setSpan(new ForegroundColorSpan(u.sub),offset,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            number.setText(face);
            firstSource = sourceName(a.source);
            secondSource = p.comparison == Filter.SAME ? null : sourceName(b.source);
        } else {
            spacing.setText(u.s(pv_track_comparison));
            interval.setText("");
            number.setText("—");
            firstSource = u.s(track.profile.same.pairs.isEmpty() && track.profile.changed.pairs.isEmpty()
                    ? pv_track_no_labels : filter==Filter.CHANGED ? pv_track_no_changes : pv_track_no_same);
            secondSource = null;
        }
        layOutSources();
        plot.display(filter,selection,spacing.getText()+" · "+number.getText()+" · "+labels.getContentDescription());
        change.display(filter,p,seek);
    }

    private String count(int n) { return n==1 ? u.s(pv_track_pair_one) : u.s(pv_track_pair_count,n); }

    private static String distance(double m) {
        if (m==0) return "0 m";
        if (m<.1) return "<0.1 m";
        return m>=1000 ? String.format(Locale.ROOT,"%.2f km",m/1000) : String.format(Locale.ROOT,"%.1f m",m);
    }

    private static String percent(double fraction) {
        if (fraction>0 && fraction<.0005) return "<0.1%";
        if (fraction<1 && fraction>=.9995) return ">99.9%";
        return String.format(Locale.ROOT,"%.1f%%",fraction*100);
    }

    private static int changeName(Change change) {
        switch (change) {
            case SATELLITE_NETWORK: return pv_track_satellite_network;
            case NETWORK_DETAIL: return pv_track_network_detail;
            case NETWORK_SUBTYPE: return pv_track_network_subtype;
            case LABEL_ONLY: return pv_track_labels_only;
            default: throw new AssertionError(change);
        }
    }

    private static int explanation(Pair p, InspectorTrack.Stop first) {
        if (p.comparison == null) return pv_track_unknown_note;
        if (p.sameLabelAcrossResults) return pv_track_same_label_note;
        if (p.comparison == Filter.SAME)
            return "network".equalsIgnoreCase(first.source) ? pv_track_network_same_note : 0;
        switch (p.change) {
            case SATELLITE_NETWORK: return pv_track_satellite_network_note;
            case NETWORK_DETAIL: return "network".equalsIgnoreCase(first.source)
                    ? pv_track_network_second_note : pv_track_network_first_note;
            case NETWORK_SUBTYPE: return pv_track_network_subtype_note;
            case LABEL_ONLY: return pv_track_labels_only_note;
            default: throw new AssertionError(p.change);
        }
    }

    private static String grouped(String value) {
        return value.replace(' ','\u00a0');
    }

    private String statistic(int title, int pairs, double meters) {
        double total = track.profile.all.meters;
        String share = total > 0 ? percent(meters/total) : "—";
        return u.s(title)+"   "+count(pairs)+"   ·   "+grouped(distance(meters))+"   ·   "+share;
    }

    void readings(Consumer<String> heading,Consumer<String> value,Consumer<String> note,Runnable trace) {
        InspectorTrackProfile profile = track.profile;
        Pair p = pair();
        if (p != null) {
            InspectorTrack.Stop a=track.stops.get(p.end-1), b=track.stops.get(p.end);
            heading.accept(u.s(pv_track_pair_selected)+"  ·  "+p.end+" → "+(p.end+1)+"    "+grouped(distance(p.meters)));
            note.accept(u.s(pv_track_pair_records)+"  "+a.report+" → "+b.report+"   ·   "
                    +u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled));
            value.accept(history.date(a.timeMs,true)+"   "+grouped(sourceName(a.source)));
            value.accept(history.date(b.timeMs,true)+"   "+grouped(sourceName(b.source)));
            int description = explanation(p,a);
            if (description != 0) note.accept(u.s(description));
        }
        trace.run();
        heading.accept(u.s(pv_track_pair_total)+"   "+grouped(distance(profile.all.meters)));
        value.accept(u.s(pv_track_stats,track.measured,track.retained,track.sections));
        for (Filter f : new Filter[]{Filter.CHANGED,Filter.SAME}) {
            Series group = profile.series(f);
            value.accept(statistic(f==Filter.CHANGED ? pv_track_changed : pv_track_unchanged,group.pairs.size(),group.meters));
        }
        int unknown = profile.all.pairs.size()-profile.same.pairs.size()-profile.changed.pairs.size();
        if (unknown>0) value.accept(u.s(pv_track_pair_unknown)+"   "+count(unknown));
        value.accept(u.s(pv_track_zeros)+"   "+count(profile.all.zeros));
        if (!profile.changed.pairs.isEmpty()) {
            heading.accept(u.s(pv_track_change_breakdown));
            for (Change change : Change.values()) {
                Total group = profile.total(change);
                if (group != null) value.accept(statistic(changeName(change),group.count,group.meters));
            }
        }
        note.accept(u.s(pv_track_share_note));
        note.accept(u.s(pv_track_label_note));
        if (track.receiptTimeline) note.accept(u.s(pv_track_receipt_note));
        note.accept(u.s(pv_track_pair_note));
    }
}

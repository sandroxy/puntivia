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
import com.sandrox.puntivia.inspector.InspectorTrackSpeeds.Mode;
import com.sandrox.puntivia.inspector.InspectorTrackIntervals.Clock;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A read-only instrument attached to the existing map and playback clock. */
final class InspectorTrackAnalysis extends LinearLayout {
    interface Listener { void display(Focus focus, boolean seek); }
    private final InspectorTrack track;
    private final InspectorViews u;
    private final InspectorHistoryText history;
    private final InspectorTrackPlot plot;
    private final InspectorTrackMetricTitle metricTitle;
    private final TextView number, interval, labels, peak, summary;
    private final LinearLayout comparisonBar;
    private final TextView singleLabel;
    private final TextView between;
    private final ImageView previous, next;
    private final LinearLayout legend;
    private final TextPaint measure = new TextPaint();
    private final String[] titles = new String[Filter.values().length];
    private final float legendSize, sourceSize;
    private String firstSource = "", secondSource;
    private int legendWidth = -1;
    private final Listener change;
    private Focus focus;
    private final LinearLayout metricButton, distribution;
    private final TextView recorded, range;
    private boolean atReading;

    InspectorTrackAnalysis(InspectorViews u, InspectorTrack track, InspectorHistoryText history,
                           Listener change, Consumer<Boolean> inspect, Runnable chooseMetric) {
        super(u.context);
        this.u = u;
        this.track = track;
        focus = new Focus(track);
        this.history = history;
        this.change = change;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(u.dp(16),u.dp(14),u.dp(16),u.dp(14));
        metricTitle = new InspectorTrackMetricTitle(u,track.measured);
        number = label(30,u.ink,Gravity.LEFT);
        number.setTag("puntivia.trackPairDistance");
        number.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        interval = label(12,u.sub,Gravity.RIGHT);
        labels = u.text(15,u.ink,true);
        labels.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        sourceSize = labels.getTextSize();
        labels.setTag("puntivia.trackPairLabels");
        LinearLayout top = u.row(), source = u.column();
        top.setBaselineAligned(false);
        metricButton = u.column();
        u.markAction(metricButton,"trackMetric");
        metricButton.addView(metricTitle,new LayoutParams(-1,u.dp(22)));
        metricButton.addView(number,new LayoutParams(-1,u.dp(36)));
        metricButton.setOnClickListener(view -> chooseMetric.run());
        metricButton.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x16000000),
                null,u.shape(android.graphics.Color.WHITE,12,false)));
        source.addView(interval,new LayoutParams(-1,u.dp(19)));
        source.addView(labels,new LayoutParams(-1,u.dp(39)));
        top.addView(metricButton,new LayoutParams(0,-1,.48f));
        top.addView(new Space(u.context),new LayoutParams(u.dp(4),1));
        top.addView(source,new LayoutParams(0,-1,.52f));
        addView(top,new LayoutParams(-1,u.dp(58)));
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
            tab.setOnClickListener(v -> compare(f));
            tab.setForeground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x16000000),
                    null,u.shape(android.graphics.Color.WHITE,16,false)));
            legend.addView(tab,new LayoutParams(0,-1,1));
        }
        LayoutParams tabs = new LayoutParams(-1,u.dp(44));
        tabs.topMargin = u.dp(3);
        addView(legend,tabs);
        distribution = u.row();
        distribution.setBaselineAligned(false);
        distribution.setVisibility(GONE);
        recorded = label(13,u.sub,Gravity.LEFT);
        range = label(13,u.sub,Gravity.RIGHT);
        recorded.setText(u.s(pv_track_recorded)+"  "+track.profile.accuracy.count+" / "+track.measured);
        range.setText(u.s(pv_track_range)+"  "+accuracyRange());
        distribution.addView(recorded,new LayoutParams(0,-1,.48f));
        distribution.addView(new Space(u.context),new LayoutParams(u.dp(6),1));
        distribution.addView(range,new LayoutParams(0,-1,.52f));
        addView(distribution,new LayoutParams(tabs));
        comparisonBar = u.row();
        comparisonBar.setBaselineAligned(false);
        comparisonBar.setVisibility(GONE);
        for (int n=0;n<2;n++) {
            int index = n;
            TextView tab = comparisonButton(.28f);
            tab.setOnClickListener(v -> chooseTab(index));
        }
        singleLabel = label(13,u.sub,Gravity.LEFT);
        singleLabel.setText(pv_track_source_single);
        comparisonBar.addView(singleLabel,new LayoutParams(0,-1,.64f));
        between = comparisonButton(.44f);
        u.markAction(between,"trackBetween");
        between.setTextColor(InspectorOptics.etch(u));
        between.setOnClickListener(v -> inspect.accept(true));
        addView(comparisonBar,new LayoutParams(tabs));
        LinearLayout actions = u.row();
        actions.setBaselineAligned(false);
        previous = step(false);
        next = step(true);
        summary = control("PairInfo",pv_track_pair_info,() -> inspect.accept(false));
        peak = control("Peak",pv_track_pair_jump,() -> {
            if (sources()) showSpacing(-1); else select(peakIndex());
        });
        actions.addView(previous,u.square(48));
        actions.addView(summary,slot(.57f));
        actions.addView(peak,slot(.43f));
        actions.addView(new Space(u.context),new LayoutParams(u.dp(8),1));
        actions.addView(next,u.square(48));
        LayoutParams footer = new LayoutParams(-1,u.dp(48));
        footer.topMargin = u.dp(7);
        addView(actions,footer);
    }

    private TextView comparisonButton(float weight) {
        TextView tab = label(13,u.ink,Gravity.CENTER);
        tab.setPadding(u.dp(3),0,u.dp(3),0);
        tab.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(u.dark ? 0x28ffffff : 0x16000000),
                null,u.shape(android.graphics.Color.WHITE,16,false)));
        comparisonBar.addView(tab,new LayoutParams(0,-1,weight));
        return tab;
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
        image.setOnClickListener(v -> select(focus.adjacent(forward ? 1 : -1)));
        return image;
    }

    boolean isAccuracy() { return focus.metric == Metric.ACCURACY; }
    int point() { return focus.point(); }
    Pair pair() { return focus.displayedPair(); }
    Metric metric() { return focus.metric; }
    boolean singlePoint() { return focus.singlePoint(); }
    private boolean sources() { return focus.metric == Metric.SOURCES; }
    private boolean hasTabs() { return sources() || isTiming() || isSpeed(); }
    String sourceReading() { return InspectorTrackSourcePlot.name(u,focus.source().label); }
    private int sourceTint() { return InspectorTrackSourcePlot.ink(u,focus.source().label); }
    private boolean isSpeed() { return focus.metric == Metric.SPEED; }
    private InspectorTrackSpeeds.Readings speedData() { return track.profile.speeds.get(focus.speed); }
    private int peakIndex() {
        if (isSpeed()) return speedData().peak;
        return isTiming() ? readings().longest : isAccuracy() ? track.profile.accuracy.largest : focus.series().peak;
    }
    private int activeTab() { return sources() ? (focus.isolated ? 1 : 0) : isSpeed() ? focus.speed.ordinal() : focus.clock.ordinal(); }
    private int tabInk() { return sources() ? (focus.isolated ? sourceTint() : InspectorOptics.etch(u)) : isSpeed() ? InspectorTrackSpeedPlot.ink(u,focus.speed) : InspectorTrackPlot.intervalInk(u); }
    boolean isTiming() { return focus.metric == Metric.INTERVALS; }
    int detailsTitle() { return sources() ? pv_track_source_summary : isSpeed() ? pv_track_speeds : isTiming() ? pv_track_intervals : isAccuracy() ? pv_track_accuracy_info : pv_track_pair_info; }
    private InspectorTrackIntervals.Readings readings() { return track.profile.intervals.get(focus.clock); }
    private String duration(Long ms) { return ms == null ? u.s(pv_track_report_missing) : InspectorReportSheet.interval(ms); }
    private Long value(Clock clock) {
        int index = focus.intervalIndex();
        return index < 0 ? null : track.profile.intervals.get(clock).values[index];
    }
    String intervalReading() { return duration(value(focus.clock)); }
    String intervalHint() {
        Pair pair = focus.intervalPair();
        return u.s(focus.clock.title())+(pair == null ? "" : "  ·  "+pairName(pair));
    }

    void isolate(InspectorTrackSources.Group group) {
        int target = group.nearest(point());
        boolean seek = target != point();
        if (seek) focus.select(target);
        focus.isolated = true;
        configure();
        refresh(seek);
    }

    void showSpacing(int end) {
        focus.showSpacing(end);
        atReading = false;
        configure();
        refresh(end >= 0);
    }

    private void chooseTab(int index) {
        if (index == activeTab()) return;
        if (sources()) {
            focus.isolated = index == 1;
            configure();
            refresh(false);
            return;
        }
        if (isSpeed()) focus.speed = Mode.values()[index];
        else focus.clock = Clock.values()[index];
        presentMetric(isSpeed());
    }
    Focus selection() { return focus; }
    void restore(Focus selection,boolean visible) {
        focus=selection;
        if (visible) {
            configure();
            refresh(false);
        }
    }

    void resumeAt(int index) {
        if (point()!=index) {
            Metric metric=focus.metric;
            focus.showSpacing(index);
            focus.metric=metric;
        }
        atReading=false;
        configure();
        refresh(false);
    }

    void enter(int index) {
        focus.compare(Filter.ALL,index);
        focus.clock = track.receiptTimeline ? Clock.RECEIVED : Clock.SAMPLED;
        atReading = false;
        configure();
        refresh(false);
    }

    private void compare(Filter value) {
        if (value == focus.filter()) return;
        focus.compare(value,focus.point());
        configure();
        refresh(pair()!=null);
    }

    void showMetric(Metric metric) {
        if (metric == focus.metric) return;
        focus.isolated = false;
        focus.metric = metric;
        presentMetric(false);
    }

    private void presentMetric(boolean morph) {
        atReading = false;
        if (Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()) {
            for (View view : new View[]{plot,number,labels}) {
                if (view == plot && morph) continue;
                view.animate().cancel();
                view.setAlpha(0.4f);
                view.animate().alpha(1).setDuration(180).start();
            }
        }
        configure();
        refresh(false);
    }

    private void configure() {
        boolean accuracy = isAccuracy();
        legend.setVisibility(focus.metric == Metric.SPACING ? VISIBLE : GONE);
        comparisonBar.setVisibility(hasTabs() ? VISIBLE : GONE);
        boolean single = sources() && track.profile.sources.groups.size() == 1;
        singleLabel.setVisibility(single ? VISIBLE : GONE);
        if (hasTabs()) {
            for (int n=0;n<2;n++) {
                Clock clock = Clock.values()[n];
                Mode speed = Mode.values()[n];
                TextView tab = (TextView)comparisonBar.getChildAt(n);
                tab.setVisibility(single ? GONE : VISIBLE);
                if (sources()) {
                    u.markAction(tab,n == 0 ? "trackAllSources" : "trackOnlySource");
                    tab.setContentDescription(u.s(n == 0 ? pv_track_source_all : pv_track_source_switch));
                    tab.setText(n == 0 ? pv_track_source_all : pv_track_source_only);
                    tab.setEnabled(true);
                    tab.setSelected(n == activeTab());
                    tab.setTextColor(n == activeTab() ? tabInk() : u.sub);
                    ((LayoutParams)tab.getLayoutParams()).weight = .32f;
                    continue;
                }
                boolean available = isSpeed() || clock == Clock.RECEIVED || track.profile.intervals.sampled.count > 0;
                String id = isSpeed() ? (n == 0 ? "ReportedSpeed" : "BetweenSpeed") : (n == 0 ? "SampleClock" : "ReceiptClock");
                u.markAction(tab,"track"+id);
                tab.setContentDescription(u.s(isSpeed() ? speed.title() : clock.title()));
                tab.setText(u.s(isSpeed() ? speed.caption() : clock.caption()));
                tab.setEnabled(available);
                tab.setSelected(n == activeTab());
                tab.setTextColor(!available ? (u.sub & 0xffffff) | 0x82000000 : n == activeTab() ? tabInk() : u.sub);
                ((LayoutParams)tab.getLayoutParams()).weight = isSpeed() ? .32f : .28f;
            }
            ((LayoutParams)between.getLayoutParams()).weight = isSpeed() || sources() ? .36f : .44f;
            comparisonBar.requestLayout();
        }
        distribution.setVisibility(accuracy ? VISIBLE : GONE);
        previous.setContentDescription(u.s(singlePoint() ? pv_track_previous : pv_track_pair_older));
        next.setContentDescription(u.s(singlePoint() ? pv_track_next : pv_track_pair_newer));
        number.setTag(sources() ? "puntivia.trackSource" : isSpeed() ? "puntivia.trackSpeed" : isTiming() ? "puntivia.trackInterval" : accuracy ? "puntivia.trackAccuracy" : "puntivia.trackPairDistance");
        Filter filter = focus.filter();
        int ink = InspectorTrackPlot.tint(u,filter);
        for (int i=0;i<legend.getChildCount();i++) {
            boolean active = i == filter.ordinal();
            TextView item = (TextView)legend.getChildAt(i);
            item.setSelected(active);
            item.setTextColor(active ? ink : u.sub);
        }
        updateActions();
        invalidate();
    }

    // All source labels use the same type size. Wrap every count together before shrinking a single tab.
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
        if (width > 0 && width != legendWidth) {
            legendWidth = width;
            if (sources()) setSourceTitle(sourceReading());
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
        String caption, reading, peakLabel, value;
        boolean canJump;
        if (sources()) {
            caption = u.s(pv_track_source_summary);
            peakLabel = u.s(pv_track_pair);
            reading = value = "";
            canJump = true;
        } else if (isSpeed()) {
            InspectorTrackSpeeds.Readings data = speedData();
            caption = u.s(singlePoint() ? pv_track_median : pv_track_speed_average);
            Double summary = singlePoint() ? data.median : track.profile.speeds.average();
            reading = summary == null ? "—" : InspectorTrackSpeeds.format(summary);
            peakLabel = u.s(pv_track_pair_peak);
            canJump = data.maximum() != null && data.maximum() > 0;
            value = data.maximum() == null ? "" : InspectorTrackSpeeds.format(data.maximum());
        } else if (isTiming()) {
            InspectorTrackIntervals.Readings data = readings();
            caption = u.s(pv_track_median);
            reading = data.medianMs == null ? "—" : duration(data.medianMs);
            peakLabel = u.s(pv_track_longest);
            canJump = data.maximum() != null && data.maximum() > 0;
            value = data.maximum() == null ? "" : duration(data.maximum());
        } else {
            double total = track.profile.all.meters;
            Filter filter = focus.filter();
            Accuracy stats = track.profile.accuracy;
            caption = u.s(isAccuracy() ? pv_track_median : filter==Filter.ALL ? pv_track_pair_total : pv_track_coverage);
            reading = isAccuracy() ? (stats.median == null ? "—" : distance(stats.median))
                    : filter==Filter.ALL ? distance(total) : total==0 ? "—" : percent(focus.series().meters/total);
            double maximum = isAccuracy() ? (stats.maximum == null ? 0 : stats.maximum) : focus.series().maximum();
            canJump = maximum > 0;
            value = isAccuracy() && stats.maximum != null || canJump ? distance(maximum) : "";
            peakLabel = u.s(isAccuracy() ? pv_track_largest : pv_track_pair_peak);
        }
        String[][] words = {sources() ? new String[]{caption+" ↗"} : new String[]{caption,reading+" ↗"},value.isEmpty() ? new String[]{peakLabel} : new String[]{peakLabel,value}};
        float inner = legendWidth-u.dp(120);
        if (inner<=0) return;
        float[] room = {inner*.57f-u.dp(10),inner*.43f-u.dp(10)};
        measure.set(summary.getPaint());
        measure.setTextSize(u.dp(13));
        // The source actions have no second reading. Keep the arrow with the title.
        if (sources() && actionSize(words,room,false)<u.dp(11))
            words[0] = new String[]{u.s(pv_track_source_summary_short)+" ↗"};
        boolean stacked = !sources() && actionSize(words,room,false)<u.dp(1)*0.7f+u.dp(10);
        // Keep long readings in the header and details when they would crowd the actions.
        if ((isTiming() || isSpeed()) && stacked && actionSize(words,room,true)<u.dp(9)) {
            words = new String[][]{{caption+" ↗"},{peakLabel}};
            stacked = false;
        }
        float size = actionSize(words,room,stacked);
        TextView[] buttons = {summary,peak};
        for (int i=0;i<buttons.length;i++) {
            buttons[i].setMaxLines(stacked ? 2 : 1);
            buttons[i].setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
            buttons[i].setText(android.text.TextUtils.join(stacked ? "\n" : " ",words[i]));
        }
        summary.setContentDescription(sources() ? caption : u.s(detailsTitle())+", "+caption+" "+reading);
        peak.setEnabled(canJump);
        peak.setContentDescription(u.s(sources() ? pv_track_pair : isSpeed() ? pv_track_speed_peak_jump : isTiming() ? pv_track_longest_jump : isAccuracy() ? pv_track_accuracy_jump : pv_track_pair_jump)+(!value.isEmpty() ? ", "+value : ""));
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
        LinearLayout strip = hasTabs() ? comparisonBar : isAccuracy() ? distribution : legend;
        float y = strip.getBottom()-u.dp(1);
        rule.setColor(u.outline);
        rule.setStrokeWidth(u.dp(1));
        canvas.drawLine(strip.getLeft(),y,strip.getRight(),y,rule);
        if (isAccuracy() || singleLabel.getVisibility() == VISIBLE) return;
        View item = strip.getChildAt(hasTabs() ? activeTab() : focus.filter().ordinal());
        float x = strip.getLeft()+item.getLeft()+item.getWidth()*.5f;
        rule.setColor(hasTabs() ? tabInk() : InspectorTrackPlot.tint(u,focus.filter()));
        rule.setStrokeWidth(u.dp(2));
        canvas.drawLine(x-u.dp(20),y,x+u.dp(20),y,rule);
    }
    private final android.graphics.Paint rule = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    private void select(int position) {
        if (position<0 || position>=focus.count()) return;
        if (focus.selection()==position && atReading) return;
        focus.select(position);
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

    String spacingReading() { return focus.pair() == null ? "—" : distance(focus.pair().meters); }
    String accuracyReading() {
        Double radius = track.stops.get(point()).accuracy;
        return radius == null ? u.s(pv_track_report_missing) : distance(radius);
    }
    String pointName() { return u.s(pv_track_report_point,point()+1); }
    private String pairName(Pair pair) { return pair.end+" → "+(pair.end+1); }
    String pairHint() {
        Pair pair = focus.pair();
        if (pair != null) return u.s(pv_track_report_pair)+"  ·  "+pairName(pair);
        if (track.profile.same.pairs.isEmpty() && track.profile.changed.pairs.isEmpty()) return u.s(pv_track_no_labels);
        return u.s(focus.filter()==Filter.CHANGED ? pv_track_no_changes : pv_track_no_same);
    }
    private String accuracyRange() {
        Accuracy data = track.profile.accuracy;
        if (data.minimum == null) return "—";
        if (data.minimum.equals(data.maximum)) return distance(data.minimum);
        String left = distance(data.minimum), right = distance(data.maximum);
        if (left.endsWith(" m") && right.endsWith(" m")) return left.substring(0,left.length()-2)+"–"+right;
        return left+" – "+right;
    }

    private Double speedValue(Mode mode) {
        int index = mode == Mode.REPORTED ? point() : focus.intervalIndex();
        return index < 0 ? null : track.profile.speeds.get(mode).values[index];
    }
    private String speedString(Mode mode) {
        Double value = speedValue(mode);
        return value == null ? u.s(mode == Mode.REPORTED ? pv_track_report_missing : pv_track_speed_missing) : InspectorTrackSpeeds.format(value);
    }
    private String speedReference(Mode mode) {
        if (mode == Mode.REPORTED) return pointName();
        return focus.intervalPair() == null ? "—" : pairName(focus.intervalPair());
    }
    String speedReading() { return speedString(focus.speed); }
    String speedHint() { return u.s(focus.speed.title())+"  ·  "+speedReference(focus.speed); }

    private void setSourceTitle(String text) {
        measure.set(number.getPaint());
        measure.setTextSize(u.dp(27));
        float room = legendWidth > 0 ? (legendWidth-u.dp(4))*.48f : u.dp(118);
        float size = u.dp(27)*Math.min(1,room/Math.max(1,measure.measureText(text)));
        SpannableString face = new SpannableString(text);
        face.setSpan(new android.text.style.AbsoluteSizeSpan((int)size),0,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        number.setText(face);
    }

    private void refresh(boolean seek) {
        previous.setEnabled(focus.adjacent(-1)>=0);
        next.setEnabled(focus.adjacent(1)>=0);
        if (seek) atReading = true;
        Pair p = pair();
        String text;
        boolean missing = false;
        String title;
        String reference;
        if (sources()) {
            title = u.s(pv_track_sources);
            reference = pointName();
            text = sourceReading();
            int n = focus.source().points.size();
            String code = track.stops.get(point()).nativeCode;
            interval.setText(InspectorTrackSourceSheet.type(u,code));
            firstSource = n+" / "+track.measured+"  ·  "+percent((double)n/track.measured);
            secondSource = null;
            between.setText(u.s(pv_track_speed_trace_point)+"  ›");
            between.setContentDescription(u.s(pv_track_speed_trace_point));
        } else if (isSpeed()) {
            Mode mode = focus.speed, other = mode.other();
            title = u.s(mode.title());
            reference = speedReference(mode);
            text = speedReading();
            missing = speedValue(mode) == null;
            interval.setText(u.s(other.title())+"  ·  "+speedReference(other));
            firstSource = speedString(other);
            secondSource = null;
            String link = u.s(singlePoint() ? pv_track_speed_trace_point : pv_track_speed_trace_pair);
            between.setText(link+"  ›");
            between.setContentDescription(singlePoint() ? link : u.s(pv_track_trace_span));
        } else if (isTiming() && p != null) {
            title = u.s(focus.clock.title());
            reference = pairName(p);
            text = intervalReading();
            missing = value(focus.clock) == null;
            interval.setText(u.s(focus.clock.other().title()));
            firstSource = duration(value(focus.clock.other()));
            secondSource = null;
            int n = track.stops.get(p.end).report-track.stops.get(p.end-1).report-1;
            String link = n > 0 ? u.s(pv_track_intermediate_reports,n) : u.s(pv_track_endpoints);
            between.setText(link+"  ›");
            between.setContentDescription(u.s(pv_track_trace_span)+", "+link);
        } else if (isAccuracy()) {
            InspectorTrack.Stop stop = track.stops.get(point());
            title = u.s(pv_track_accuracy);
            reference = pointName();
            interval.setText(u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled)
                    +"  "+history.readingTime(stop.timeMs,true));
            text = accuracyReading();
            missing = stop.accuracy == null;
            firstSource = sourceName(stop.source);
            secondSource = null;
        } else if (p != null) {
            InspectorTrack.Stop a=track.stops.get(p.end-1), b=track.stops.get(p.end);
            title = u.s(pv_track_pair);
            reference = pairName(p);
            interval.setText(u.s(track.receiptTimeline ? pv_track_receipt_delta : pv_track_sample_delta)
                    +"  "+String.format(Locale.ROOT,"%d.%03d s",(b.timeMs-a.timeMs)/1000,(b.timeMs-a.timeMs)%1000));
            text = spacingReading();
            firstSource = sourceName(a.source);
            secondSource = p.comparison == Filter.SAME ? null : sourceName(b.source);
        } else {
            title = u.s(pv_track_pair);
            reference = "";
            interval.setText("");
            text = "—";
            firstSource = pairHint();
            secondSource = null;
        }
        SpannableString face = new SpannableString(text);
        int offset = text.lastIndexOf(' ');
        if (missing) face.setSpan(new RelativeSizeSpan(.6f),0,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if (!sources() && offset>=0) {
            face.setSpan(new RelativeSizeSpan(.6f),offset,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            face.setSpan(new ForegroundColorSpan(u.sub),offset,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        number.setTextColor(sources() ? sourceTint() : u.ink);
        if (sources()) setSourceTitle(text); else number.setText(face);
        metricTitle.show(title,reference,sources() ? u.s(pv_track_source) : isSpeed() ? u.s(focus.speed.caption()) : isTiming() ? u.s(focus.clock.caption()) : null);
        metricButton.setContentDescription(u.s(pv_track_metrics)+", "+title+", "+reference+", "+text);
        layOutSources();
        String other = hasTabs() ? interval.getText()+" "+firstSource : labels.getContentDescription().toString();
        plot.display(focus,reference+" · "+text+" · "+other);
        change.display(focus,seek);
    }

    private String count(int n) { return n==1 ? u.s(pv_track_pair_one) : u.s(pv_track_pair_count,n); }

    static String distance(double m) {
        if (m==0) return "0 m";
        if (m<.1) return "<0.1 m";
        return m>=1000 ? String.format(Locale.ROOT,"%.2f km",m/1000) : String.format(Locale.ROOT,"%.1f m",m);
    }

    static String percent(double fraction) {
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
        if (isSpeed()) {
            Pair p = pair();
            InspectorTrack.Stop a = track.stops.get(p.end-1), b = track.stops.get(p.end);
            InspectorTrackSpeeds.Readings data = speedData();
            heading.accept(speedHint()+"   ·   "+grouped(speedReading()));
            if (singlePoint()) {
                InspectorTrack.Stop stop = track.stops.get(point());
                value.accept(sourceName(stop.source)+"   ·   "+u.s(pv_track_report_field)+" #"+stop.report);
                note.accept(u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled)+"   "+history.date(stop.timeMs,true));
            } else {
                value.accept(u.s(pv_track_speed_distance)+"   "+grouped(distance(p.meters)));
                Long ms = value(Clock.SAMPLED);
                value.accept(u.s(pv_track_sample_delta)+"   "+grouped(duration(ms)));
                if (ms == null) note.accept(u.s(pv_track_speed_reason_missing));
                else if (ms <= 0) note.accept(u.s(ms == 0 ? pv_track_speed_reason_zero : pv_track_speed_reason_reversed));
                for (InspectorTrack.Stop stop : new InspectorTrack.Stop[]{a,b}) {
                    String accuracy = stop.accuracy == null ? "" : "   ± "+grouped(distance(stop.accuracy));
                    value.accept("#"+stop.report+"   "+sourceName(stop.source)+accuracy);
                }
            }
            Mode other = focus.speed.other();
            value.accept(u.s(other.title())+"  ·  "+speedReference(other)+"   "+grouped(speedString(other)));
            trace.run();
            heading.accept(u.s(singlePoint() ? pv_track_speed_reported_summary : pv_track_speed_between_summary));
            value.accept(u.s(pv_track_included)+"   "+data.count+" / "+data.values.length);
            value.accept(u.s(pv_track_speed_zero_count)+"   "+data.zeros);
            value.accept(u.s(singlePoint() ? pv_track_speed_absent_count : pv_track_speed_uncalculated_count)+"   "+(data.values.length-data.count));
            if (singlePoint()) {
                value.accept(u.s(pv_track_median)+"   "+(data.median == null ? "—" : grouped(InspectorTrackSpeeds.format(data.median))));
            } else if (profile.speeds.average() != null) {
                value.accept(u.s(pv_track_speed_total)+"   "+grouped(distance(profile.speeds.meters))+"   ·   "
                        +grouped(String.format(Locale.ROOT,"%.3f s",profile.speeds.seconds)));
                value.accept(u.s(pv_track_speed_average)+"   "+grouped(InspectorTrackSpeeds.format(profile.speeds.average())));
            }
            value.accept(u.s(pv_track_pair_peak)+"   "+(data.maximum() == null ? "—" : grouped(InspectorTrackSpeeds.format(data.maximum()))));
            note.accept(u.s(singlePoint() ? pv_track_speed_reported_note : pv_track_speed_between_note));
            if (!singlePoint()) note.accept(u.s(pv_track_speed_average_note));
            if (track.receiptTimeline) note.accept(u.s(pv_track_speed_receipt_note));
            note.accept(u.s(pv_track_speed_scale_note));
            return;
        }
        if (isTiming()) {
            Pair p = pair();
            int a = track.stops.get(p.end-1).report, b = track.stops.get(p.end).report;
            heading.accept(u.s(pv_track_report_pair)+"   ·   "+pairName(p)+"   ·   "+grouped(distance(p.meters)));
            value.accept(u.s(pv_track_sample_delta)+"   "+grouped(duration(value(Clock.SAMPLED))));
            value.accept(u.s(pv_track_receipt_delta)+"   "+grouped(duration(value(Clock.RECEIVED))));
            note.accept(u.s(pv_track_report_range,a,b));
            trace.run();
            InspectorTrackIntervals.Readings stats = readings();
            heading.accept(u.s(focus.clock.title())+"   ·   "+u.s(pv_track_interval_stats));
            value.accept(u.s(pv_track_included)+"   "+stats.count+" / "+stats.values.length);
            value.accept(u.s(pv_track_median)+"   "+grouped(duration(stats.medianMs)));
            value.accept(u.s(pv_track_longest)+"   "+grouped(duration(stats.maximum())));
            if (stats.reversed > 0) value.accept(u.s(pv_track_clock_reversed)+"   "+count(stats.reversed));
            if (profile.intervals.sampled.count == 0) note.accept(u.s(pv_track_no_samples));
            note.accept(u.s(track.receiptTimeline ? pv_track_receipt_axis : pv_track_sample_axis));
            note.accept(u.s(pv_track_clock_key));
            note.accept(u.s(pv_track_interval_note));
            return;
        }
        if (isAccuracy()) {
            InspectorTrack.Stop stop = track.stops.get(point());
            heading.accept(pointName()+"   ·   "+grouped(accuracyReading()));
            value.accept(sourceName(stop.source)+"   ·   "+u.s(pv_track_report_field)+" #"+stop.report);
            note.accept(u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled)+"   "+history.date(stop.timeMs,true));
            trace.run();
            heading.accept(u.s(pv_track_accuracy_summary));
            value.accept(recorded.getText().toString());
            value.accept(u.s(pv_track_median)+"   "+(profile.accuracy.median == null ? "—" : distance(profile.accuracy.median)));
            value.accept(u.s(pv_track_range)+"   "+accuracyRange());
            for (int key : new int[]{pv_track_accuracy_stats,pv_track_accuracy_note,pv_track_radius_note}) note.accept(u.s(key));
            return;
        }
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

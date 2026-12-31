package com.sandrox.puntivia.inspector;

import android.graphics.Color;
import com.sandrox.puntivia.location.LocationProblem;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import android.graphics.Typeface;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.*;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Filter;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Keep all original observations selectable, even when the result is empty. */
final class InspectorTrackComparison extends LinearLayout {
    interface Listener { void display(InspectorTrackProcessing data,Layer layer,int point,boolean seek); }
    private final InspectorViews u;
    private final InspectorHistoryText history;
    interface LineListener { void display(InspectorTrackLine data,Layer layer,int point,boolean seek); }
    LineListener drawLine;
    Runnable chooseMethod;
    DoubleConsumer input;
    Consumer<LocationProblem> failure;
    private final InspectorTrackMetricTitle caption;
    private final InspectorLineTolerance tolerance;
    private final LinearLayout method,strip,actions,adjustments;
    private final View separator;
    private final TextView reset,done;
    private boolean tuning,finishRequested;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private Future<?> calculation;
    private int generation;
    private double requested;
    private InspectorTrackLine.Engine engine;
    private Layer savedLayer=Layer.OVERLAY;
    private InspectorTrackLine line;
    private final TextView after,original,result,number,reason,reading,rules,jump;
    private final ImageView previous,next;
    private final TextView[] tabs=new TextView[3];
    private final View[] marks=new View[3];
    private final LinearLayout evidence;
    private final InspectorTrackComparisonPlot plot;
    private final Listener change;
    private final int blue,teal,warm;
    private InspectorTrackProcessing data;
    private Layer layer=Layer.OVERLAY;
    private int point;

    InspectorTrackComparison(InspectorViews u, InspectorTrackProcessing data, InspectorHistoryText history,
                             Listener listener,Runnable configure,Runnable inspect) {
        super(u.context);
        this.u=u;
        this.data=data;
        this.history=history;
        change=listener;
        blue=InspectorTrackComparisonPlot.blue(u);
        teal=InspectorTrackPlot.tint(u,Filter.SAME);
        warm=InspectorTrackPlot.tint(u,Filter.CHANGED);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(u.dp(16),u.dp(14),u.dp(16),u.dp(14));
        LinearLayout header=row(),right=u.column();
        method=u.column();
        caption=new InspectorTrackMetricTitle(u,data.track.measured);
        caption.fixedReference=true;
        u.makeAction(method,"trackMethod",10,Color.TRANSPARENT);
        method.setOnClickListener(v -> chooseMethod.run());
        after=label(12,teal,Gravity.RIGHT);
        original=label(26,u.ink,Gravity.LEFT);
        result=label(26,teal,Gravity.RIGHT);
        method.addView(caption,new LayoutParams(-1,u.dp(21)));
        method.addView(original,new LayoutParams(-1,0,1));
        right.addView(after,new LayoutParams(-1,u.dp(21)));
        right.addView(result,new LayoutParams(-1,0,1));
        header.addView(method,slot(1));
        TextView arrow=label(21,u.sub,Gravity.CENTER);
        arrow.setText("→");
        header.addView(arrow,new LayoutParams(u.dp(28),-1));
        header.addView(right,slot(1));
        addView(header,new LayoutParams(-1,u.dp(48)));
        plot=new InspectorTrackComparisonPlot(u,data,this::select);
        addView(plot,new LayoutParams(-1,u.dp(66)));
        evidence=row();
        number=label(13,u.sub,Gravity.LEFT);
        reason=label(15,u.ink,Gravity.CENTER);
        reason.setPadding(u.dp(3),0,u.dp(3),0);
        reading=label(13,u.sub,Gravity.RIGHT);
        evidence.addView(number,slot(.23f));
        evidence.addView(reason,slot(.41f));
        LinearLayout detail=row();
        detail.addView(reading,slot(1));
        TextView more=label(21,InspectorOptics.etch(u),Gravity.RIGHT);
        more.setText("›");
        detail.addView(more,new LayoutParams(u.dp(18),-1));
        evidence.addView(detail,slot(.36f));
        u.makeAction(evidence,"trackDecision",10,Color.TRANSPARENT);
        evidence.setOnClickListener(v -> inspect.run());
        addView(evidence,new LayoutParams(-1,u.dp(44)));
        strip=row();
        int[] names={pv_track_before,pv_track_overlay,pv_track_after};
        for (Layer state : Layer.values()) {
            int i=state.ordinal();
            LinearLayout cell=u.column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView tab=tabs[i]=label(13,u.ink,Gravity.CENTER);
            tab.setText(names[i]);
            u.makeAction(cell,"trackLayer"+i,12,Color.TRANSPARENT);
            cell.setContentDescription(u.s(names[i]));
            cell.setOnClickListener(v -> show(state));
            cell.addView(tab,new LayoutParams(-1,0,1));
            cell.addView(marks[i]=new View(u.context),new LayoutParams(u.dp(40),u.dp(2)));
            strip.addView(cell,slot(1));
        }
        addView(strip,new LayoutParams(-1,u.dp(43)));
        separator=new View(u.context);
        separator.setBackgroundColor(u.outline);
        addView(separator,new LayoutParams(-1,Math.max(1,u.dp(1))));
        actions=row();
        previous=step(false);
        next=step(true);
        rules=action("trackRules",pv_track_rules,()->{ if (line!=null) tune(true); else configure.run(); });
        jump=action("trackChange",pv_track_next_change,()->select(line==null ? this.data.nextChange(point) : line.nextChange(point)));
        actions.addView(previous,u.square(48));
        for (TextView button : new TextView[]{rules,jump}) {
            actions.addView(new Space(u.context),new LayoutParams(u.dp(8),1));
            actions.addView(button,slot(1));
        }
        actions.addView(new Space(u.context),new LayoutParams(u.dp(8),1));
        actions.addView(next,u.square(48));
        LayoutParams bounds=new LayoutParams(-1,u.dp(48));
        bounds.topMargin=u.dp(4);
        addView(actions,bounds);
        tolerance=new InspectorLineTolerance(u,this::adjust);
        addView(tolerance,new LayoutParams(-1,u.dp(88)));
        adjustments=row();
        reset=action("trackLineReset",pv_track_line_zero,()->adjust(0));
        TextView exact=action("trackLineExact",pv_track_line_exact,()->input.accept(requested));
        done=action("trackLineDone",pv_track_line_done,()->{
            if (calculation==null) tune(false);
            else finishRequested=true;
        });
        for (TextView button : new TextView[]{reset,exact,done}) {
            if (button!=reset) adjustments.addView(new Space(u.context),new LayoutParams(u.dp(8),1));
            button.setText(button.getContentDescription());
            if (Build.VERSION.SDK_INT>=26) button.setAutoSizeTextTypeUniformWithConfiguration(u.dp(9),u.dp(13),1,TypedValue.COMPLEX_UNIT_PX);
            adjustments.addView(button,slot(1));
        }
        addView(adjustments,new LayoutParams(bounds));
    }

    private LinearLayout row() {
        LinearLayout row=u.row();
        row.setBaselineAligned(false);
        return row;
    }
    private LayoutParams slot(float weight) { return new LayoutParams(0,-1,weight); }
    private TextView label(int size,int ink,int alignment) {
        TextView text=u.text(size,ink,true);
        text.setMaxLines(1);
        text.setGravity(alignment|Gravity.CENTER_VERTICAL);
        text.setFontFeatureSettings("tnum");
        text.setIncludeFontPadding(false);
        if (size>18) text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if (Build.VERSION.SDK_INT>=26) text.setAutoSizeTextTypeUniformWithConfiguration(
                u.dp(Math.max(9,size/2)),u.dp(size),1,TypedValue.COMPLEX_UNIT_PX);
        return text;
    }
    private ImageView step(boolean forward) {
        ImageView image=new ImageView(u.context);
        image.setImageResource(forward ? R.drawable.pv_track_next : R.drawable.pv_track_previous);
        image.setContentDescription(u.s(forward ? pv_track_next : pv_track_previous));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(u.dp(13),u.dp(13),u.dp(13),u.dp(13));
        u.markAction(image,forward ? "trackProcessNext" : "trackProcessPrevious");
        InspectorActionButton.style(image,u,false,false,24,InspectorActionButton.Elevation.ON_FACE);
        image.setOnClickListener(v -> select(point+(forward ? 1 : -1)));
        return image;
    }
    private TextView action(String id,int title,Runnable action) {
        TextView button=label(13,u.ink,Gravity.CENTER);
        if (Build.VERSION.SDK_INT>=26) button.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
        button.setPadding(u.dp(4),0,u.dp(4),0);
        u.markAction(button,id);
        InspectorActionButton.style(button,u,false,false,10,InspectorActionButton.Elevation.ON_FACE);
        button.setContentDescription(u.s(title));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    /** Only immutable inputs and results cross a configuration change, never the running worker. */
    static final class Selection {
        final InspectorTrackProcessing data;
        final InspectorTrackLine line;
        final Layer layer, savedLayer;
        final int point;
        final boolean tuning, finish;
        final double requested;
        Selection(InspectorTrackComparison view) {
            data=view.data;
            line=view.line;
            layer=view.layer;
            savedLayer=view.savedLayer;
            point=view.point;
            tuning=view.tuning;
            finish=view.finishRequested;
            requested=view.requested;
        }
    }

    void restore(Selection selection,boolean visible) {
        point=selection.point;
        line=selection.line;
        layer=selection.layer;
        savedLayer=selection.savedLayer;
        tuning=selection.tuning;
        if (line!=null) engine=new InspectorTrackLine.Engine(line.source,data.track);
        if (!visible) return;
        update();
        if (line!=null && tuning && selection.requested!=line.tolerance) {
            adjust(selection.requested);
            finishRequested=selection.finish;
        }
    }

    InspectorTrackProcessing data() { return data; }
    int point() { return point; }
    void enter(int i) { point=i; update(); }
    void apply(InspectorTrackProcessing result) {
        data=result;
        layer=Layer.OVERLAY;
        update();
        plot.setAlpha(.45f);
        plot.animate().alpha(1).setDuration(220).start();
    }
    private void sizeResult(int size) {
        if (Build.VERSION.SDK_INT>=26) {
            result.setAutoSizeTextTypeUniformWithConfiguration(u.dp(11),u.dp(size),1,TypedValue.COMPLEX_UNIT_PX);
        } else result.setTextSize(TypedValue.COMPLEX_UNIT_PX,u.dp(size));
    }

    int methodIndex() { return line==null ? 0 : line.source.processed ? 2 : 1; }
    InspectorTrackLine line() { return line; }

    void restoreLine(InspectorTrackLine result) {
        line=result;
        requested=line.tolerance;
        engine=new InspectorTrackLine.Engine(line.source,data.track);
    }

    void switchMethod(int index) {
        if (index==methodIndex()) return;
        suspend();
        if (line==null) savedLayer=layer;
        engine=null;
        line=null;
        if (index!=0) {
            InspectorTrackLine.Source source=new InspectorTrackLine.Source(data,index==2);
            line=new InspectorTrackLine(source);
            engine=new InspectorTrackLine.Engine(source,data.track);
            layer=Layer.OVERLAY;
            tuning=canAdjust();
        } else {
            layer=savedLayer;
            tuning=false;
        }
        update();
    }
    private boolean canAdjust() {
        return line==null || line.source.adjustable;
    }

    private void cancelPending() {
        finishRequested=false;
        generation++;
        if (calculation!=null) calculation.cancel(true);
        calculation=null;
    }
    void suspend() {
        cancelPending();
        if (line!=null) {
            requested=line.tolerance;
            tolerance.display(requested,false);
            reset.setEnabled(requested>0);
        }
    }
    void close() { suspend(); worker.shutdownNow(); }

    private void tune(boolean open) {
        if (open && !tuning && layer==Layer.ORIGINAL) show(Layer.OVERLAY);
        tuning=open;
        for (View item : new View[]{evidence,strip,separator,actions}) item.setVisibility(open ? GONE : VISIBLE);
        tolerance.setVisibility(open ? VISIBLE : GONE);
        adjustments.setVisibility(open ? VISIBLE : GONE);
        rules.setEnabled(canAdjust());
        if (line!=null) {
            requested=line.tolerance;
            tolerance.display(requested,false);
            reset.setEnabled(requested>0);
        }
    }

    void adjust(double value) {
        if (engine==null || !Double.isFinite(value) || value<0 || requested==value) return;
        cancelPending();
        requested=value;
        reset.setEnabled(value>0);
        if (line.tolerance==value) { suspend(); return; }
        tolerance.display(value,true);
        int token=generation;
        InspectorTrackLine.Engine task=engine;
        calculation=worker.submit(()->{
            try {
                InspectorTrackLine result=task.render(value);
                post(()->{
                    if (generation!=token) return;
                    calculation=null;
                    boolean same=line.groups==result.groups;
                    line=result;
                    if (finishRequested) {
                        tuning=false;
                        finishRequested=false;
                        update();
                    } else if (same) {
                        tolerance.display(value,false);
                        actions();
                    } else update();
                });
            } catch (CancellationException cancelled) {
                // Only superseded gestures and detached presentations interrupt this worker.
            } catch (LocationProblem problem) {
                post(()->{
                    if (generation!=token) return;
                    suspend();
                    update();
                    failure.accept(problem);
                });
            }
        });
    }

    private void update() {
        String title=u.s(line==null ? pv_track_rule_view : pv_track_line);
        String reference=line==null ? u.s(pv_track_rule_total,data.track.measured) :
                u.s(line.source.processed ? pv_track_line_result_short : pv_track_line_raw_short);
        caption.show(title,reference,u.s(line==null ? pv_track_rule_short : pv_track_line_short));
        method.setContentDescription(u.s(pv_track_method)+" · "+title+" · "+reference);
        rules.setTag(line==null ? "puntivia.trackRules" : "puntivia.trackAdjust");
        int[] labels=line==null ? new int[]{pv_track_before,pv_track_overlay,pv_track_after} :
                new int[]{pv_track_line_full,pv_track_overlay,pv_track_line_reduced};
        for (int i=0;i<tabs.length;i++) {
            tabs[i].setText(labels[i]);
            ((View)tabs[i].getParent()).setContentDescription(u.s(labels[i]));
        }
        tune(tuning && line!=null);
        if (line!=null) {
            int count=line.source.count;
            after.setText(count>0 ? u.s(pv_track_line_less)+"  "+InspectorTrackAnalysis.percent((count-line.count)/(double)count)
                    : u.s(pv_track_no_survivors));
            original.setText(Integer.toString(count));
            result.setText(Integer.toString(line.count));
            sizeResult(26);
            actions();
            show(layer);
            return;
        }
        after.setText(u.s(pv_track_after_count,data.retained));
        original.setText(InspectorTrackAnalysis.distance(data.track.distanceMeters));
        result.setText(data.meters==null ? u.s(data.retained==0 ? pv_track_no_survivors : pv_track_no_links)
                : InspectorTrackAnalysis.distance(data.meters));
        sizeResult(data.meters==null ? 18 : 26);
        actions();
        show(layer);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) { actions(); }
    private void actions() {
        int available=(getWidth()-u.dp(152))/2-u.dp(11);
        String[] names={u.s(line==null ? pv_track_rules : pv_track_line_limit),u.s(pv_track_changes)};
        String[] counts={line==null ? String.valueOf(data.rules.count()) : InspectorLineTolerance.caption(line.tolerance),
                String.valueOf(line==null ? data.changes.size() : line.shortcuts.size())};
        android.text.TextPaint measure=new android.text.TextPaint(rules.getPaint());
        measure.setTextSize(u.dp(13));
        float widest=0;
        for (int i=0;i<2;i++) widest=Math.max(widest,measure.measureText(names[i]+"  "+counts[i]));
        boolean stacked=available>0 && widest*u.dp(11)>available*measure.getTextSize();
        if (stacked) {
            widest=0;
            for (int i=0;i<2;i++) widest=Math.max(widest,Math.max(measure.measureText(names[i]),measure.measureText(String.valueOf(counts[i]))));
        }
        float size=available>0 ? Math.max(u.dp(9),u.dp(13)*Math.min(1,available/widest)) : u.dp(13);
        for (int i=0;i<2;i++) {
            TextView button=i==0 ? rules : jump;
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
            button.setMaxLines(stacked ? 2 : 1);
            button.setText(names[i]+(stacked ? "\n" : "  ")+counts[i]);
            button.setContentDescription(u.s(i==0 ? (line==null ? pv_track_rules : pv_track_line_tolerance) : pv_track_next_change)+" · "+counts[i]);
        }
    }

    private void show(Layer state) {
        layer=state;
        int ink=state==Layer.ORIGINAL ? blue : state==Layer.OVERLAY ? InspectorOptics.etch(u) : teal;
        for (int i=0;i<tabs.length;i++) {
            boolean active=i==state.ordinal();
            tabs[i].setTextColor(active ? ink : u.sub);
            ((View)tabs[i].getParent()).setSelected(active);
            marks[i].setBackgroundColor(active ? ink : Color.TRANSPARENT);
        }
        refresh(false);
    }
    private void select(int i) {
        if (i<0 || i>=data.track.measured) return;
        point=i;
        refresh(true);
    }
    private void refresh(boolean seek) {
        Effect effect=data.effects[point];
        previous.setEnabled(point>0);
        next.setEnabled(point+1<data.track.measured);
        jump.setEnabled(!data.changes.isEmpty() && !(data.changes.size()==1 && data.changes.get(0)==point));
        number.setText(u.s(pv_track_report_point,point+1));
        reason.setText(effect==Effect.KEPT && data.unchecked(point) ? pv_track_no_time_test : effect.title);
        reason.setTextColor(effect==Effect.KEPT ? u.ink : warm);
        if (line!=null) {
            InspectorTrackLine.Span span=line.spans[point];
            int skipped=span==null ? 0 : span.skipped;
            if (span!=null && line.kept[point]) number.setText((span.start+1)+" → "+(span.end+1));
            reason.setText(skipped>0 ? u.s(pv_track_line_omitted,skipped) :
                    u.s(line.source.rank[point]<0 ? pv_track_line_outside : span==null ? pv_track_line_isolated : pv_track_line_kept));
            reason.setTextColor(skipped>0 ? teal : u.ink);
            jump.setEnabled(!line.shortcuts.isEmpty() && !(line.shortcuts.size()==1 && span!=null && line.shortcuts.get(0)==span.end));
        }
        reading.setText(history.readingTime(data.track.stops.get(point).timeMs,true));
        String spoken=number.getText()+" · "+reason.getText()+" · "+reading.getText();
        evidence.setContentDescription(u.s(line==null ? pv_track_processing_info : pv_track_line_inspect)+" · "+spoken);
        plot.setContentDescription(u.s(line==null ? pv_track_comparison_plot : pv_track_line_plot)+" · "+spoken);
        plot.vertices.display(line);
        plot.display(data,point);
        if (line!=null) drawLine.display(line,layer,point,seek);
        else change.display(data,layer,point,seek);
    }
}

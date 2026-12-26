package com.sandrox.puntivia.inspector;

import android.graphics.Color;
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
    private final TextView before,after,original,result,number,reason,reading,rules,jump;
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
        LinearLayout header=row(),left=u.column(),right=u.column();
        before=label(12,blue,Gravity.LEFT);
        after=label(12,teal,Gravity.RIGHT);
        original=label(26,u.ink,Gravity.LEFT);
        result=label(26,teal,Gravity.RIGHT);
        left.addView(before,new LayoutParams(-1,u.dp(17)));
        left.addView(original,new LayoutParams(-1,u.dp(31)));
        right.addView(after,new LayoutParams(-1,u.dp(17)));
        right.addView(result,new LayoutParams(-1,u.dp(31)));
        header.addView(left,slot(1));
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
        LinearLayout strip=row();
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
        View separator=new View(u.context);
        separator.setBackgroundColor(u.outline);
        addView(separator,new LayoutParams(-1,Math.max(1,u.dp(1))));
        LinearLayout actions=row();
        previous=step(false);
        next=step(true);
        rules=action("trackRules",pv_track_rules,configure);
        jump=action("trackChange",pv_track_next_change,()->select(this.data.nextChange(point)));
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
    private void update() {
        before.setText(u.s(pv_track_before_count,data.track.measured));
        after.setText(u.s(pv_track_after_count,data.retained));
        original.setText(InspectorTrackAnalysis.distance(data.track.distanceMeters));
        result.setText(data.meters==null ? u.s(data.retained==0 ? pv_track_no_survivors : pv_track_no_links)
                : InspectorTrackAnalysis.distance(data.meters));
        if (Build.VERSION.SDK_INT>=26) {
            result.setAutoSizeTextTypeUniformWithConfiguration(u.dp(11),u.dp(data.meters==null ? 18 : 26),1,TypedValue.COMPLEX_UNIT_PX);
        } else result.setTextSize(TypedValue.COMPLEX_UNIT_PX,u.dp(data.meters==null ? 18 : 26));
        actions();
        show(layer);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) { actions(); }
    private void actions() {
        int available=(getWidth()-u.dp(152))/2-u.dp(11);
        String[] names={u.s(pv_track_rules),u.s(pv_track_changes)};
        int[] counts={data.rules.count(),data.changes.size()};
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
            button.setContentDescription(u.s(i==0 ? pv_track_rules : pv_track_next_change)+" · "+counts[i]);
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
        reading.setText(history.readingTime(data.track.stops.get(point).timeMs,true));
        String spoken=number.getText()+" · "+reason.getText()+" · "+reading.getText();
        evidence.setContentDescription(u.s(pv_track_processing_info)+" · "+spoken);
        plot.setContentDescription(u.s(pv_track_comparison_plot)+" · "+spoken);
        plot.display(data,point);
        change.display(data,layer,point,seek);
    }
}

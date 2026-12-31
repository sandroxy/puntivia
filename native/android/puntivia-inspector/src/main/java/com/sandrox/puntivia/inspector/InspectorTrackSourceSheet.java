package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.baidu.location.BDLocation;
import com.sandrox.puntivia.inspector.InspectorTrackSources.Group;
import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.Map;
import static com.sandrox.puntivia.inspector.InspectorTrackAnalysis.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Read any row in place. Only an explicit action changes the map selection. */
final class InspectorTrackSourceSheet {
    private final InspectorViews u;
    private final InspectorSheet sheet;
    private final InspectorTrackAnalysis analysis;
    private final InspectorTrackSources data;
    private final int total;
    private final LinearLayout details, rows;

    InspectorTrackSourceSheet(PuntiviaInspectorActivity host, InspectorTrack track, InspectorSheet sheet,
                              InspectorTrackAnalysis analysis) {
        u = host.ui;
        this.sheet = sheet;
        this.analysis = analysis;
        data = track.profile.sources;
        total = track.measured;
        details = u.column();
        rows = u.column();
    }

    static String type(InspectorViews u,String code) {
        if (code == null || code.isEmpty()) return u.s(pv_track_report_missing);
        int key = Integer.toString(BDLocation.TypeGpsLocation).equals(code) ? pv_track_source_satellite
                : Integer.toString(BDLocation.TypeNetWorkLocation).equals(code) ? pv_network : pv_track_source_result;
        return u.s(key)+"  ·  "+code;
    }

    private String name(Group group) { return InspectorTrackSourcePlot.name(u,group.label); }

    private LinearLayout editor;

    void show(PuntiviaInspectorActivity owner,InspectorTrack track,InspectorReviewScope scope) {
        sheet.readingTitle(u.s(pv_track_source_summary),null,true);
        LinearLayout body = sheet.content;
        line(body,u.s(pv_track_source_distribution)+"   ·   "+total,14,InspectorOptics.etch(u),true);
        body.addView(rows);
        for (int n=0;n<data.groups.size();n++) {
            int index = n;
            Group group = data.groups.get(n);
            Row row = new Row(group);
            if (data.groups.size()>1) {
                u.makeAction(row,"trackSourceRow"+n,10,android.graphics.Color.TRANSPARENT);
                row.setOnClickListener(v -> select(index));
            } else row.setTag("puntivia.trackSourceRow"+n);
            rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        editor=u.column();
        InspectorMarkEditor.add(owner,editor,track,scope,InspectorReviewMark.analysis(analysis.selection()));
        body.addView(editor);
        body.addView(details);
        select(data.row(analysis.point()));
        line(body,u.s(pv_track_source_guide),13,u.sub,false);
        line(body,u.s(pv_track_source_adjacency),13,u.sub,false);
    }

    private void line(LinearLayout parent,String text,int size,int ink,boolean bold) {
        TextView view = u.text(size,ink,bold);
        view.setText(text);
        view.setPadding(0,u.dp(6),0,u.dp(6));
        parent.addView(view);
    }

    private void value(String label,String reading) {
        LinearLayout row = u.row();
        TextView title = u.text(14,u.sub,false), number = u.text(14,u.ink,true);
        title.setText(label);
        title.setPadding(0,0,u.dp(8),0);
        number.setText(reading);
        number.setGravity(Gravity.END);
        row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(number);
        row.setPadding(0,u.dp(5),0,u.dp(5));
        details.addView(row);
    }

    private void select(int row) {
        editor.setVisibility(row==data.row(analysis.point()) ? android.view.View.VISIBLE : android.view.View.GONE);
        for (int n=0;n<rows.getChildCount();n++) ((Row)rows.getChildAt(n)).highlight(n==row);
        Group group = data.groups.get(row);
        details.removeAllViews();
        if (data.groups.size()>1) line(details,name(group),18,InspectorTrackSourcePlot.ink(u,group.label),true);
        InspectorTrackProfile.Accuracy accuracy = group.accuracy;
        value(u.s(pv_track_source_accuracy),accuracy.median == null ? u.s(pv_track_report_missing) : distance(accuracy.median));
        value(u.s(pv_track_source_accuracy_count),accuracy.count+" / "+group.points.size());
        InspectorTrackProfile.Series pairs = group.sequence;
        if (group.label == Source.UNKNOWN) line(details,u.s(pv_track_source_unknown),13,u.sub,false);
        else if (pairs.pairs.isEmpty()) line(details,u.s(pv_track_source_no_pair),13,u.sub,false);
        else {
            value(u.s(pv_track_source_same),Integer.toString(pairs.pairs.size()));
            value(u.s(pv_track_source_length),distance(pairs.meters));
            value(u.s(pv_track_source_max),distance(pairs.maximum()));
        }
        line(details,u.s(pv_track_source_result),14,InspectorOptics.etch(u),true);
        for (Map.Entry<String,Integer> item : group.resultTypes.entrySet())
            value(type(u,item.getKey()),item.getValue().toString());
        if (group.label == Source.NETWORK) line(details,u.s(pv_track_source_network),13,u.sub,false);
        if (group.label == Source.GNSS) line(details,u.s(pv_track_source_codes),13,u.sub,false);
        LinearLayout buttons = u.row();
        buttons.setBaselineAligned(false);
        if (data.groups.size()>1) addAction(buttons,pv_track_source_switch,"trackIsolate",() -> analysis.isolate(group));
        if (pairs.maximum()>0) addAction(buttons,pv_track_source_find_max,"trackSourcePeak",() ->
                analysis.showSpacing(pairs.pairs.get(pairs.peak).end));
        if (buttons.getChildCount()>0) {
            buttons.setPadding(0,u.dp(10),0,u.dp(10));
            details.addView(buttons);
        }
    }

    private void addAction(LinearLayout buttons,int key,String id,Runnable action) {
        TextView button = u.button(key,id,() -> { sheet.dialog.dismiss(); action.run(); });
        InspectorActionButton.style(button,u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        button.setTextSize(14);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0,-1,1);
        if (buttons.getChildCount()>0) size.leftMargin = u.dp(8);
        buttons.addView(button,size);
    }

    private final class Row extends LinearLayout {
        final TextView title, amount;
        final ImageView arrow;
        final int ink;
        final boolean hollow;
        final double ratio;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Row(Group group) {
            super(u.context);
            ink = InspectorTrackSourcePlot.ink(u,group.label);
            hollow = group.label == Source.UNKNOWN;
            ratio = (double)group.points.size()/total;
            setWillNotDraw(false);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(u.dp(48));
            setPadding(u.dp(15),u.dp(10),0,u.dp(18));
            title = u.text(15,ink,true);
            title.setText(name(group));
            title.setPadding(0,0,u.dp(6),0);
            amount = u.text(14,ink,true);
            amount.setText(group.points.size()+"  ·  "+percent(ratio));
            arrow = u.icon(R.drawable.pv_chevron,ink);
            addView(title,new LayoutParams(0,-2,1));
            addView(amount);
            if (data.groups.size()>1) {
                LayoutParams size = new LayoutParams(u.dp(15),u.dp(15));
                size.leftMargin = u.dp(6);
                addView(arrow,size);
            }
            setContentDescription(title.getText()+", "+amount.getText());
        }
        void highlight(boolean active) {
            setSelected(active);
            int color = active ? ink : u.sub;
            title.setTextColor(color);
            amount.setTextColor(color);
            arrow.setColorFilter(color);
            arrow.setRotation(active ? 90 : 0);
            invalidate();
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            int y = getHeight()-u.dp(10);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(u.outline);
            c.drawRoundRect(0,y,getWidth(),y+u.dp(3),u.dp(2),u.dp(2),paint);
            paint.setColor(ink);
            paint.setAlpha(isSelected() ? 255 : 143);
            c.drawRoundRect(0,y,Math.max(1,(float)(ratio*getWidth())),y+u.dp(3),u.dp(2),u.dp(2),paint);
            paint.setColor(ink);
            paint.setStyle(hollow ? Paint.Style.STROKE : Paint.Style.FILL);
            paint.setStrokeWidth(u.dp(1));
            c.drawCircle(u.dp(4),getHeight()*.5f-u.dp(4),u.dp(7)*.5f,paint);
        }
    }
}

package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntConsumer;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Only the selected report fetches its complete history snapshot. */
final class InspectorReportDetail {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorSheet sheet;
    private final InspectorTrackReports.Entry entry;
    private final InspectorHistoryText history;
    private final InspectorRecordingIndex recording;
    private final int number;

    InspectorReportDetail(PuntiviaInspectorActivity host,InspectorSheet sheet,InspectorTrackReports reports,int number,
                          InspectorHistoryText history) {
        this.host = host;
        this.sheet = sheet;
        entry = reports.at(number);
        recording = reports.recording;
        this.number = number;
        this.history = history;
        u = host.ui;
    }

    void show(int n,InspectorReviewScope origin,String status,String summary,int color,int index,IntConsumer reveal,Runnable back) {
        LinearLayout column = sheet.content;
        column.removeAllViews();
        sheet.readingTitle(u.s(pv_track_report_field)+"  #"+n,back,true);
        text(column,origin.title(u),13,u.sub,true,0).setTag("puntivia.trackReviewScope");
        text(column,status,16,color,true,5);
        text(column,summary,14,u.ink,true,10);
        rule(column);
        fact(column,u.s(pv_track_report_sample),entry.sampled==null ? u.s(pv_track_report_missing)
                : history.date(entry.sampled,true)).setTag("puntivia.track_report_sample");
        fact(column,u.s(pv_track_report_clock),history.date(entry.received,true)).setTag("puntivia.track_report_clock");
        if (entry.sampled!=null) {
            fact(column,u.s(pv_history_delta),InspectorReportSheet.interval(entry.received-entry.sampled));
            note(column,u.s(pv_history_delta_hint));
        }
        if (index>=0 && reveal!=null) {
            TextView locate = button(column,pv_track_report_locate,"trackReportLocate",true,() -> reveal.accept(index));
            locate.setText(u.s(pv_track_report_locate,index+1));
        } else if (index<0 && "accepted".equals(entry.category)) note(column,u.s(pv_track_report_alone_hint));
        if (entry.networkTime!=null) {
            fact(column,u.s(pv_track_report_network),entry.networkTime);
            note(column,u.s(pv_track_report_network_hint));
        }
        if (entry.code!=null) fact(column,u.s(pv_track_report_code),entry.code);
        LinearLayout saved = u.column();
        column.addView(saved);
        load(saved,origin.savedID);
    }

    private void load(LinearLayout saved,String savedID) {
        saved.removeAllViews();
        note(saved,u.s(pv_history_loading));
        java.util.function.BiConsumer<InspectorHistoryDatabase.Record,Exception> result = (record,error) -> {
            if (saved.getParent()!=sheet.content || !sheet.dialog.isShowing() || !host.runtime.hasConsent()) return;
            saved.removeAllViews();
            if (error!=null) {
                note(saved,u.s(pv_history_storage_failed)+" · "+InspectorHistory.describe(error));
                button(saved,pv_retry,"trackReportRetry",false,() -> load(saved,savedID));
            } else if (record==null) note(saved,u.s(pv_track_report_expired));
            else present(saved,record);
        };
        if (savedID!=null) host.recording.access(db -> db.snapshots.report(savedID,number,entry.id),result::accept);
        else if (recording==null) host.history.observation(entry.id,result);
        else host.recording.access(db -> db.observation(recording,number,entry.id),result::accept);
    }

    private void present(LinearLayout saved,InspectorHistoryDatabase.Record record) {
        Map<String,String> fields = record.fields;
        String network = fields.get("provider.networkType");
        if (network!=null) fact(saved,u.s(pv_track_report_network_code),network);
        rule(saved);
        String address = fields.get("address");
        if (address!=null && !address.isEmpty()) text(saved,address,15,u.ink,true,12).setTextIsSelectable(true);
        String lon = fields.get("longitude"), lat = fields.get("latitude"), system = fields.get("coordinateSystem");
        if (lon!=null && lat!=null && system!=null)
            fact(saved,InspectorCoordinateText.systemName(system),lon+", "+lat);
        else note(saved,u.s(pv_history_no_coordinate));
        LinearLayout raw = u.column();
        TextView toggle = button(saved,pv_history_raw_snapshot,"trackReportRaw",false,null);
        disclosure(toggle,false);
        toggle.setOnClickListener(v -> {
            if (raw.getChildCount()==0) {
                Map<String,String> observation = new TreeMap<>(fields);
                observation.put("recordID",record.id);
                observation.put("outcome",record.outcome);
                fields(raw,pv_history_raw_snapshot,observation);
                fields(raw,pv_history_arguments,record.arguments);
                fields(raw,pv_history_actual,record.actual);
            } else raw.removeAllViews();
            disclosure(toggle,raw.getChildCount()>0);
        });
        saved.addView(raw);
    }

    private void disclosure(TextView button,boolean open) {
        button.setText(u.s(pv_history_raw_snapshot)+(open ? "   −" : "   +"));
    }

    private void fields(LinearLayout column,int title,Map<String,String> fields) {
        if (fields.isEmpty()) return;
        text(column,u.s(title),15,InspectorOptics.etch(u),true,18).setTag("puntivia.trackReportFields."+title);
        for (Map.Entry<String,String> field : new TreeMap<>(fields).entrySet())
            fact(column,field.getKey(),field.getValue());
    }

    private TextView button(LinearLayout column,int key,String id,boolean primary,Runnable click) {
        TextView action = u.button(key,id,click);
        InspectorActionButton.style(action,u,primary,false,10,InspectorActionButton.Elevation.NAVIGATION);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1,-2);
        bounds.topMargin = u.dp(14);
        column.addView(action,bounds);
        return action;
    }

    private void rule(LinearLayout column) {
        View rule = new View(u.context);
        rule.setBackgroundColor(u.outline);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1,u.dp(1));
        bounds.topMargin = u.dp(12);
        column.addView(rule,bounds);
    }

    private TextView fact(LinearLayout column,String title,String value) {
        text(column,title,12,u.sub,false,12);
        TextView reading = text(column,value,15,u.ink,false,4);
        reading.setTypeface(Typeface.MONOSPACE);
        reading.setTextIsSelectable(true);
        return reading;
    }

    private void note(LinearLayout column,String message) {
        text(column,message,13,u.sub,false,10);
    }

    private TextView text(LinearLayout column,String title,int size,int color,boolean strong,int top) {
        TextView value = u.text(size,color,strong);
        value.setText(title);
        value.setPadding(0,u.dp(top),0,0);
        column.addView(value,new LinearLayout.LayoutParams(-1,-2));
        return value;
    }
}

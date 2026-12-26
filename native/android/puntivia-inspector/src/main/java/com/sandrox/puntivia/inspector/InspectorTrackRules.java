package com.sandrox.puntivia.inspector;

import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.LocationProblem;
import java.util.EnumMap;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.*;
import static com.sandrox.puntivia.inspector.InspectorTrackAnalysis.distance;
import static com.sandrox.puntivia.inspector.InspectorReportSheet.interval;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorTrackRules {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorTrackProcessing data;

    InspectorTrackRules(PuntiviaInspectorActivity host,InspectorTrackProcessing data) {
        this.host=host;
        this.u=host.ui;
        this.data=data;
    }

    private void note(InspectorSheet sheet,String text,boolean highlight) {
        TextView label=u.text(highlight ? 13 : 14,highlight ? InspectorOptics.etch(u) : u.sub,highlight);
        label.setText(text);
        label.setPadding(0,0,0,u.dp(16));
        sheet.content.addView(label,new LinearLayout.LayoutParams(-1,-2));
    }

    void edit(InspectorSheet sheet,Consumer<InspectorTrackProcessing> apply) {
        note(sheet,u.s(pv_track_rules_here),false);
        int total=data.track.profile.all.pairs.size();
        if (data.timedEdges<total) note(sheet,data.timedEdges==0 ? u.s(pv_track_timing_unavailable) :
                u.s(pv_track_timed_edges,data.timedEdges,total),true);
        EnumMap<Rule,InspectorInputField> inputs=new EnumMap<>(Rule.class);
        for (Rule rule : Rule.values()) {
            if (rule!=Rule.ACCURACY && data.timedEdges==0) continue;
            int hint=rule==Rule.GAP ? pv_track_gap_hint : rule==Rule.ACCURACY ? pv_track_accuracy_hint : pv_track_speed_hint;
            InspectorInputField field=new InspectorInputField(u,u.s(rule.title),u.s(pv_track_rules_off))
                    .number(true,false,rule.unit).helper(u.s(hint))
                    .validation(text -> rule.accepts(text) ? null : u.s(rule.error));
            field.edit.setTag("puntivia."+rule.id);
            field.edit.setText(data.rules.text(rule));
            field.setPadding(0,0,0,u.dp(16));
            sheet.content.addView(field,new LinearLayout.LayoutParams(-1,-2));
            inputs.put(rule,field);
        }
        LinearLayout actions=u.row();
        TextView clear=u.button(pv_track_clear_rules,"trackClearRules",()-> {
            for (InspectorInputField field : inputs.values()) field.edit.setText("");
        });
        TextView save=u.button(pv_apply,"trackApplyRules",()-> {
            boolean valid=true;
            for (InspectorInputField field : inputs.values()) valid &= field.validate();
            if (!valid) return;
            Rules rules=new Rules(text(inputs.get(Rule.GAP)),text(inputs.get(Rule.ACCURACY)),text(inputs.get(Rule.SPEED)));
            try {
                InspectorTrackProcessing result=new InspectorTrackProcessing(data.track,rules);
                sheet.dialog.dismiss();
                apply.accept(result);
            } catch (LocationProblem problem) { sheet.notify(InspectorNotification.Kind.ERROR,host.fmt.problem(problem)); }
        });
        InspectorActionButton.style(save,u,true,false,10);
        LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(0,-2,1);
        bounds.rightMargin=u.dp(10);
        actions.addView(clear,bounds);
        actions.addView(save,new LinearLayout.LayoutParams(0,-2,1));
        sheet.content.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    }

    private static String text(InspectorInputField field) { return field==null ? "" : field.edit.getText().toString(); }

    private String value(int title,String reading) { return u.s(title)+"    "+reading; }

    private void link(Consumer<String> row,int title,int a,int b,Double distance) {
        Long ms=InspectorTrackProcessing.interval(data.track,a,b);
        if (ms==null || distance==null) return;
        String speed=InspectorTrackSpeeds.format(distance/(ms/1000.0));
        row.accept(value(title,(a+1)+" → "+(b+1)+"    "+speed+"  ·  "+interval(ms)));
    }

    InspectorTrackReports.Span scope(int i) { return data.scope(i); }

    void readings(int i,Consumer<String> heading,Consumer<String> row,Consumer<String> note,Runnable trace) {
        InspectorTrack track=data.track;
        InspectorTrack.Stop stop=track.stops.get(i);
        Effect effect=data.effects[i];
        heading.accept(u.s(pv_track_report_point,i+1)+"   ·   "+u.s(effect.title));
        row.accept(value(track.receiptTimeline ? pv_track_received : pv_track_sampled,new InspectorHistoryText(host).date(stop.timeMs,true)));
        row.accept(value(pv_track_accuracy,stop.accuracy==null ? u.s(pv_track_report_missing) : distance(stop.accuracy)));
        switch (effect) {
            case GAP:
                row.accept(value(pv_track_sample_delta,interval(InspectorTrackProcessing.interval(track,i-1,i))));
                note.accept(u.s(pv_track_gap_note_cut));
                break;
            case SPEED_BREAK:
                link(row,pv_track_incoming,i-1,i,data.before[i]);
                note.accept(u.s(pv_track_speed_note_cut));
                break;
            case SPIKE:
                link(row,pv_track_incoming,i-1,i,data.before[i]);
                link(row,pv_track_outgoing,i,i+1,data.before[i+1]);
                link(row,pv_track_shortcut,i-1,i+1,data.after[i+1]);
                note.accept(u.s(pv_track_spike_note));
                break;
            case ACCURACY_UNKNOWN: case POOR_ACCURACY: note.accept(u.s(pv_track_skip_note)); break;
            case KEPT:
                int a=data.from[i];
                if (a>=0) {
                    link(row,a==i-1 ? pv_track_incoming : pv_track_shortcut,a,i,data.after[i]);
                    note.accept(u.s(a==i-1 ? pv_track_kept_note : pv_track_joined_note));
                } else note.accept(u.s(data.before[i]==null ? pv_track_kept_note : pv_track_resume_note));
                break;
        }
        if (data.unchecked(i)) note.accept(u.s(pv_track_unchecked_note));
        for (Rule rule : Rule.values()) if (!data.rules.text(rule).isEmpty())
            row.accept(value(rule.title,data.rules.text(rule)+" "+rule.unit));
        trace.run();
        heading.accept(u.s(pv_track_totals)+"    ·    "+u.s(pv_track_before)+" → "+u.s(pv_track_after));
        row.accept(value(pv_track_pair_total,distance(track.distanceMeters)+" → "+(data.meters==null ? "—" : distance(data.meters))));
        row.accept(value(pv_track_elapsed,interval(track.playback.durationMs)+" → "+(data.durationMs==null ? "—" : interval(data.durationMs))));
        row.accept(value(pv_track_retained,track.measured+" → "+data.retained));
        row.accept(value(pv_track_segments,track.sections+" → "+data.sections));
        row.accept(value(pv_track_singles,"0 → "+data.singles));
        if (track.receiptTimeline) note.accept(u.s(pv_track_receipt_duration));
        if (data.rules.usesClock() && data.timedEdges<track.profile.all.pairs.size())
            note.accept(u.s(pv_track_timed_edges,data.timedEdges,track.profile.all.pairs.size()));
        note.accept(u.s(pv_track_plot_note));
        note.accept(u.s(pv_track_process_guide));
    }
}

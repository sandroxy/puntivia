package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Explore the original subscription without changing the selected visibility interval. */
final class InspectorCaptureInquiry {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorHistoryText text;
    private final InspectorBackgroundSnapshot data;
    private final InspectorRecording archive;
    private final LinearLayout body;
    private InspectorToolLayout.Row trigger;
    private InspectorCaptureLinks links;
    private int selected, generation;

    InspectorCaptureInquiry(PuntiviaInspectorActivity host,InspectorToolLayout layout,
                            InspectorBackgroundSnapshot data,InspectorRecording archive) {
        this.host=host;
        this.layout=layout;
        this.data=data;
        this.archive=archive;
        ui=layout.u;
        text=new InspectorHistoryText(host);
        body=ui.column();
    }

    void attach() {
        InspectorCaptureLinks.Match origin=archive==null ? null : archive.sourceSection;
        String hint=origin!=null && origin.capture.parts.size()>1 ? origin.capture.label(origin.index,ui) : "";
        trigger=layout.undividedRow(layout.page,"captureLook",ui.s(pv_capture_lookup),hint,R.drawable.pv_down,12,()->{
            boolean open=body.getVisibility()!=View.VISIBLE;
            String current=links!=null && links.parts.size()>1 && selected<links.parts.size()
                    ? links.label(selected,ui) : hint;
            trigger.hint(open ? "" : current);
            trigger.name.setText(ui.s(open ? pv_capture_series : pv_capture_lookup));
            trigger.icon.setImageResource(open ? R.drawable.pv_up : R.drawable.pv_down);
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            generation++;
            if(open) load();
        });
        body.setPadding(ui.dp(12),0,ui.dp(12),ui.dp(14));
        body.setVisibility(View.GONE);
        layout.page.addView(body);
    }

    private boolean current(int token) {
        return generation==token && body.isAttachedToWindow() && host.runtime.hasConsent();
    }

    private void load() {
        if(!host.runtime.hasConsent()) return;
        body.removeAllViews();
        if(archive==null) {
            String key=null;
            for(InspectorBackgroundTask.Run run:host.backgroundTask().runs)
                if(data.id.equals(run.id)) { key=run.request; break; }
            lookup(key);
            return;
        }
        body.addView(layout.text(ui.s(pv_history_loading),13,ui.sub,false));
        int token=++generation;
        host.recording.access(db->db.captureLinks(data.id),(result,error)->{
            if(!current(token)) return;
            body.removeAllViews();
            if(error!=null) {
                retry(body,pv_capture_read_error,error);
                return;
            }
            if(links==null && archive.sourceSection!=null) {
                InspectorCaptureLinks.Match origin=archive.sourceSection;
                if(!result.item.id.equals(origin.capture.item.id) || result.item.entries!=origin.capture.item.entries) {
                    body.addView(layout.text(ui.s(pv_capture_changed),13,ui.bad,false));
                    return;
                }
                selected=origin.index;
            }
            links=result;
            if(selected>=links.parts.size()) {
                body.addView(layout.text(ui.s(pv_capture_changed),13,ui.bad,false));
                return;
            }
            section(selected);
        });
    }

    private void section(int index) {
        selected=index;
        body.removeAllViews();
        if(links.parts.size()>1) {
            LinearLayout heading=ui.row();
            heading.setGravity(Gravity.CENTER_VERTICAL);
            direction(heading,index-1,false);
            TextView label=layout.text(links.label(index,ui),14,InspectorRequestDistribution.blue(ui),true);
            label.setGravity(Gravity.CENTER);
            label.setTag("puntivia.captureIndex");
            layout.flexible(heading,label);
            direction(heading,index+1,true);
            body.addView(heading);
            if(links.drawable()) body.addView(new InspectorCaptureRibbon(ui,links,selected,true),layout.lp(-1,50));
        }
        InspectorCaptureLinks.Part part=links.parts.get(index);
        body.addView(layout.text(links.time(index,text),14,ui.ink,true));
        layout.gap(body,7);
        String suffix=part.interruption ? " · "+ui.s(pv_recording_phase_interruption) : "";
        body.addView(layout.text(ui.s(pv_capture_kept,part.count)+suffix,13,ui.sub,false));
        layout.gap(body,7);
        lookup(part.request);
    }

    private void direction(LinearLayout row,int index,boolean forward) {
        ImageView icon=ui.icon(R.drawable.pv_chevron,ui.ink);
        if(!forward) icon.setRotation(180);
        icon.setPadding(ui.dp(15),ui.dp(15),ui.dp(15),ui.dp(15));
        icon.setContentDescription(ui.s(forward ? pv_capture_after : pv_capture_before));
        row.addView(icon,ui.square(44));
        layout.tap(icon,forward ? "captureNext" : "capturePrevious",()->section(index));
        boolean available=index>=0 && index<links.parts.size();
        icon.setEnabled(available);
        icon.setAlpha(available ? 1f : 0.23f);
    }

    private void lookup(String key) {
        int token=++generation;
        if(key==null || key.isEmpty()) {
            notice(pv_capture_no_key);
            return;
        }
        LinearLayout box=ui.column();
        body.addView(box);
        box.addView(layout.text(ui.s(pv_history_loading),13,ui.sub,false));
        host.history.requestSummary(key,(r,error)->{
            if(!current(token)) return;
            box.removeAllViews();
            if(error!=null) { retry(box,pv_history_storage_failed,error); return; }
            if(r==null) { notice(pv_capture_missing); return; }
            layout.gap(box,7);
            TextView label=layout.text(ui.s(pv_capture_details)+" · "+text.status(r),12,InspectorOptics.etch(ui),true);
            label.setTag("puntivia.captureOriginal");
            box.addView(label);
            layout.gap(box,6);
            box.addView(layout.text(text.summary(r),15,ui.ink,true));
            layout.gap(box,6);
            box.addView(layout.text(text.date(r.receivedAtMs,true),13,ui.sub,false));
            amount(box,pv_history_callbacks_count,r.fields.get("callbackCount"));
            amount(box,pv_history_delivered_count,r.fields.get("deliveredCount"));
            if(text.interrupted(r)) {
                layout.gap(box,6);
                box.addView(layout.text(ui.s(pv_history_interrupted_hint),13,ui.sub,false));
            }
        });
    }

    private void amount(LinearLayout box,int label,String value) {
        layout.gap(box,6);
        LinearLayout row=ui.row();
        layout.flexible(row,layout.text(ui.s(label),13,ui.sub,false));
        row.addView(layout.text(value==null ? ui.s(pv_history_not_recorded) : value,15,ui.ink,true));
        box.addView(row);
    }

    private void notice(int key) {
        TextView status=layout.text(ui.s(key),13,ui.sub,false);
        status.setTag("puntivia.captureNotice");
        body.addView(status);
    }

    private void retry(LinearLayout box,int message,Exception error) {
        layout.row(box,"captureRetry",ui.s(pv_retry),ui.s(message)+" · "+InspectorHistory.describe(error),
                R.drawable.pv_refresh,0,this::load);
    }
}

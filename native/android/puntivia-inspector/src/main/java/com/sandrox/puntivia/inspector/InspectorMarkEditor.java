package com.sandrox.puntivia.inspector;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Edit the selected reading in place, without closing its detail sheet or seeking the player. */
final class InspectorMarkEditor {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private InspectorReviewMark.Target target;
    private InspectorRequestReview request;
    private InspectorTrackReports reports;
    private final InspectorReviewMark mark;
    private InspectorReviewMark previous;
    private final LinearLayout body;
    private final Runnable changed;

    static void add(PuntiviaInspectorActivity host,LinearLayout parent,InspectorTrack track,
                    InspectorReviewScope scope,InspectorReviewMark mark) {
        if(mark==null || scope.local && mark.period==null || !host.runtime.hasConsent()) return;
        InspectorReviewMark.Target target;
        if(scope.savedID!=null) target=new InspectorReviewMark.Target(scope.savedID,false);
        else if(track.recording!=null) target=new InspectorReviewMark.Target(track.recording.id,true);
        else if(scope.request!=null) target=null;
        else return;
        InspectorMarkEditor editor=new InspectorMarkEditor(host,parent,target,mark,null);
        editor.request=scope.request;
        editor.reports=track.reports;
        editor.load();
    }

    static void interval(PuntiviaInspectorActivity host,LinearLayout parent,InspectorBackgroundSnapshot data,int selected) {
        InspectorReviewMark mark=InspectorReviewMark.interval(data,selected);
        if(mark!=null && host.runtime.hasConsent())
            new InspectorMarkEditor(host,parent,new InspectorReviewMark.Target(data.id,true),mark,null).load();
    }

    InspectorMarkEditor(PuntiviaInspectorActivity host,LinearLayout parent,InspectorReviewMark.Target target,
                        InspectorReviewMark mark,Runnable changed) {
        this.host=host;
        this.u=host.ui;
        this.mark=mark;
        this.target=target;
        this.changed=changed;
        body=u.column();
        parent.addView(body,new LinearLayout.LayoutParams(-1,-2));
        if(changed!=null) {
            previous=mark;
            show();
        }
    }

    private void load() {
        body.removeAllViews();
        if(target==null) {
            request.resolve(host,(saved,error)->{
                if(error!=null) { failed(error); return; }
                target=saved;
                if(target==null) show(); else load();
            });
            return;
        }
        host.recording.access(db->db.marks.read(target),(items,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error!=null) { failed(error); return; }
            previous=null;
            for(InspectorReviewMark item:items) if(item.matches(mark)) { previous=item; break; }
            show();
        });
    }

    private void failed(Exception issue) {
        body.addView(button(pv_retry,"reviewMarkRetry",false,this::load));
        warning(issue);
    }

    static void bookmark(TextView view,InspectorViews u,boolean filled,int color) {
        Drawable glyph=u.context.getDrawable(filled ? R.drawable.pv_bookmark_filled : R.drawable.pv_bookmark).mutate();
        glyph.setTint(color);
        glyph.setBounds(0,0,u.dp(17),u.dp(17));
        view.setCompoundDrawablePadding(u.dp(7));
        view.setCompoundDrawables(glyph,null,null,null);
    }

    private TextView button(int key,String id,boolean primary,Runnable action) {
        TextView view=u.text(14,u.ink,true);
        view.setText(key);
        view.setTag("puntivia."+id);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(u.dp(46));
        view.setPadding(u.dp(10),u.dp(8),u.dp(10),u.dp(8));
        view.setOnClickListener(v->action.run());
        InspectorActionButton.style(view,u,primary,false,10,InspectorActionButton.Elevation.NAVIGATION);
        return view;
    }

    private void show() {
        body.removeAllViews();
        body.setPadding(0,u.dp(10),0,u.dp(6));
        int key=target==null ? pv_review_archive : changed!=null ? pv_review_rename : previous!=null ? pv_review_edit :
                mark.trial!=null ? pv_trial_add : mark.reading==InspectorReviewMark.Reading.PERIOD ? pv_review_mark_interval :
                mark.frame>=0 || mark.first==mark.last ? pv_review_add : pv_review_pair;
        TextView view=button(key,"reviewMark",false,this::edit);
        if(changed==null && previous!=null && !previous.name.isEmpty()) {
            view.setText(u.s(key)+"  ·  "+previous.name);
            view.setMaxLines(2);
            view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if(changed==null) InspectorActionButton.leadingIcon(view,u,
                previous==null ? R.drawable.pv_bookmark : R.drawable.pv_bookmark_filled,17,7);
        body.addView(view,new LinearLayout.LayoutParams(-1,-2));
    }

    private TextView caption(String value,int size,int color,boolean strong) {
        TextView row=u.text(size,color,strong);
        row.setText(value);
        row.setFontFeatureSettings("tnum");
        row.setPadding(0,0,0,u.dp(4));
        body.addView(row,new LinearLayout.LayoutParams(-1,-2));
        return row;
    }

    private void preview() {
        InspectorSavedHistory.Draft draft=request.draft;
        InspectorSavedHistory.Summary data=draft.summary;
        if(mark.trial!=null) caption(mark.trial.caption(u,reports.stop(mark.trial.report)),13,u.sub,true);
        caption(mark.evidence(u,reports),13,InspectorRequestDistribution.blue(u),true);
        InspectorReportFlow flow=InspectorReportFlow.archiving(u,reports,mark);
        flow.setTag("puntivia.reviewMarkFlow");
        body.addView(flow,new LinearLayout.LayoutParams(-1,u.dp(80)));
        caption(u.s(pv_review_snapshot,data.count),16,u.ink,true).setTag("puntivia.reviewMarkScope");
        caption(u.s(pv_request_started)+"  "+new InspectorHistoryText(host).date(draft.record.receivedAtMs,true),13,u.sub,false);
        if(data.incomplete()) caption(u.s(pv_archive_lost,data.total-data.count),13,u.bad,false);
        else if(data.total==null) caption(u.s(pv_archive_unknown),13,u.sub,false);
        if(data.ongoing) caption(u.s(pv_review_cutoff),13,u.sub,false);
        caption(u.s(host.recording.persistent ? pv_archive_persistence : pv_library_storage_memory),13,u.sub,false);
    }

    private void edit() {
        body.removeAllViews();
        if(target==null) preview();
        InspectorInputField input=new InspectorInputField(u,u.s(pv_review_name),u.s(pv_review_name)).withoutLabel();
        input.edit.setTag("puntivia.reviewMarkName");
        input.edit.setText(previous==null ? "" : previous.name);
        LinearLayout.LayoutParams field=new LinearLayout.LayoutParams(-1,-2);
        field.setMargins(0,target==null ? u.dp(4) : 0,0,u.dp(8));
        body.addView(input,field);
        LinearLayout row=u.row();
        body.addView(row);
        row.addView(button(pv_cancel,"reviewMarkCancel",false,this::show),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(new View(u.context),new LinearLayout.LayoutParams(u.dp(8),1));
        row.addView(button(target==null ? pv_review_archive : pv_review_saved,"reviewMarkSave",true,()->write(input.edit.getText().toString())),
                new LinearLayout.LayoutParams(0,-2,1));
        if(target==null) body.post(()->{
            if(body.isAttachedToWindow() && input.getParent()==body)
                body.requestRectangleOnScreen(new android.graphics.Rect(0,0,body.getWidth(),body.getHeight()),false);
        });
        if(previous!=null) {
            TextView remove=u.text(14,u.bad,true);
            remove.setText(pv_review_remove);
            remove.setGravity(Gravity.CENTER);
            u.makeAction(remove,"reviewMarkRemove",10,android.graphics.Color.TRANSPARENT);
            remove.setOnClickListener(v->{
                remove.setText(pv_review_confirm);
                remove.setOnClickListener(confirm->write(null));
            });
            body.addView(remove,new LinearLayout.LayoutParams(-1,u.dp(46)));
        }
    }

    private void warning(Exception issue) {
        TextView error=u.text(13,u.bad,false);
        error.setText(issue instanceof InspectorHistoryDatabase.ReceiptsChanged ? u.s(pv_archive_changed) :
                issue instanceof android.database.sqlite.SQLiteFullException ? u.s(pv_archive_full) : InspectorHistory.describe(issue));
        error.setTag("puntivia.reviewMarkError");
        body.addView(error);
    }

    private void write(String name) {
        if(!host.runtime.hasConsent()) return;
        View warning=body.findViewWithTag("puntivia.reviewMarkError");
        if(warning!=null) body.removeView(warning);
        InspectorReviewMark old=previous;
        String active=host.recording.protectedID();
        setEnabled(body,false);
        if(target==null) {
            request.save(host,mark,name,(saved,error)->{
                if(!body.isAttachedToWindow()) return;
                setEnabled(body,true);
                if(error!=null) { warning(error); return; }
                target=saved;
                load();
            });
            return;
        }
        host.recording.access(db->{
            db.marks.edit(target,mark,old,name,active);
            return true;
        },(value,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error==null) host.recording.libraryChanged();
            if(!body.isAttachedToWindow()) return;
            setEnabled(body,true);
            if(error!=null) { warning(error); return; }
            if(changed!=null) changed.run();
            else load();
        });
    }

    private static void setEnabled(View v,boolean value) {
        v.setEnabled(value);
        if(v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) setEnabled(group.getChildAt(i),value);
        }
    }
}

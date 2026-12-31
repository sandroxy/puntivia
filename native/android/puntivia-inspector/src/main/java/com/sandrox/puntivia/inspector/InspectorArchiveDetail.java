package com.sandrox.puntivia.inspector;

import android.content.DialogInterface;
import android.database.sqlite.SQLiteFullException;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.Subscription;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Save and reopen the same evidence projection; archived actions never consult the live journal. */
final class InspectorArchiveDetail {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final InspectorHistoryPage.Visit visit;
    private final InspectorViews u;
    private boolean writing;
    private final InspectorArchiveLinks links;

    InspectorArchiveDetail(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout,InspectorHistoryText text,
                           InspectorHistoryPage.Visit visit) {
        this.host=host;
        this.layout=layout;
        this.text=text;
        this.visit=visit;
        u=layout.u;
        links=new InspectorArchiveLinks(host,tools,layout,text,visit);
    }

    void heading() {
        InspectorHistoryDatabase.Record row=visit.record;
        LinearLayout header=u.row(), labels=u.column();
        header.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(header,labels);
        TextView title=row.isRequest() ? layout.text(text.status(row),23,u.ink,true)
                : InspectorOptics.title(u,text.status(row),30);
        title.setTag("puntivia.historyDetail");
        labels.addView(title);
        layout.gap(labels,6);
        labels.addView(layout.text(text.date(row.receivedAtMs,true),13,u.sub,false));
        TextView save=u.button(pv_library_short,"archiveSave",this::sheet);
        save.setTextSize(14);
        save.setMinHeight(u.dp(48));
        save.setPadding(u.dp(12),0,u.dp(12),0);
        save.setContentDescription(u.s(row.isRequest() ? pv_archive_save_request : pv_archive_save_receipt));
        InspectorActionButton.style(save,u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        android.graphics.drawable.Drawable icon=u.context.getDrawable(R.drawable.pv_archive).mutate();
        icon.setBounds(0,0,u.dp(18),u.dp(18));
        icon.setTintList(save.getTextColors());
        save.setCompoundDrawablePadding(u.dp(6));
        save.setCompoundDrawables(icon,null,null,null);
        header.addView(save,layout.lp(-2,-2));
        layout.page.addView(header);
        layout.gap(layout.page,14);
        links.attach();
    }

    private void sheet() {
        if(!host.runtime.hasConsent() || writing) return;
        if(visit.record.isRequest() && (visit.evidence==null || visit.evidence.isEmpty())) {
            host.notification.show(layout.surface.navigation,InspectorNotification.Kind.INFO,u.s(pv_history_loading));
            return;
        }
        InspectorSavedHistory.Draft draft=new InspectorSavedHistory.Draft(visit.record,
                visit.record.isRequest() ? visit.evidence.get(0) : null,text.interrupted(visit.record));
        InspectorSavedHistory.Summary data=draft.summary;
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_archive_save));
        LinearLayout body=sheet.content;
        layout.gap(body,8);
        InspectorArchiveEntry sample=new InspectorArchiveEntry(layout,text,false);
        sample.show(data,draft.record.receivedAtMs,null);
        body.addView(sample);
        layout.gap(body,14);
        layout.line(body,0);
        layout.gap(body,14);
        body.addView(layout.text(u.s(data.request ? pv_archive_whole : pv_archive_one),14,u.ink,true));
        if(data.ongoing) hint(body,u.s(pv_archive_fixed),InspectorOptics.etch(u));
        if(data.incomplete()) {
            layout.gap(body,12);
            body.addView(layout.text(u.s(pv_archive_available,data.count,data.total),17,u.ink,true));
            hint(body,u.s(pv_archive_lost,data.total-data.count),u.bad);
        }
        else if(data.request && data.total==null) hint(body,u.s(pv_archive_unknown),u.sub);
        layout.gap(body,14);
        InspectorInputField name=new InspectorInputField(u,u.s(pv_archive_name),u.s(pv_archive_name)).withoutLabel();
        name.edit.setTag("puntivia.archiveName");
        body.addView(name);
        Switch pin=layout.toggle(body,u.s(pv_archive_pin),"","archivePinOnSave",false,checked->{});
        hint(body,u.s(host.recording.persistent ? pv_archive_persistence : pv_library_storage_memory),u.sub);
        TextView warning=layout.text("",13,u.bad,false);
        warning.setVisibility(View.GONE);
        warning.setPadding(0,u.dp(12),0,0);
        body.addView(warning);
        layout.gap(body,8);
        sheet.confirmAction(()->{
            if(writing || !host.runtime.hasConsent()) return;
            boolean pinToHome=pin.isChecked();
            String title=name.edit.getText().toString();
            writing=true;
            warning.setVisibility(View.GONE);
            lock(sheet,name,true);
            host.history.collect(draft,(batch,issue)->{
                if(!sheet.dialog.isShowing() || !host.runtime.hasConsent()) { writing=false; return; }
                if(issue!=null) { failed(sheet,name,warning,issue); return; }
                host.recording.access(db->db.snapshots.save(batch,title,System.currentTimeMillis(),pinToHome),(result,error)->{
                    writing=false;
                    if(!sheet.dialog.isShowing() || !host.runtime.hasConsent()) return;
                    if(error!=null) { failed(sheet,name,warning,error); return; }
                    host.recording.libraryChanged();
                    links.saved(result);
                    sample.setPivotX(0);
                    sample.animate().scaleX(0.82f).scaleY(0.82f).alpha(0.35f).setDuration(200).start();
                    sheet.requestDismiss();
                });
            });
        });
        Subscription withdrawal=host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
        sheet.onDismiss(()->{ withdrawal.close(); links.closed(); });
        sheet.show();
    }

    private void hint(LinearLayout body,String value,int ink) {
        layout.gap(body,14);
        body.addView(layout.text(value,13,ink,false));
    }

    private void lock(InspectorSheet sheet,InspectorInputField name,boolean busy) {
        for(String id:new String[]{"sheetCancel","sheetConfirm"})
            sheet.dialog.getWindow().getDecorView().findViewWithTag("puntivia."+id).setEnabled(!busy);
        View pin=sheet.content.findViewWithTag("puntivia.archivePinOnSave");
        if(pin!=null) pin.setEnabled(!busy);
        sheet.dialog.setCancelable(!busy);
        name.edit.setEnabled(!busy);
    }

    private void failed(InspectorSheet sheet,InspectorInputField name,TextView warning,Exception error) {
        writing=false;
        lock(sheet,name,false);
        warning.setText(error instanceof InspectorHistoryDatabase.ReceiptsChanged ? u.s(pv_archive_changed)
                : error instanceof SQLiteFullException ? u.s(pv_archive_full) : InspectorHistory.describe(error));
        warning.setVisibility(View.VISIBLE);
    }

    void opened() {
        InspectorSavedHistory saved=visit.saved;
        InspectorSavedHistory.Summary info=saved.item.saved;
        LinearLayout page=layout.page;
        InspectorArchiveEntry entry=new InspectorArchiveEntry(layout,text,false);
        entry.show(info,saved.item.started,saved.item.name);
        page.addView(entry);
        layout.gap(page,8);
        TextView time=layout.text(u.s(pv_archive_time)+" · "+text.date(saved.item.updated,true),12,u.sub,false);
        time.setTag("puntivia.savedHistory");
        LinearLayout stamp=u.row();
        stamp.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(stamp,time);
        LinearLayout.LayoutParams key=layout.lp(44,44);
        key.rightMargin=u.dp(8);
        stamp.addView(InspectorArchivePin.action(host,u,saved.item.id,false),key);
        ImageView edit=u.icon(R.drawable.pv_edit,u.ink);
        edit.setContentDescription(u.s(pv_archive_edit));
        edit.setTag("puntivia.archiveRename");
        InspectorActionButton.style(edit,u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        int inset=u.dp(12);
        edit.setPadding(inset,inset,inset,inset);
        edit.setOnClickListener(v->rename(saved,entry));
        stamp.addView(edit,layout.lp(44,44));
        page.addView(stamp);
        if(info.incomplete()) hint(page,u.s(pv_archive_retained,info.count,info.total)+" · "+
                u.s(pv_archive_lost,info.total-info.count),u.bad);
        else if(info.request && info.total==null) hint(page,u.s(pv_archive_unknown),u.sub);
        if(saved.track!=null) {
            LinearLayout actions=u.row();
            layout.gap(page,14);
            page.addView(actions);
            if(!info.single && saved.track.playback!=null) {
                TextView play=action(pv_track_review,"trackReview",true,()->{
                    if(host.runtime.hasConsent() && host.trackPlayer==null) InspectorTrackPlayer.open(host,saved.track,InspectorReviewScope.saved(saved));
                });
                layout.flexible(actions,play);
                actions.addView(new View(u.context),layout.lp(8,1));
            }
            layout.flexible(actions,action(pv_archive_see,"savedReports",false,()->{
                if(!host.runtime.hasConsent()) return;
                InspectorSheet sheet=new InspectorSheet(u,u.s(pv_track_reports));
                new InspectorReportSheet(host,saved.track,InspectorReviewScope.saved(saved),sheet,null).timeline();
                Subscription withdrawal=host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
                sheet.onDismiss(withdrawal::close);
                sheet.show();
            }));
            if(!info.single && saved.track.playback!=null) page.addView(InspectorMarkDirectory.link(host,saved));
        }
        links.attach();
        if(!info.request) {
            layout.gap(page,16);
            layout.line(page,0);
        }
    }

    private void rename(InspectorSavedHistory saved,InspectorArchiveEntry entry) {
        if(writing || !host.runtime.hasConsent()) return;
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_archive_edit));
        InspectorRecordingArchive.Item item=saved.item;
        InspectorInputField name=new InspectorInputField(u,u.s(pv_archive_name),
                InspectorArchiveSearch.caption(item.saved,host.fmt)).withoutLabel();
        name.edit.setTag("puntivia.archiveName");
        name.edit.setText(item.name);
        layout.gap(sheet.content,12);
        sheet.content.addView(name);
        TextView warning=layout.text("",13,u.bad,false);
        warning.setVisibility(View.GONE);
        sheet.content.addView(warning);
        layout.gap(sheet.content,12);
        sheet.confirmAction(()->{
            if(writing || !host.runtime.hasConsent()) return;
            String value=name.edit.getText().toString().trim();
            writing=true;
            lock(sheet,name,true);
            host.recording.access(db->{ db.snapshots.rename(item.id,value); return true; },(ok,error)->{
                writing=false;
                if(!sheet.dialog.isShowing() || !host.runtime.hasConsent()) return;
                if(error!=null) { failed(sheet,name,warning,error); return; }
                host.recording.libraryChanged();
                item.name=value.isEmpty() ? null : value;
                entry.show(item.saved,item.started,item.name);
                links.reload();
                sheet.requestDismiss();
            });
        });
        Subscription withdrawal=host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
        sheet.onDismiss(withdrawal::close);
        sheet.show();
    }

    private TextView action(int title,String id,boolean primary,Runnable command) {
        TextView control=u.button(title,id,command);
        control.setMinHeight(u.dp(48));
        control.setTextSize(15);
        control.setGravity(Gravity.CENTER);
        InspectorActionButton.style(control,u,primary,false,10,InspectorActionButton.Elevation.NAVIGATION);
        return control;
    }

    void removeButton() {
        layout.gap(layout.page,18);
        layout.button(layout.page,pv_archive_remove,"archiveRemove",0,()->{
            InspectorDialog confirm=new InspectorDialog(u);
            confirm.setTitle(pv_archive_remove_title);
            confirm.setMessage(u.s(pv_archive_remove_hint)+"\n"+u.s(pv_archive_remove_pin));
            confirm.setButton(DialogInterface.BUTTON_NEGATIVE,u.s(pv_cancel),false,null);
            confirm.setButton(DialogInterface.BUTTON_POSITIVE,u.s(pv_archive_remove),true,(d,w)->{
                if(!host.runtime.hasConsent() || writing) return;
                writing=true;
                host.recording.access(db->{ db.snapshots.delete(visit.saved.item.id); return true; },(result,error)->{
                    writing=false;
                    if(!host.runtime.hasConsent() || !host.tools.showing(visit)) return;
                    if(error==null) { host.recording.libraryChanged(); host.tools.back(); }
                    else host.notification.show(layout.surface.navigation,InspectorNotification.Kind.ERROR,InspectorHistory.describe(error));
                });
            });
            confirm.show();
        },false,true);
    }
}

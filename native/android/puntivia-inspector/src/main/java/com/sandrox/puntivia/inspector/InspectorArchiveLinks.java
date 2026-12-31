package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;

/** A receipt for the write and a durable route back to all snapshots of this source. */
final class InspectorArchiveLinks {
    private static final int SIZE=4;
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final InspectorHistoryPage.Visit visit;
    private final InspectorViews ui;
    private final LinearLayout slot;
    private List<Item> items=Collections.emptyList();
    private int generation;
    private boolean busy;
    private LinearLayout issue;
    private InspectorSavedStore.Result written;

    InspectorArchiveLinks(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout,
                          InspectorHistoryText text,InspectorHistoryPage.Visit visit) {
        this.host=host;
        this.tools=tools;
        this.layout=layout;
        this.text=text;
        this.visit=visit;
        ui=layout.u;
        slot=ui.column();
    }

    void attach() {
        if(visit.saved==null && visit.record.isRequest()) {
            slot.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                final Runnable refresh=()->{
                    if(visit.snapshot!=null && items.stream().noneMatch(item->visit.snapshot.equals(item.id))) reload();
                };
                public void onViewAttachedToWindow(View v) { host.recording.libraryReaders.add(refresh); }
                public void onViewDetachedFromWindow(View v) { host.recording.libraryReaders.remove(refresh); }
            });
        }
        layout.page.addView(slot);
        reload();
    }

    void saved(InspectorSavedStore.Result result) { written=result; }

    void closed() {
        if(written==null || !tools.showing(visit) || !host.runtime.hasConsent()) return;
        visit.snapshot=written.id;
        visit.comparing=false;
        reload();
    }

    private boolean valid(int token) {
        return generation==token && tools.showing(visit) && host.runtime.hasConsent() && slot.getParent()==layout.page;
    }

    void reload() {
        if(!host.runtime.hasConsent()) return;
        int token=++generation;
        host.recording.access(db->db.snapshots.related(visit.record),(result,error)->{
            if(!valid(token)) return;
            busy=false;
            slot.removeAllViews();
            if(error!=null) { failed(error); return; }
            items=result;
            if(items.isEmpty() || items.size()==1 && visit.saved!=null) return;
            String id=visit.saved==null ? visit.snapshot : visit.saved.item.id;
            int index=0;
            for(int i=0;i<items.size();i++) if(items.get(i).id.equals(id)) index=i;
            if(!visit.comparing) visit.snapshotPage=index/SIZE;
            visit.snapshot=items.get(index).id;
            boolean expand=visit.comparing && items.size()>1;
            render(Collections.emptyList(),false);
            if(expand) compare(Math.min(visit.snapshotPage,(items.size()-1)/SIZE),false);
        });
    }

    private void failed(Exception error) {
        if(issue!=null) slot.removeView(issue);
        issue=ui.column();
        slot.addView(issue);
        layout.gap(issue,6);
        issue.addView(layout.text(InspectorHistory.describe(error),13,ui.bad,false));
        layout.button(issue,pv_retry,"archiveRetry",0,this::reload,false);
    }

    private void render(List<InspectorSnapshotTimeline> rows,boolean animate) {
        slot.removeAllViews();
        Item selected=items.get(0);
        for(Item file:items) if(file.id.equals(visit.snapshot)) selected=file;
        Item item=selected;
        boolean many=items.size()>1;
        if(visit.saved!=null) layout.gap(slot,12);
        String status=written==null ? null : ui.s(written.created ? pv_archive_after : pv_archive_existing);
        LinearLayout receipt=visit.saved==null ? receipt(layout,text,item,items.size(),status,!rows.isEmpty())
                : disclosure(layout,items.size(),!rows.isEmpty());
        receipt.setTag("puntivia.archiveLink");
        receipt.setFocusable(true);
        receipt.setOnClickListener(v->{
            if(busy) return;
            if(!many) open(item);
            else if(rows.isEmpty()) compare(visit.snapshotPage,true);
            else {
                visit.comparing=false;
                render(Collections.emptyList(),false);
            }
        });
        slot.addView(receipt);
        layout.gap(slot,10);
        if(written!=null) {
            reveal(receipt,0,true);
            written=null;
        }
        if(rows.isEmpty()) return;
        String current=visit.saved==null ? null : visit.saved.item.id;
        slot.addView(new InspectorSnapshotList(layout,text,rows,current,this::open,animate));
        if(items.size()>SIZE) slot.addView(new InspectorPagination(layout,visit.snapshotPage,(items.size()+SIZE-1)/SIZE,
                false,"snapshots",page->compare(page,true)));
        layout.gap(slot,12);
    }

    // A saved page already shows this copy's name, shape and timestamp in its header.
    static LinearLayout disclosure(InspectorToolLayout layout,int total,boolean expanded) {
        InspectorViews ui=layout.u;
        LinearLayout row=ui.row();
        InspectorActionButton.style(row,ui,false,false,12,InspectorActionButton.Elevation.NAVIGATION);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(46));
        layout.pad(row,14,8);
        layout.flexible(row,layout.text(ui.s(pv_archive_links,total),14,ui.ink,true));
        ImageView arrow=ui.icon(R.drawable.pv_chevron,ui.sub);
        arrow.setRotation(expanded ? -90 : 90);
        row.addView(arrow,layout.lp(15,15));
        return row;
    }

    static LinearLayout receipt(InspectorToolLayout layout,InspectorHistoryText text,Item item,int total,
                                String status,boolean expanded) {
        InspectorViews ui=layout.u;
        LinearLayout row=ui.row();
        InspectorActionButton.style(row,ui,false,false,16,InspectorActionButton.Elevation.NAVIGATION);
        row.setGravity(Gravity.CENTER_VERTICAL);
        layout.pad(row,12,12);
        FrameLayout box=new FrameLayout(ui.context);
        InspectorArchiveMark mark=new InspectorArchiveMark(ui);
        mark.display(item.saved,"failed".equals(item.saved.outcome) || "error".equals(item.saved.category));
        mark.setScaleX(0.69f);
        mark.setScaleY(0.69f);
        box.addView(mark,new FrameLayout.LayoutParams(ui.dp(80),ui.dp(78),Gravity.CENTER));
        row.addView(box,layout.lp(56,54));
        LinearLayout labels=ui.column();
        layout.pad(labels,10,0);
        layout.flexible(row,labels);
        String title=total>1 ? ui.s(pv_archive_links,total) : ui.s(pv_archive_done);
        if(status!=null) title=total>1 ? status+" · "+title : status;
        if(item.pinned) title+=" · "+ui.s(pv_archive_pinned);
        labels.addView(layout.text(title,12,InspectorOptics.etch(ui),true));
        layout.gap(labels,3);
        TextView name=layout.text(item.name==null ? InspectorArchiveSearch.caption(item.saved,text.host.fmt) : item.name,15,ui.ink,true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(name);
        layout.gap(labels,3);
        labels.addView(layout.text(text.date(item.updated,false)+" "+text.readingTime(item.updated,false),12,ui.sub,false));
        ImageView arrow=ui.icon(R.drawable.pv_chevron,ui.sub);
        if(total>1) arrow.setRotation(expanded ? -90 : 90);
        row.addView(arrow,layout.lp(15,15));
        return row;
    }

    static void reveal(View view,int delay,boolean receipt) {
        if(android.os.Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(0);
        view.setTranslationY(view.getResources().getDisplayMetrics().density*(receipt ? 10:-12));
        if(receipt) {
            view.setPivotX(0);
            view.setPivotY(0);
            view.setScaleX(0.91f);
            view.setScaleY(0.91f);
        }
        view.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setStartDelay(delay).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    private void compare(int page,boolean animate) {
        if(busy || !host.runtime.hasConsent()) return;
        busy=true;
        int token=++generation;
        List<Item> selected=items.subList(page*SIZE,Math.min((page+1)*SIZE,items.size()));
        host.recording.access(db->db.snapshots.timelines(selected),(rows,error)->{
            if(!valid(token)) return;
            busy=false;
            if(error!=null) { failed(error); return; }
            visit.comparing=true;
            visit.snapshotPage=page;
            render(rows,animate);
        });
    }

    private void open(Item item) {
        if(busy || !host.runtime.hasConsent()) return;
        busy=true;
        int token=++generation;
        host.recording.access(db->db.snapshots.read(item),(saved,error)->{
            if(!valid(token)) return;
            busy=false;
            if(error!=null) { failed(error); return; }
            if(slot.isShown() && slot.hasWindowFocus()) tools.openSavedHistory(saved);
        });
    }
}

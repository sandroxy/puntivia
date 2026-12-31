package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.*;
import com.sandrox.puntivia.inspector.InspectorEventJournal.*;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Holds the reader on the same snapshot while visiting requests or inspecting a single event. */
final class InspectorHistoryEvents {
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final Map<String,InspectorJournalRow.State> rows=new HashMap<>();
    private InspectorEventJournal journal;
    private Filter filter=new Filter();
    private Result result;
    private boolean raw;
    private int groupPage,eventPage;
    private String focused;
    private int focusedEvent;
    private LinearLayout content;
    private int revision;
    private InspectorViews ui;

    InspectorHistoryEvents(InspectorTools tools,InspectorToolLayout layout,InspectorHistoryText text) {
        this.tools=tools; this.layout=layout; this.text=text;
    }
    private String s(int id) { return ui.s(id); }
    void show() {
        ui=layout.u;
        content=ui.column();
        layout.page.addView(content);
        if(journal==null) load();
        else render();
    }
    private void load() {
        int token=++revision;
        content.removeAllViews();
        content.addView(layout.text(s(pv_history_loading),14,ui.sub,false));
        text.host.history.journal((snapshot,error)->{
            if(revision!=token || !text.host.runtime.hasConsent() || content.getParent()!=layout.page) return;
            if(error!=null) {
                content.removeAllViews();
                layout.row(content,"journalRetry",s(pv_history_refresh),s(pv_history_storage_failed)+" · "+
                        InspectorHistory.describe(error),R.drawable.pv_refresh,this::load);
                return;
            }
            journal=snapshot;
            apply(filter);
        });
    }
    private void apply(Filter f) {
        filter=f;
        rows.clear();
        groupPage=eventPage=0;
        focused=null;
        result=journal.select(filter,r->text.host.fmt.serviceEvent(r.outcome));
        render();
        layout.surface.scroll.scrollTo(0,0);
    }
    private void option(LinearLayout line,String id,String title,boolean selected,Runnable action) {
        TextView control=layout.text(title,13,ui.ink,true);
        control.setGravity(Gravity.CENTER);
        control.setMinHeight(ui.dp(44));
        layout.pad(control,3,0);
        control.setSelected(selected);
        layout.tap(control,id,action);
        InspectorActionButton.style(control,ui,selected,false,11,InspectorActionButton.Elevation.NAVIGATION);
        layout.flexible(line,control);
    }
    private void controls() {
        LinearLayout line=ui.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBaselineAligned(false);
        content.addView(line);
        option(line,"journalRuns",s(pv_journal_runs),!raw,()->{ if(raw){raw=false;render();} });
        line.addView(new View(ui.context),layout.lp(6,1));
        option(line,"journalEvents",s(pv_journal_events),raw,()->{ if(!raw){raw=true;render();} });
        icon(line,"journalFilter",pv_journal_filter,R.drawable.pv_filter,filter.active(),
                ()->new InspectorEventFilters(layout,journal.activity,filter,this::apply));
        icon(line,"journalRefresh",pv_journal_updated,R.drawable.pv_refresh,false,this::load);
        layout.gap(content,12);
        LinearLayout stats=ui.row();
        stats.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(stats);
        String totals=ui.s(pv_journal_span,result.groups.size()-result.independent,result.events.size());
        if(result.independent>0) totals+=" · "+ui.s(pv_journal_separate,result.independent);
        TextView total=layout.text(totals,14,ui.ink,true);
        total.setTag("puntivia.journalTotals");
        layout.flexible(stats,total);
        if(!filter.active() && result.failures>0) {
            LinearLayout errors=ui.row();
            errors.setGravity(Gravity.CENTER_VERTICAL);
            errors.setMinimumHeight(ui.dp(44));
            errors.addView(layout.text(ui.s(pv_journal_failed,result.failures),13,ui.bad,true));
            errors.addView(new View(ui.context),layout.lp(4,1));
            errors.addView(ui.icon(R.drawable.pv_chevron,ui.bad),ui.square(11));
            layout.tap(errors,"journalFailures",()->{
                Filter failures=new Filter();
                failures.kind=Kind.FAILURE;
                apply(failures);
            });
            stats.addView(errors);
        } else {
            TextView order=layout.text(s(raw ? pv_journal_reverse : pv_journal_header),12,ui.sub,false);
            layout.pad(order,4,0);
            stats.addView(order);
        }
        if(filter.active()) {
            LinearLayout reset=ui.row();
            reset.setMinimumHeight(ui.dp(44)); reset.setGravity(Gravity.CENTER_VERTICAL);
            layout.flexible(reset,layout.text(InspectorEventFilters.summary(ui,filter),13,ui.accent,true));
            reset.addView(layout.text(s(pv_history_reset_filter),13,ui.accent,false));
            layout.tap(reset,"journalReset",()->apply(new Filter()));
            content.addView(reset);
        }
    }
    private void icon(LinearLayout line,String id,int name,int icon,boolean active,Runnable action) {
        line.addView(new View(ui.context),layout.lp(8,1));
        ImageView v=ui.icon(icon,ui.ink);
        layout.pad(v,12,12);
        v.setContentDescription(s(name));
        layout.tap(v,id,action);
        InspectorActionButton.style(v,ui,active,false,22,InspectorActionButton.Elevation.NAVIGATION);
        line.addView(v,ui.square(44));
    }
    private void render() {
        content.removeAllViews();
        controls();
        int page=raw ? eventPage : groupPage;
        int count=raw ? result.events.size() : result.groups.size();
        if(count==0) {
            layout.gap(content,20);
            layout.row(content,"historyNoEvents",s(journal.entries.isEmpty() ? pv_history_no_events : pv_journal_no_results),
                    raw && !result.groups.isEmpty() ? s(pv_journal_silent) : "",0,null);
            return;
        }
        String day=null;
        for(int i=page*50;i<Math.min(count,page*50+50);i++) {
            Record event=raw ? result.events.get(i) : null;
            int index=raw ? result.groupByEvent.get(event.id) : i;
            Match match=result.groups.get(index);
            long stamp=raw ? event.receivedAtMs : match.entry.time();
            String date=text.date(stamp,false);
            if(!date.equals(day)) {
                layout.gap(content,18);
                LinearLayout header=ui.row(); header.setGravity(Gravity.CENTER_VERTICAL);
                TextView heading=layout.text(date,18,ui.ink,false); heading.setTypeface(ui.numericSerif);
                header.addView(heading);
                header.addView(new View(ui.context),layout.lp(12,1));
                View rule=new View(ui.context);rule.setBackgroundColor(ui.outline);
                header.addView(rule,new LinearLayout.LayoutParams(0,1,1));
                content.addView(header);
                layout.gap(content,5);
                day=date;
            }
            InspectorJournalRow.State state=rows.computeIfAbsent(match.entry.last().id,k->{
                InspectorJournalRow.State initial=new InspectorJournalRow.State();
                Record focus=match.emphasis;
                if(focus==null && !match.hits.isEmpty() && match.hits.size()<match.entry.events.size()) focus=match.hits.get(0);
                if(focus!=null) initial.page=match.entry.events.indexOf(focus)/12;
                return initial;
            });
            InspectorJournalRow row=new InspectorJournalRow(layout,text,match,index,state,filter.active(),this::open);
            if(raw) row.raw(content,event,journal.simultaneous.contains(stamp),()->locate(index,event));
            else {
                View v=row.show(content);
                if(match.entry.last().id.equals(focused)) {
                    focused=null;
                    int eventIndex=focusedEvent;
                    v.post(()->{
                        if(!v.isAttachedToWindow()) return;
                        android.graphics.Rect bounds=new android.graphics.Rect();
                        v.getDrawingRect(bounds);
                        layout.surface.scroll.offsetDescendantRectToMyCoords(v,bounds);
                        int offset=bounds.top;
                        View step=v.findViewWithTag("puntivia.journalStep."+index+"."+eventIndex);
                        if(step!=null) {
                            step.getDrawingRect(bounds);
                            layout.surface.scroll.offsetDescendantRectToMyCoords(step,bounds);
                            if(bounds.bottom-offset>layout.surface.scroll.getHeight()-ui.dp(108))
                                offset=bounds.centerY()-layout.surface.scroll.getHeight()/2;
                        }
                        layout.surface.scroll.scrollTo(0,Math.max(0,offset));
                    });
                }
            }
        }
        if(count>50) {
            layout.gap(content,12);
            content.addView(new InspectorPagination(layout,page,(count+49)/50,false,"historyEvents",p->{
                if(raw) eventPage=p; else groupPage=p;
                render(); layout.surface.scroll.scrollTo(0,0);
            }));
        }
    }
    private void locate(int index,Record event) {
        raw=false;
        groupPage=index/50;
        Entry entry=result.groups.get(index).entry;
        focused=entry.last().id;
        InspectorJournalRow.State row=rows.get(focused);
        row.expanded=true;
        row.eventID=event.id;
        focusedEvent=entry.events.indexOf(event);
        row.page=focusedEvent/12;
        render();
    }
    private void open(Record request) {
        InspectorHistoryFilter scope=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
        tools.openHistory(request,new InspectorRequestEvidence.Link(scope,Collections.emptyMap(),null));
    }
}

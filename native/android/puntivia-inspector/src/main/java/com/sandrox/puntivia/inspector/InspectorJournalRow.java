package com.sandrox.puntivia.inspector;

import android.graphics.Color;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import com.sandrox.puntivia.inspector.InspectorEventJournal.Match;
import java.util.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorJournalRow {
    static final class State {
        boolean expanded,members;
        int page;
        String eventID;
        final InspectorRunDisclosure.State lanes=new InspectorRunDisclosure.State(-1);
    }
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorHistoryText text;
    private final Match match;
    private final InspectorServiceRun run;
    private final State state;
    private final int index;
    private final boolean filtered;
    private final Consumer<Record> open;
    private InspectorRunBracket frame;
    private LinearLayout body;

    InspectorJournalRow(InspectorToolLayout layout,InspectorHistoryText text,Match match,int index,
                        State state,boolean filtered,Consumer<Record> open) {
        this.layout=layout;
        ui=layout.u;
        this.text=text; this.match=match; run=match.entry.run; this.state=state;
        this.index=index; this.filtered=filtered; this.open=open;
    }
    private String s(int id) { return ui.s(id); }
    private String clock(Record e) { return text.readingTime(e.receivedAtMs,true); }
    private String name(Record e) {
        String code=e.fields.get("nativeCode");
        return text.host.fmt.serviceEvent(e.outcome)+(code==null ? "" : " · "+code);
    }
    private int color(Record e) {
        if(e==null) return ui.sub;
        return InspectorServiceRun.failed(e) ? ui.bad : ui.accent;
    }
    private TextView label(String value,int size,int ink,boolean bold) {
        TextView v=layout.text(value,size,ink,bold);
        v.setFontFeatureSettings("tnum");
        return v;
    }
    private LinearLayout line(LinearLayout parent) {
        LinearLayout row=ui.row(); row.setBaselineAligned(false); row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row); return row;
    }
    private String relation() {
        int n=run.requests.size();
        return n==0 ? s(pv_journal_unlinked) : n==1 ? s(pv_journal_request) : ui.s(pv_run_shared,n);
    }
    private String count() {
        int n=match.entry.events.size();
        if(match.hits.isEmpty()) return s(pv_journal_silent);
        if(filtered && match.hits.size()!=n) return ui.s(pv_journal_match,match.hits.size(),n);
        return n==1 ? s(pv_run_event) : ui.s(pv_run_events,n);
    }
    private String phase() {
        if(run==null) return s(pv_journal_single);
        if(run.start==null && run.stop!=null) return s(pv_journal_missing_start);
        if(run.start!=null && run.stop==null) return s(pv_journal_missing_end);
        return run.timed() ? "" : s(pv_run_unknown);
    }
    private void tap(View v,String id,Runnable action) {
        v.setBackground(ui.shape(Color.TRANSPARENT,12,false));
        layout.tap(v,id,action);
    }
    View show(LinearLayout parent) {
        Record highlight=run==null ? match.entry.last() : match.emphasis;
        frame=new InspectorRunBracket(ui,run!=null && run.start!=null,run!=null && run.stop!=null,run==null,color(highlight));
        parent.addView(frame);
        LinearLayout header=ui.column();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ui.dp(30),ui.dp(12),ui.dp(10),ui.dp(12));
        frame.addView(header);
        LinearLayout top=line(header);
        long start=run!=null && run.start!=null ? run.start : match.entry.events.get(0).receivedAtMs;
        String at=text.readingTime(start,run==null);
        if(!text.date(start,false).equals(text.date(match.entry.time(),false))) at=InspectorHistoryActivity.date(start,"MM/dd")+" "+at;
        TextView time=label(at,20,ui.ink,false);
        time.setTypeface(ui.numericSerif);
        frame.summary(time);
        layout.flexible(top,time);
        if(run!=null && run.timed()) {
            top.addView(label(InspectorRunDisclosure.duration(ui,run.stop-run.start),14,ui.ink,false));
        }
        top.addView(new View(ui.context),layout.lp(8,1));
        ImageView arrow=ui.icon(R.drawable.pv_down,ui.sub);
        arrow.setRotation(state.expanded ? -180 : 0);
        top.addView(arrow,ui.square(13));
        if(highlight!=null) {
            layout.gap(header,4);
            header.addView(label(name(highlight),14,color(highlight),true));
        }
        List<String> meta=new ArrayList<>();
        if(!phase().isEmpty()) meta.add(phase());
        if(run!=null) { meta.add(relation()); meta.add(count()); }
        layout.gap(header,4);
        header.addView(label(String.join("  ·  ",meta),12,ui.sub,false));
        body=ui.column();
        frame.addView(body);
        body.setPadding(ui.dp(30),0,ui.dp(10),ui.dp(12));
        body.setVisibility(state.expanded ? View.VISIBLE : View.GONE);
        frame.progress(state.expanded ? 1 : 0);
        if(state.expanded) expand();
        InspectorRunExpansion animation=new InspectorRunExpansion(body,arrow,null,Collections.emptyList(),layout.surface);
        header.setSelected(state.expanded);
        tap(header,"journalRun."+index,()->{
            state.expanded=!state.expanded;
            header.setSelected(state.expanded);
            if(state.expanded && body.getChildCount()==0) expand();
            animation.show(state.expanded);
        });
        return frame;
    }
    private void expand() {
        body.removeAllViews(); frame.clearNodes();
        if(run==null) {
            details(body,match.entry.last(),false,false);
            return;
        }
        if(!run.requests.isEmpty()) {
            LinearLayout link=line(body);
            link.setMinimumHeight(ui.dp(44));
            layout.flexible(link,label(s(pv_journal_linked)+"  "+run.requests.size(),14,ui.accent,true));
            link.addView(ui.icon(state.members ? R.drawable.pv_up : R.drawable.pv_down,ui.accent),ui.square(13));
            link.setSelected(state.members);
            tap(link,"journalLinks."+index,()->{ state.members=!state.members; expand(); });
            if(state.members) {
                if(run.timed()) {
                    LinearLayout bounds=line(body);
                    layout.flexible(bounds,label(text.readingTime(run.start,true),12,ui.sub,false));
                    bounds.addView(label(text.readingTime(run.stop,true),12,ui.sub,false));
                }
                body.addView(new InspectorRunDisclosure(layout,text,run,state.lanes,index,id->false,open).members());
                layout.gap(body,10);
            }
            layout.line(body,0);
        }
        int start=state.page*12,end=Math.min(start+12,run.events.size());
        if(start>0) body.addView(label(s(pv_journal_older),12,ui.sub,false));
        for(int i=start;i<end;i++) event(i);
        if(end<run.events.size()) body.addView(label(s(pv_journal_later),12,ui.sub,false));
        if(run.events.size()>12) body.addView(new InspectorPagination(layout,state.page,(run.events.size()+11)/12,
                false,"journalLog."+index,p->{ state.page=p;state.eventID=null;expand(); }));
    }
    private void event(int i) {
        Record e=run.events.get(i);
        boolean active=e.id.equals(state.eventID),failed=InspectorServiceRun.failed(e);
        boolean hit=active || (filtered && match.hits.size()<run.events.size() && match.hits.contains(e));
        LinearLayout item=ui.column();
        item.setSelected(active);
        item.setMinimumHeight(ui.dp(46));
        item.setGravity(Gravity.CENTER_VERTICAL);
        layout.pad(item,0,6); body.addView(item);
        LinearLayout caption=line(item);
        int tone=failed ? ui.bad : hit ? InspectorRequestDistribution.blue(ui) : ui.ink;
        layout.flexible(caption,label(name(e),13,tone,hit || failed));
        TextView stamp=label(clock(e),12,ui.sub,false);
        layout.pad(stamp,5,0);
        caption.addView(stamp);
        caption.addView(ui.icon(active ? R.drawable.pv_up : R.drawable.pv_down,ui.sub),ui.square(11));
        frame.node(stamp,failed || hit ? tone : ui.sub,e==match.emphasis);
        if(run.simultaneous(i)) item.addView(label(s(pv_journal_same),11,ui.sub,false));
        if(active) details(item,e,run.simultaneous(i),false);
        tap(item,"journalStep."+index+"."+i,()->{ state.eventID=active ? null : e.id;expand(); });
    }
    private void details(LinearLayout box,Record e,boolean tie,boolean raw) {
        List<String> values=new ArrayList<>();
        if(!raw && !text.date(e.receivedAtMs,false).equals(text.date(match.entry.time(),false)))
            values.add(text.date(e.receivedAtMs,false));
        values.add(e.outcome);
        String attempt=e.fields.get("attempt"),elapsed=e.fields.get("elapsedMs");
        if(run==null) {
            if(attempt!=null) values.add("attempt "+attempt);
            if(elapsed!=null) values.add("elapsedMs "+elapsed);
        } else {
            if(!raw && attempt!=null) values.add(ui.s(pv_journal_run_label,attempt));
            if(elapsed!=null) values.add(s(pv_run_elapsed)+" "+elapsed+"\u00a0ms");
        }
        if(e.fields.containsKey("diagnosticType")) values.add(s(pv_history_diagnostic_type)+" "+e.fields.get("diagnosticType"));
        if(e.fields.containsKey("diagnosticMessage")) values.add(e.fields.get("diagnosticMessage"));
        String transientText=text.host.history.diagnosticMessage(e.id);
        if(transientText!=null) values.add(transientText+" · "+s(pv_history_memory_only));
        layout.gap(box,4);
        box.addView(label(String.join(" · ",values),12,ui.sub,false));
        if(tie) box.addView(label(s(pv_journal_concurrent),12,ui.sub,false));
    }
    void raw(LinearLayout parent,Record e,boolean tie,Runnable locate) {
        LinearLayout box=ui.column();
        layout.pad(box,0,12);
        LinearLayout caption=line(box);
        layout.flexible(caption,label(name(e),14,InspectorServiceRun.failed(e) ? ui.bad : ui.ink,true));
        caption.addView(label(clock(e),12,ui.sub,false));
        details(box,e,tie,true);
        if(run!=null) {
            layout.gap(box,5);
            LinearLayout link=line(box);
            String captionText=e.fields.containsKey("attempt") ? ui.s(pv_journal_run_label,e.fields.get("attempt")) : s(pv_journal_open);
            if(run.start!=null) {
                String at=text.readingTime(run.start,false);
                if(!text.date(run.start,false).equals(text.date(e.receivedAtMs,false)))
                    at=InspectorHistoryActivity.date(run.start,"MM/dd")+" "+at;
                captionText+="  ·  "+ui.s(pv_journal_start_time,at);
            }
            link.addView(label(captionText,13,ui.accent,true));
            link.addView(new View(ui.context),layout.lp(4,1));
            link.addView(ui.icon(R.drawable.pv_chevron,ui.accent),ui.square(11));
            tap(box,"historyEvent."+e.id,locate);
        } else {
            box.addView(label(s(pv_journal_unassigned),12,ui.sub,false));
            box.setTag("puntivia.historyEvent."+e.id);
        }
        parent.addView(box);
        layout.line(parent,0);
    }
}

package com.sandrox.puntivia.inspector;

import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A request can be much shorter than the service that delivered its results. */
final class InspectorRunDisclosure {
    static final class State {
        int selected,requestPage,eventPage;
        String eventID;
        boolean expanded;
        State(int current) { selected=current;requestPage=Math.max(0,current)/6; }
    }

    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorHistoryText text;
    private final InspectorServiceRun run;
    private final State state;
    private final String index;
    private final int blue;
    private final Predicate<String> canReturn;
    private final Consumer<Record> open;
    private final LinearLayout content;
    private final List<View> tracks=new ArrayList<>();
    private InspectorServiceRail axis;
    private ImageView arrow;
    private TextView disclosure;
    private InspectorRunExpansion expansion;

    InspectorRunDisclosure(InspectorToolLayout layout,InspectorHistoryText text,InspectorServiceRun run,State state,
                           int index,Predicate<String> canReturn,Consumer<Record> open) {
        this.layout=layout;
        this.ui=layout.u;
        this.text=text;
        this.run=run;
        this.state=state;
        this.index=String.valueOf(index);
        this.canReturn=canReturn;
        this.open=open;
        blue=InspectorRequestDistribution.blue(ui);
        content=ui.column();
    }

    private String s(int id) { return ui.s(id); }
    private String clock(long ms,boolean precise) { return text.readingTime(ms,precise); }
    static String duration(InspectorViews ui,long ms) {
        if(ms<60000) return String.format(ui.context.getResources().getConfiguration().getLocales().get(0),"%.3f s",ms/1000d);
        return String.format(Locale.ROOT,"%02d:%02d.%03d",ms/60000,ms/1000%60,ms%1000);
    }
    private String duration(Record r) {
        Long a=InspectorServiceRun.number(r.fields.get("startedAtMs")),b=InspectorServiceRun.number(r.fields.get("endedAtMs"));
        if(a!=null && b!=null && b>=a) return duration(ui,b-a);
        boolean active=!text.interrupted(r) && ("waiting".equals(r.outcome) || "active".equals(r.outcome));
        return s(active ? pv_request_ongoing : pv_run_unscaled);
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout line=ui.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(line);
        return line;
    }
    private TextView value(String label,int size,int color) {
        TextView v=layout.text(label,size,color,false);
        v.setFontFeatureSettings("tnum");
        v.setGravity(Gravity.END);
        return v;
    }
    private void gap(LinearLayout row,int dp) { row.addView(new View(ui.context),layout.lp(dp,1)); }
    private void button(View target,String id,Runnable action) {
        target.setBackground(ui.shape(Color.TRANSPARENT,10,false));
        layout.tap(target,id,action);
    }

    void show(LinearLayout parent,boolean numbered,boolean archivedShared) {
        LinearLayout face=layout.panel(parent);
        layout.readingFace(face);
        LinearLayout header=ui.column();
        face.addView(header);
        layout.pad(header,0,3);
        LinearLayout title=row(header);
        String prefix=numbered ? "#"+run.key.substring(run.key.lastIndexOf(':')+1)+"  " : "";
        String name=archivedShared ? s(pv_archive_shared_run) : run.requests.size()>1 ? ui.s(pv_run_shared,run.requests.size()) : s(pv_run_one);
        layout.flexible(title,layout.text(prefix+name,16,ui.ink,true));
        if(run.requests.size()==1 && run.events.isEmpty()) {
            layout.gap(header,6);
            header.addView(layout.text(s(pv_history_no_events),13,ui.sub,false));
            return;
        }
        disclosure=layout.text("",13,ui.ink,false);
        title.addView(disclosure);
        gap(title,8);
        arrow=ui.icon(R.drawable.pv_down,ui.ink);
        title.addView(arrow,ui.square(13));
        layout.gap(header,6);
        LinearLayout subtitle=row(header),counts=ui.column();
        layout.flexible(subtitle,counts);
        String n=run.events.size()==1 ? s(pv_run_event) : ui.s(pv_run_events,run.events.size());
        counts.addView(layout.text(n,13,ui.sub,false));
        if(run.failures>0) {
            layout.gap(counts,2);
            counts.addView(layout.text(ui.s(pv_run_errors,run.failures),13,ui.bad,false));
        }
        if(run.timed()) {
            TextView length=value(duration(ui,run.stop-run.start),21,ui.ink);
            length.setTypeface(ui.numericSerif);
            subtitle.addView(length);
            layout.gap(header,11);
            LinearLayout bounds=row(header);
            boolean day=!text.date(run.start,false).equals(text.date(run.stop,false));
            layout.flexible(bounds,layout.text((day ? text.date(run.start,false)+"\n" : "")+clock(run.start,true),12,ui.sub,false));
            bounds.addView(value((day ? text.date(run.stop,false)+"\n" : "")+clock(run.stop,true),12,ui.sub));
            layout.gap(header,6);
            axis=new InspectorServiceRail(ui,run,-1,blue);
            axis.fold(state.expanded ? 0 : 1);
            header.addView(axis,layout.lp(-1,22));
        } else {
            layout.gap(header,6);
            header.addView(layout.text(s(pv_run_unknown),13,ui.sub,false));
        }
        layout.gap(header,6);
        LinearLayout current=row(header);
        boolean across=InspectorServiceRun.keys(run.requests.get(run.current)).size()>1;
        layout.flexible(current,layout.text(s(across ? pv_run_multiple : pv_run_current),13,blue,true));
        current.addView(value(duration(run.requests.get(run.current)),13,blue));
        face.addView(content);
        content.setVisibility(state.expanded ? View.VISIBLE : View.GONE);
        expansion=new InspectorRunExpansion(content,arrow,axis,tracks,layout.surface);
        if(state.expanded) populate();
        arrow.setRotation(state.expanded ? -180 : 0);
        update(header);
        button(header,"serviceRun."+index,()->{
            state.expanded=!state.expanded;
            if(state.expanded && content.getChildCount()==0) populate();
            update(header);
            expansion.show(state.expanded);
        });
    }

    private void update(LinearLayout header) {
        disclosure.setText(s(state.expanded ? pv_collapse_short : pv_expand_short));
        if(Build.VERSION.SDK_INT>=30) header.setStateDescription(disclosure.getText());
    }
    LinearLayout members() {
        populate();
        return content;
    }
    private void populate() {
        content.removeAllViews();
        tracks.clear();
        if(run.current<0 || run.requests.size()>1) {
            layout.gap(content,8);
            int from=state.requestPage*6;
            for(int i=from;i<Math.min(from+6,run.requests.size());i++) lane(i);
            if(run.requests.size()>6) {
                content.addView(new InspectorPagination(layout,state.requestPage,(run.requests.size()+5)/6,false,
                        "runRequests."+index,next->{ state.requestPage=next;state.selected=run.current<0 ? -1 : next*6;populate(); }));
            }
            if(state.selected>=0) focus(run.requests.get(state.selected));
        }
        if(run.current<0) return;
        layout.gap(content,14);
        content.addView(layout.text(s(pv_run_process),15,ui.ink,true));
        layout.gap(content,6);
        if(run.events.isEmpty()) {
            content.addView(layout.text(s(pv_history_no_events),13,ui.sub,false));
            return;
        }
        if(run.requests.size()>1) {
            content.addView(layout.text(s(pv_run_notes),12,ui.sub,false));
            layout.gap(content,6);
        }
        int start=state.eventPage*12,end=Math.min(start+12,run.events.size());
        for(int i=start;i<end;i++) event(i,i==start,i==end-1);
        if(run.events.size()>12) {
            layout.gap(content,8);
            content.addView(new InspectorPagination(layout,state.eventPage,(run.events.size()+11)/12,false,
                    "runEvents."+index,page->{ state.eventPage=page;state.eventID=null;populate(); }));
        }
    }

    private void lane(int i) {
        Record r=run.requests.get(i);
        boolean selected=i==state.selected,here=i==run.current;
        int ink=here ? blue : selected ? ui.accent : ui.sub;
        LinearLayout lane=ui.column();
        lane.setMinimumHeight(ui.dp(48));
        lane.setGravity(Gravity.CENTER_VERTICAL);
        layout.pad(lane,0,6);
        content.addView(lane);
        LinearLayout info=row(lane);
        View dot=new View(ui.context);
        android.graphics.drawable.GradientDrawable mark=ui.shape(selected ? ink : Color.TRANSPARENT,4,false);
        mark.setStroke(ui.dp(1),ink);
        dot.setBackground(mark);
        info.addView(dot,ui.square(8));
        gap(info,6);
        String role=s("map".equals(r.fields.get("origin")) ? pv_reading_map : pv_reading_caller);
        info.addView(layout.text(here ? s(pv_run_current) : role,13,ink,true));
        gap(info,6);
        Long at=InspectorServiceRun.number(r.fields.get("startedAtMs"));
        layout.flexible(info,layout.text(at==null ? "" : clock(at,false),12,ink,false));
        info.addView(value(duration(r),12,ink));
        if(run.span(r)!=null) {
            layout.gap(lane,2);
            InspectorServiceRail rail=new InspectorServiceRail(ui,run,i,ink);
            lane.addView(rail,layout.lp(-1,16));
            tracks.add(rail);
        } else if(run.timed() && InspectorServiceRun.keys(r).size()>1) {
            lane.addView(layout.text(s(pv_run_unscaled),12,ink,false));
        }
        lane.setSelected(selected);
        button(lane,"runRequest."+index+"."+i,()->{
            if(state.selected!=i) { state.selected=i;populate(); }
        });
    }
    private String stamp(Record r,String key) {
        Long ms=InspectorServiceRun.number(r.fields.get(key));
        return ms==null ? "—" : clock(ms,true);
    }
    private void focus(Record r) {
        layout.gap(content,6);
        layout.line(content,0);
        layout.gap(content,12);
        LinearLayout pair=row(content);
        layout.flexible(pair,layout.text(text.summary(r),14,ui.ink,true));
        pair.addView(layout.text(text.status(r),13,ui.sub,false));
        layout.gap(content,6);
        content.addView(layout.text(stamp(r,"startedAtMs")+"  →  "+stamp(r,"endedAtMs"),13,ui.ink,false));
        layout.gap(content,6);
        content.addView(layout.text(s(pv_history_callbacks_count)+"  "+r.fields.getOrDefault("callbackCount","—"),13,ui.sub,false));
        if(state.selected!=run.current) {
            LinearLayout link=row(content);
            link.setMinimumHeight(ui.dp(44));
            layout.flexible(link,layout.text(s(canReturn.test(r.id) ? pv_request_return : pv_run_switch),14,ui.accent,true));
            link.addView(ui.icon(R.drawable.pv_chevron,ui.accent),ui.square(13));
            button(link,"runOpen."+index,()->open.accept(r));
        }
    }

    private void event(int i,boolean first,boolean last) {
        Record r=run.events.get(i);
        boolean active=r.id.equals(state.eventID),failed=InspectorServiceRun.failed(r);
        TextView timestamp=value(clock(r.receivedAtMs,true),12,ui.sub);
        LinearLayout item=InspectorLogEntry.event(ui,first,last,failed,timestamp);
        content.addView(item);
        LinearLayout entry=ui.column();
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setMinimumHeight(ui.dp(46));
        layout.pad(entry,0,6);
        item.addView(entry);
        LinearLayout caption=row(entry);
        String name=text.host.fmt.serviceEvent(r.outcome);
        if(run.simultaneous(i)) name+=" · "+s(pv_journal_same);
        if(r.fields.containsKey("nativeCode")) name+=" · "+r.fields.get("nativeCode");
        layout.flexible(caption,layout.text(name,13,failed ? ui.bad : ui.ink,false));
        gap(caption,6);
        caption.addView(timestamp);
        gap(caption,6);
        caption.addView(ui.icon(active ? R.drawable.pv_up : R.drawable.pv_down,ui.sub),ui.square(11));
        if(active) {
            layout.gap(entry,5);
            entry.addView(layout.text(text.date(r.receivedAtMs,false)+"  ·  "+r.outcome,13,ui.sub,false));
            if(run.simultaneous(i)) entry.addView(layout.text(s(pv_journal_concurrent),12,ui.sub,false));
            List<String> detail=new ArrayList<>();
            if(r.fields.containsKey("elapsedMs")) detail.add(s(pv_run_elapsed)+" "+r.fields.get("elapsedMs")+" ms");
            if(r.fields.containsKey("diagnosticType")) detail.add(s(pv_history_diagnostic_type)+" "+r.fields.get("diagnosticType"));
            String message=text.host.history.diagnosticMessage(r.id);
            if(message!=null) detail.add(message+" · "+s(pv_history_memory_only));
            if(r.fields.containsKey("diagnosticMessage")) detail.add(r.fields.get("diagnosticMessage"));
            if(!detail.isEmpty()) {
                layout.gap(entry,5);
                entry.addView(layout.text(String.join(" · ",detail),13,ui.sub,false));
            }
        }
        button(entry,"runEvent."+index+"."+i,()->{state.eventID=active ? null : r.id;populate();});
    }
}

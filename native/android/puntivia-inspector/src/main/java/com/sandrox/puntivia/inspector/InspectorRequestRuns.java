package com.sandrox.puntivia.inspector;

import android.widget.LinearLayout;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Service membership is independent of the report filter. Keep the drill-down on its original reading boundary. */
final class InspectorRequestRuns {
    static final class State {
        List<InspectorServiceRun> runs;
        final Map<String,InspectorRunDisclosure.State> disclosures=new HashMap<>();
        int page;
    }
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final InspectorHistoryPage.Visit visit;
    private final State state;
    private final LinearLayout slot;

    InspectorRequestRuns(InspectorTools tools,InspectorToolLayout layout,InspectorHistoryText text,InspectorHistoryPage.Visit visit) {
        this.tools=tools;
        this.layout=layout;
        this.text=text;
        this.visit=visit;
        state=visit.runs;
        slot=layout.u.column();
    }
    void show() {
        layout.page.addView(slot);
        if(state.runs==null) load();
        else render(state.page);
    }
    private void load() {
        slot.removeAllViews();
        slot.addView(layout.text(layout.u.s(pv_history_loading),13,layout.u.sub,false));
        text.host.history.runs(visit.record,visit.link.open,(runs,error)->{
            if(slot.getParent()!=layout.page || !text.host.runtime.hasConsent()) return;
            slot.removeAllViews();
            if(error!=null) {
                layout.row(slot,"historyRunsRetry",layout.u.s(pv_history_refresh),
                        layout.u.s(pv_history_storage_failed)+" · "+InspectorHistory.describe(error),R.drawable.pv_refresh,this::load);
                return;
            }
            state.runs=runs;
            render(0);
        });
    }
    private void render(int page) {
        state.page=page;
        slot.removeAllViews();
        if(state.runs.isEmpty()) {
            slot.addView(layout.text(layout.u.s(pv_run_absent),14,layout.u.sub,false));
            return;
        }
        for(int i=page*6;i<Math.min(page*6+6,state.runs.size());i++) {
            if(i>page*6) layout.gap(slot,12);
            InspectorServiceRun run=state.runs.get(i);
            InspectorRunDisclosure.State entry=state.disclosures.computeIfAbsent(run.key,k->new InspectorRunDisclosure.State(run.current));
            new InspectorRunDisclosure(layout,text,run,entry,i,tools::hasHistoryParent,this::open)
                    .show(slot,state.runs.size()>1);
        }
        if(state.runs.size()>6) {
            layout.gap(slot,12);
            slot.addView(new InspectorPagination(layout,page,(state.runs.size()+5)/6,false,"serviceRuns",this::render));
        }
    }
    private void open(Record peer) {
        InspectorRequestEvidence.Link scope=visit.evidence==null ? visit.link : visit.evidence.get(0).link;
        tools.openHistory(peer,new InspectorRequestEvidence.Link(scope.filter,scope.open,null));
    }
}

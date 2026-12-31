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
    void attach() { layout.page.addView(slot); }

    void show(List<InspectorServiceRun> runs) {
        state.runs=runs;
        render(state.page);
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
                    .show(slot,state.runs.size()>1,visit.saved!=null && visit.saved.shared.contains(run.key));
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

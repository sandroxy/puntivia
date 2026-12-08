package com.sandrox.puntivia.inspector;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorFenceRunTest {
    private InspectorFenceProjection.Event event(String region,String kind,long time){return new InspectorFenceProjection.Event("walk",region,kind,time);}
    @Test public void oneRunPerRegionKeepsReentriesAndIndependentDurations(){
        InspectorFenceProjection model=new InspectorFenceProjection();
        List<InspectorFenceProjection.Event> events=Arrays.asList(event(null,"start",100),event("A","requested",100),event("B","requested",100),
            event("A","registered",200),event("B","registered",300),event("A","enter",400),event("A","exit",500),event("A","enter",600),
            event("B","initialInside",700),event(null,"stop",1000));
        for(InspectorFenceProjection.Event e:events)model.consume(e);
        List<InspectorFenceRun> runs=model.runs.records();assertEquals(2,runs.size());
        assertEquals(Long.valueOf(800),runs.get(0).duration());assertEquals(Long.valueOf(700),runs.get(1).duration());
        assertEquals("stopped",runs.get(0).status);assertEquals("stopped",runs.get(1).status);
        List<String> kinds=new ArrayList<>();for(String id:runs.get(0).events)kinds.add(model.events.get(id).kind);
        assertEquals(Arrays.asList("requested","registered","enter","exit","enter","stop"),kinds);
        List<Long> visits=new ArrayList<>();for(InspectorFenceProjection.Record visit:model.records)if("A".equals(visit.region)&&visit.observationDuration()!=null)visits.add(visit.observationDuration());
        assertEquals(Arrays.asList(100L,400L),visits);assertEquals(events.size(),model.events.size());assertTrue(model.restorationEvents().isEmpty());
    }
    @Test public void oldEventsAndPruningNeverInventRegistration(){
        InspectorFenceProjection model=new InspectorFenceProjection();
        for(InspectorFenceProjection.Event e:Arrays.asList(event(null,"start",100),event("A","registered",200),event("A","initialOutside",300),event(null,"stop",900)))model.consume(e);
        assertEquals(1,model.runs.records().size());assertEquals(Long.valueOf(700),model.runs.records().get(0).duration());assertEquals(4,model.runs.records().get(0).events.size());
        InspectorFenceProjection pruned=new InspectorFenceProjection();pruned.historyStartsMidSession=true;
        pruned.consume(event("A","initialOutside",300));pruned.consume(event(null,"stop",900));
        assertNull(pruned.runs.records().get(0).started);assertNull(pruned.runs.records().get(0).duration());
    }
    @Test public void failedRegistrationAndOutsideRestorationRemainAccessible(){
        InspectorFenceProjection model=new InspectorFenceProjection();
        for(InspectorFenceProjection.Event e:Arrays.asList(event(null,"start",100),event("A","requested",100),event(null,"failed",200)))model.consume(e);
        assertEquals(1,model.runs.records().size());assertEquals("A",model.runs.records().get(0).region);assertEquals("failed",model.runs.records().get(0).status);
        assertNull(model.runs.records().get(0).started);assertTrue(model.restorationEvents().isEmpty());
        InspectorFenceProjection outside=new InspectorFenceProjection();outside.consume(event("A","registered",100));outside.consume(event("A","initialOutside",200));
        List<InspectorFenceProjection.Event> restored=outside.restorationEvents();assertEquals(1,restored.size());outside.consume(restored.get(0));
        assertEquals("processEnded",outside.runs.records().get(0).reason);assertNull(outside.runs.records().get(0).finished);assertNull(outside.runs.records().get(0).duration());
    }
    @Test public void unassociatedErrorsAndClockRollbackRemainTruthful(){
        InspectorFenceProjection model=new InspectorFenceProjection();model.consume(event(null,"start",100));model.consume(event(null,"failed",200));
        assertEquals(1,model.runs.records().size());assertNull(model.runs.records().get(0).region);
        InspectorFenceProjection rollback=new InspectorFenceProjection();rollback.consume(event("A","registered",500));rollback.consume(event(null,"stop",400));
        assertNull(rollback.runs.records().get(0).duration());List<Long> times=new ArrayList<>();
        for(String id:rollback.runs.records().get(0).events)times.add(rollback.events.get(id).received);assertEquals(Arrays.asList(500L,400L),times);
    }
}

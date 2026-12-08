package com.sandrox.puntivia.inspector;

import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorFenceProjectionTest {
    private InspectorFenceProjection.Event event(String region,String kind,long time) {
        return new InspectorFenceProjection.Event("walk",region,kind,time);
    }
    @Test public void overlappingVisitsAndDwellRemainIndependent() {
        InspectorFenceProjection model=new InspectorFenceProjection();
        model.consume(event("A","enter",1000));model.consume(event("B","enter",2000));
        model.consume(event("A","stay",3000));model.consume(event("A","exit",4000));model.consume(event("B","exit",6000));
        assertEquals(2,model.records.size());assertEquals(Long.valueOf(3000),model.records.get(0).duration());
        assertEquals(Long.valueOf(4000),model.records.get(1).duration());assertEquals(3,model.records.get(0).events.size());assertEquals(5,model.events.size());
    }
    @Test public void initialStateAndMissingArrivalNeverInventDuration() {
        InspectorFenceProjection model=new InspectorFenceProjection();
        model.consume(event("A","initialInside",1000));model.consume(event("A","exit",5000));model.consume(event("B","exit",6000));
        assertNull(model.records.get(0).duration());assertFalse(model.records.get(0).arrivalKnown);assertNull(model.records.get(1).duration());
        model.consume(event("A","enter",7000));model.consume(event("A","exit",9000));assertEquals(Long.valueOf(2000),model.records.get(2).duration());
    }
    @Test public void repeatedCallbacksAndRapidReturnsStayObservable() {
        InspectorFenceProjection model=new InspectorFenceProjection();InspectorFenceProjection.Event first=event("A","enter",1000);
        model.consume(first);model.consume(first);model.consume(event("A","enter",1100));model.consume(event("A","exit",1200));
        model.consume(event("A","exit",1300));model.consume(event("A","enter",1400));model.consume(event("A","exit",1500));
        assertEquals(6,model.events.size());assertEquals(2,model.records.size());assertEquals(Long.valueOf(200),model.records.get(0).duration());
        assertEquals(4,model.records.get(0).events.size());assertEquals(3,model.transitions("walk","A",2000));
    }
    @Test public void truncatedHistoryDoesNotTurnRepeatedEntryIntoKnownArrival() {
        InspectorFenceProjection model=new InspectorFenceProjection();model.historyStartsMidSession=true;
        model.consume(event("A","enter",1000));model.consume(event("A","exit",2000));assertNull(model.records.get(0).duration());
        model.consume(event("A","enter",3000));model.consume(event("A","exit",4000));assertEquals(Long.valueOf(1000),model.records.get(1).duration());
        model.consume(event(null,"start",5000));model.consume(event("B","enter",6000));model.consume(event("B","exit",7000));assertEquals(Long.valueOf(1000),model.records.get(3).duration());
    }
    @Test public void interruptionRestorationAndClockRollbackAreNotExits() {
        InspectorFenceProjection model=new InspectorFenceProjection();model.consume(event("A","enter",5000));model.consume(event("B","enter",6000));model.consume(event("A","failed",7000));
        assertEquals("interrupted",model.records.get(0).status);assertNull(model.records.get(0).ended);
        assertEquals(1,model.restorationEvents().size());InspectorFenceProjection.Event restored=model.restorationEvents().get(0);assertEquals(6000,restored.received);
        model.consume(restored);assertTrue(model.restorationEvents().isEmpty());assertEquals("interrupted",model.records.get(1).status);
        model.consume(event("C","enter",9000));model.consume(event("C","exit",8000));assertNull(model.records.get(model.records.size()-1).duration());
    }
}

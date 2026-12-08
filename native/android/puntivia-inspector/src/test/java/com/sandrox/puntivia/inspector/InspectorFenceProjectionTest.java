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
        assertEquals(Long.valueOf(4000),model.records.get(0).observationDuration());assertNull(model.records.get(1).observationDuration());
        model.consume(event("A","enter",7000));model.consume(event("A","exit",9000));assertEquals(Long.valueOf(2000),model.records.get(2).duration());
    }
    @Test public void stoppingInsideCompletesObservationWithoutInventingDeparture() {
        InspectorFenceProjection model=new InspectorFenceProjection();
        model.consume(event("A","initialInside",1000));model.consume(event("B","enter",2000));
        InspectorFenceProjection.Event stop=event(null,"stop",5000);stop.evidence.put("reason","manualStop");model.consume(stop);
        for(int i=0;i<2;i++){
            InspectorFenceProjection.Record r=model.records.get(i);assertEquals("stopped",r.status);assertNull(r.ended);assertNull(r.duration());
            assertEquals(Long.valueOf(i==0?4000:3000),r.observationDuration());assertEquals("manualStop",r.endReason);
            assertEquals(r.observationDuration(),new InspectorFenceProjection.Record(r).observationDuration());
        }
        assertFalse(model.records.get(0).arrivalKnown);assertTrue(model.records.get(1).arrivalKnown);
        assertTrue(model.restorationEvents().isEmpty());assertEquals(3,model.events.size());
        InspectorFenceProjection replay=new InspectorFenceProjection();replay.consume(event("A","initialInside",1000));replay.consume(event(null,"stop",5000));
        assertEquals("stopped",replay.records.get(0).status);assertNull(replay.records.get(0).endReason);
    }
    @Test public void hostAndConsentInterruptionsKeepTheirCauseAndDoNotCompleteObservation() {
        for(String reason:new String[]{"hostClosed","consentWithdrawn"}){
            InspectorFenceProjection model=new InspectorFenceProjection();model.consume(event("A","initialInside",1000));
            InspectorFenceProjection.Event end=event(null,"interrupted",5000);end.evidence.put("reason",reason);model.consume(end);
            assertEquals("interrupted",model.records.get(0).status);assertEquals(reason,model.records.get(0).endReason);
            assertNull(model.records.get(0).observationDuration());assertNull(model.records.get(0).ended);assertTrue(model.restorationEvents().isEmpty());
        }
        InspectorFenceProjection rollback=new InspectorFenceProjection();rollback.consume(event("A","enter",5000));rollback.consume(event(null,"stop",4000));
        assertNull(rollback.records.get(0).observationDuration());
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

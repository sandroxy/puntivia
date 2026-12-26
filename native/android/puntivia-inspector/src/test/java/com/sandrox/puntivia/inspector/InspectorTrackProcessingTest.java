package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.LocationProblem;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.*;

public final class InspectorTrackProcessingTest {
    private InspectorTrack read(String... points) {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(points.length);
        for (int i=0;i<points.length;i++) {
            String[] data = points[i].split(" ");
            Map<String,String> f = new HashMap<>();
            f.put("session","watch"); f.put("attempt","1"); f.put("sequence",String.valueOf(i+1));
            String outcome = data[0].equals("old") ? "sampleTimeRepeated" :
                    data[0].equals("gap") ? "providerUnavailable" : "fixAccepted";
            if (data.length>1) {
                f.put("coordinateSystem","wgs84"); f.put("latitude","0"); f.put("longitude",data[0]);
                if (!data[1].equals("-")) f.put("sampledAtMs",data[1]);
                if (data.length>2) f.put("accuracyMeters",data[2]);
            }
            reader.accept(new InspectorHistoryDatabase.Record("r"+i,10000+i*550L,outcome,
                    f,Collections.emptyMap(),Collections.emptyMap()));
        }
        return reader.finish();
    }

    @Test public void limitsHaveUnitsAndMissingIsNotZero() {
        for (String s : new String[]{"-1","1e2","NaN","1.2.3","Infinity","."})
            for (Rule rule : Rule.values()) assertFalse(rule.accepts(s));
        assertFalse(Rule.GAP.accepts("0.0001"));
        assertFalse(Rule.GAP.accepts("0"));
        assertFalse(Rule.GAP.accepts("9223372036854775.808"));
        assertTrue(Rule.ACCURACY.accepts("0"));
        assertFalse(Rule.SPEED.accepts("0"));
        assertEquals(Long.valueOf(1),new Rules(" .001 ","","").policy().maxGapMs);
        assertEquals(Long.valueOf(12345),new Rules("12.345","0","1").policy().maxGapMs);
        assertEquals(0,new Rules("","","").count());
    }

    @Test public void onlyTheFollowingFixCanConfirmAShortcut() {
        InspectorTrack track=read("0 0","old",".002 1000",".00002 2000",".00003 3000");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("2","","5"));
        assertEquals(Collections.singletonList(1),result.changes);
        assertEquals(Effect.SPIKE,result.effects[1]);
        assertEquals(3,track.stops.get(1).report);
        assertArrayEquals(new int[]{-1,-1,0,2},result.from);
        assertEquals(3000,result.durationMs.longValue());
        assertEquals(3.34,result.meters,.02);
        assertEquals(1,result.sections);
        assertEquals(3,result.retained);
        assertEquals(0,result.singles);
        assertTrue(track.distanceMeters>400);
        assertEquals(1,result.nearest(.34));
        assertEquals(1,result.nextChange(1));
        InspectorTrackProcessing reset=new InspectorTrackProcessing(track);
        assertTrue(reset.changes.isEmpty());
        assertEquals(track.distanceMeters,reset.meters);
        assertEquals(4,reset.retained);
        assertEquals(4,track.measured);
        assertEquals(5,track.retained);
    }

    @Test public void noBridgeWhenOuterGapIsTooLongOrSuccessorIsMissing() {
        InspectorTrack track=read("0 0",".002 1000",".00002 2000","gap","0 2000",".002 3000");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("1","","5"));
        assertEquals(Arrays.asList(1,2,4),result.changes);
        assertEquals(Effect.SPEED_BREAK,result.effects[1]);
        assertEquals(Effect.SPEED_BREAK,result.effects[4]);
        assertEquals(5,result.singles);
        assertNull(result.meters);
        assertNull(result.durationMs);
        InspectorTrackProcessing withoutGap=new InspectorTrackProcessing(track,new Rules("","","5"));
        assertArrayEquals(new int[]{-1,-1,0,-1,-1},withoutGap.from);
        assertEquals(Effect.SPEED_BREAK,withoutGap.effects[4]);
        assertEquals(2000,withoutGap.durationMs.longValue());
    }

    @Test public void receiptOnlyAllowsAccuracyAndPreservesUnassessedEdges() {
        InspectorTrack track=read("0 - 0","0 - 0","0 -","0 - 4");
        assertThrows(LocationProblem.class,()->new InspectorTrackProcessing(track,new Rules("1","","")));
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("","0",""));
        assertEquals(Effect.ACCURACY_UNKNOWN,result.effects[2]);
        assertEquals(Effect.POOR_ACCURACY,result.effects[3]);
        assertEquals(2,result.retained);
        assertEquals(0,result.meters,0);
        assertEquals(550,result.durationMs.longValue());
        assertEquals(0,result.timedEdges);
    }

    @Test public void mixedClocksPreserveOrderWithoutBorrowingReceiptIntervals() {
        InspectorTrack track=read("0 1000",".01 -",".02 2000",".02 4001",".02 5001");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("1","","1"));
        assertEquals(2,result.timedEdges);
        assertEquals(Effect.GAP,result.effects[3]);
        assertTrue(result.unchecked(1));
        assertTrue(result.unchecked(2));
        assertArrayEquals(new int[]{-1,0,1,-1,3},result.from);
        assertEquals(2,result.sections);
        assertEquals(1650,result.durationMs.longValue());
    }

    @Test public void coincidentObservationsAndOriginalCutsRemainAddressable() {
        InspectorTrack track=read("0 0 0","0 0 2","0 1000 0","gap","0 1000 0","0 2000 0");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("1","0","1"));
        assertEquals(5,track.measured);
        assertEquals(2,result.timedEdges);
        assertEquals(2,result.singles);
        assertEquals(1,result.sections);
        assertEquals(0,result.meters,0);
        assertArrayEquals(new int[]{-1,-1,-1,-1,3},result.from);
        assertEquals(4,result.retained);
        assertEquals(2,new InspectorTrackProcessing(track).sections);
    }

    @Test public void excludedSuccessorCannotBeEvidenceForAShortcut() {
        InspectorTrack track=read("0 0 5","old",".002 1000 5",".00001 2000 55",".00002 3000 5",".00003 4000 5");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("","5","4"));
        assertArrayEquals(new Effect[]{Effect.KEPT,Effect.SPEED_BREAK,Effect.POOR_ACCURACY,Effect.KEPT,Effect.KEPT},result.effects);
        assertArrayEquals(new int[]{-1,-1,-1,-1,3},result.from);
        assertEquals(1,result.scope(1).first);
        assertEquals(3,result.scope(1).last);
        assertEquals(4,result.scope(2).first);
        assertEquals(4,result.scope(2).last);
        assertEquals(1,result.nextChange(2));
        assertEquals(1000,result.durationMs.longValue());
        assertEquals(2,result.singles);
        InspectorTrackProcessing filtered=new InspectorTrackProcessing(track,new Rules("","0",""));
        assertEquals(0,filtered.retained);
        assertEquals(0,filtered.sections);
        assertNull(filtered.durationMs);
        assertNull(filtered.meters);
        assertEquals(5,new InspectorTrackProcessing(track).retained);
    }

    @Test public void spikeEvidenceIncludesUnusedReportsAndTheReturn() {
        InspectorTrack track=read("0 1000","old",".002 2000","old",".00002 3000");
        InspectorTrackProcessing result=new InspectorTrackProcessing(track,new Rules("","","3"));
        for (int i : new int[]{1,2}) {
            assertEquals(1,result.scope(i).first);
            assertEquals(5,result.scope(i).last);
        }
        assertEquals(0,result.nearest(-1));
        assertEquals(2,result.nearest(2));
        assertThrows(LocationProblem.class,()->new InspectorTrackProcessing(read("0 1000")));
    }
}

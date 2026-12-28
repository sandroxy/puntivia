package com.sandrox.puntivia.inspector;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorRecordingTest {
    private final InspectorRecording.Capture data = new InspectorRecording.Capture();
    private final InspectorTrack.Reader review = new InspectorTrack.Reader(10000);

    private void append(int index, String outcome, double longitude, Long sampled, String floor) {
        Map<String,String> fields = new HashMap<>();
        fields.put("session","session"); fields.put("attempt","3");
        fields.put("sequence",Integer.toString(index));
        fields.put("latitude","31"); fields.put("longitude",Double.toString(longitude));
        fields.put("coordinateSystem","wgs84");
        if (floor != null) fields.put("floor",floor);
        if (sampled != null) fields.put("sampledAtMs",sampled.toString());
        InspectorHistoryDatabase.Record row = new InspectorHistoryDatabase.Record(
                "id"+index,1000L*index,outcome,fields,Collections.emptyMap(),Collections.emptyMap());
        data.append(row,false);
        review.accept(row);
    }

    @Test public void shortcutTracksOnlyUnfinishedWorkAndRemainsAccessibleOnFailure() {
        InspectorRecording owner = new InspectorRecording();
        owner.capture = data;
        assertFalse(owner.hasTask());
        data.begin(0,500,1000L);
        owner.state = InspectorRecording.State.RUNNING;
        assertTrue(owner.hasTask());
        assertEquals(R.string.pv_recording_return_waiting,InspectorRecordingReturn.label(owner,500));
        append(1,"fixAccepted",120,900L,null);
        assertEquals(R.string.pv_recording_return_active,InspectorRecordingReturn.label(owner,1899));
        assertEquals(R.string.pv_recording_return_stale,InspectorRecordingReturn.label(owner,1900));
        owner.state = InspectorRecording.State.BACKGROUND;
        assertEquals(R.string.pv_recording_return_paused,InspectorRecordingReturn.label(owner,2000));
        owner.state = InspectorRecording.State.FAILED;
        assertTrue(owner.hasTask());
        assertEquals(R.string.pv_recording_return_failed,InspectorRecordingReturn.label(owner,2000));
        owner.state = InspectorRecording.State.FULL;
        owner.saving = true;
        assertTrue(owner.hasTask());
        assertEquals(R.string.pv_recording_return_saving,InspectorRecordingReturn.label(owner,2000));
        owner.saving = false;
        owner.storageError = new java.io.IOException();
        assertTrue(owner.hasTask());
        assertEquals(R.string.pv_recording_return_unsaved,InspectorRecordingReturn.label(owner,2000));
        owner.storageError = null;
        assertFalse(owner.hasTask());
        owner.state = InspectorRecording.State.INTERRUPTED;
        assertFalse(owner.hasTask());
    }

    @Test public void repeatedTimestampIsNotAnInterval() {
        data.begin(100,500,null);
        append(1,"fixAccepted",120,500L,null);
        append(2,"fixAccepted",120,500L,null);
        assertEquals(0,data.sections());
        assertNull(data.distance());
        append(3,"fixAccepted",120,600L,null);
        assertEquals(1,data.sections());
        assertEquals(0,data.distance(),0);
    }

    @Test public void reportsAndWatchSpansHaveDifferentBoundaries() {
        data.begin(100,500,1000L);
        append(1,"fixAccepted",120,500L,null);
        assertNull(data.distance());
        assertTrue(data.fresh(1499));
        assertFalse(data.fresh(1500));
        append(2,"sampleOutOfOrder",125,100L,null);
        append(3,"fixAccepted",120,2500L,null);
        assertEquals(0,data.distance(),0);
        append(4,"providerUnavailable",0,null,null);
        append(5,"fixAccepted",120.01,4500L,null);
        assertEquals(InspectorTrack.Link.GAP,data.path.get(2).link);
        assertEquals(0,data.distance(),0);
        data.pause(5600,5500);
        data.begin(6000,5900,null);
        review.startSection();
        assertNull(data.latest);
        assertArrayEquals(new long[]{5500,5900},data.pauses.get(0));
        append(6,"fixAccepted",121,5600L,null);
        append(7,"fixAccepted",121.0001,6800L,null);
        data.pause(7600,7500);
        assertEquals(7100,data.accumulated);
        assertEquals(InspectorTrack.Link.SEPARATE,data.path.get(3).link);
        assertEquals(7,data.reports.size());
        assertEquals(1,data.discarded);
        assertEquals(1,data.errors);
        assertEquals(5,data.path.size());
        assertEquals(review.finish().sections,data.sections());
        assertEquals(review.finish().distanceMeters,data.distance(),1e-6);
        assertTrue(data.distance()>9 && data.distance()<10);
    }

    @Test public void missingFloorAndLateClockChangeMatchReviewOnEveryPrefix() {
        data.begin(0,0,null);
        Long[] times = {100L,200L,300L,300L,100L,600L,null,580L,900L};
        String[] floors = {"1",null,"1","1","1","1","1","1","2"};
        for (int i=0;i<times.length;i++) {
            append(i+1,"fixAccepted",120+0.001*i,times[i],floors[i]);
            assertEquals(review.finish().distanceMeters,data.distance());
            if (i==1) assertNull(data.distance());
            if (i==2) assertTrue(data.distance()>180);
        }
        assertEquals(InspectorTrack.Link.SEPARATE,data.path.get(7).link);
        assertEquals(InspectorTrack.Link.SEPARATE,data.path.get(8).link);
    }

    @Test public void longRecordingPreservesSwitchbacksAndRealDrift() {
        data.begin(0,0,null);
        for (int i=1;i<=10000;i++) {
            double longitude = 120 + Math.sin(i/80.0)*0.003 + (i%400==0 ? 0.002 : 0);
            append(i,i%11==0 ? "networkCacheReplay" : "fixAccepted",longitude,1000L*i,null);
        }
        assertEquals(10000,data.reports.size());
        assertEquals(909,data.discarded);
        assertEquals(review.finish().distanceMeters,data.distance(),1e-6);
    }
}

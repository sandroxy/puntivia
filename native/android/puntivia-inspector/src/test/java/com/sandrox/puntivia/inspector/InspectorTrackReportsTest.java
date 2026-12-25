package com.sandrox.puntivia.inspector;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static com.sandrox.puntivia.inspector.InspectorTrackReports.*;
import static org.junit.Assert.*;

public final class InspectorTrackReportsTest {
    private final InspectorTrack.Reader reader = new InspectorTrack.Reader(10000);
    private void append(int n,String outcome,String attempt,String source,String sampled,long received) {
        Map<String,String> fields = new HashMap<>();
        fields.put("session","watch");
        fields.put("attempt",attempt);
        fields.put("sequence",Integer.toString(n+80));
        fields.put("latitude","0");
        fields.put("longitude","0");
        fields.put("coordinateSystem","wgs84");
        fields.put("source",source);
        fields.put("accuracyMeters","0");
        if (sampled!=null) fields.put("sampledAtMs",sampled);
        else fields.put("provider.networkTime","2026-01-01 10:00:00");
        reader.accept(new InspectorHistoryDatabase.Record("row"+n,received,outcome,
                fields,Collections.emptyMap(),Collections.emptyMap()));
    }

    @Test public void playablePointsAndAdoptionAreIndependent() {
        append(1,"fixAccepted","1","NETWORK",null,1);
        append(2,"fixAccepted","2","NETWORK",null,2);
        append(3,"sampleTimeRepeated","2","NETWORK","0",3);
        append(4,"fixAccepted","2","WIFI","5",4);
        append(5,"providerUnavailable","2","WIFI",null,5);
        InspectorTrack track = reader.finish();
        InspectorTrackReports reports = track.reports;
        assertEquals(5,track.retained);
        assertEquals(2,track.measured);
        assertEquals(2,track.stops.get(0).report);
        assertEquals(4,track.stops.get(1).report);
        assertEquals(-1,reports.stop(1));
        assertEquals(0,reports.stop(2));
        assertEquals(-1,reports.stop(3));
        assertEquals(1,reports.stop(4));
        assertEquals("row3",reports.at(3).id);
        assertEquals(3,reports.counts(reports.all).accepted);
        assertEquals(1,reports.counts(reports.all).discarded);
        assertEquals(1,reports.counts(reports.all).failed);
        Interval pair = new Interval(reports.at(2),reports.at(4));
        assertNull(pair.sampled);
        assertEquals(2,pair.received);
        assertEquals("2026-01-01 10:00:00",reports.at(2).networkTime);
        assertEquals(Long.valueOf(0),reports.at(3).sampled);
        assertEquals(Double.valueOf(0),reports.at(3).accuracy);
    }

    @Test public void zeroMissingAndReversedClocksSurviveWithoutPlayback() {
        append(1,"fixAccepted","1","SYSTEM","300",400);
        append(2,"sampleOutOfOrder","1","SYSTEM","200",400);
        append(3,"sampleTimeRepeated","1","SYSTEM","200",390);
        append(4,"networkCacheReplay","1","SYSTEM","invalid",401);
        InspectorTrack track = reader.finish();
        assertNull(track.playback);
        InspectorTrackReports reports = track.reports;
        assertEquals(4,reports.all.count());
        Interval a = new Interval(reports.at(1),reports.at(2));
        Interval b = new Interval(reports.at(2),reports.at(3));
        assertEquals(Long.valueOf(-100),a.sampled);
        assertEquals(0,a.received);
        assertEquals(Long.valueOf(0),b.sampled);
        assertEquals(-10,b.received);
        assertNull(reports.at(4).sampled);
        assertEquals("−0.010 s",InspectorReportSheet.interval(b.received));
    }

    @Test public void dateLabelsIncludeTheSampleAndTheUnzonedNetworkDate() {
        append(1,"fixAccepted","1","NETWORK","0",100);
        append(2,"sampleOutOfOrder","1","NETWORK","100",86400000);
        append(3,"fixAccepted","1","NETWORK",null,86400001);
        InspectorTrackReports r = reader.finish().reports;
        java.util.function.LongFunction<String> day = ms -> ms<86400000 ? "2026-01-01" : "2026-01-02";
        assertFalse(r.spansDays(new Span(1,1),day));
        assertTrue(r.spansDays(new Span(1,2),day));
        assertTrue(r.spansDays(new Span(2,2),day));
        assertTrue(r.spansDays(new Span(3,3),day));
        assertNull(r.at(3).sampled);
    }

    @Test public void runsRespectPageAttemptSourceAndOutcomeBoundaries() {
        for (int n=1;n<=10000;n++)
            append(n,n==10 ? "networkCacheReplay" : "sampleOutOfOrder",n<4 ? "1" : "2",n<7 ? "WIFI" : "NETWORK",null,n);
        InspectorTrackReports reports = reader.finish().reports;
        List<Span> rows = reports.all.page(0).rows(reports);
        assertEquals(5,rows.size());
        assertEquals(3,rows.get(0).count());
        assertEquals(6,rows.get(1).last);
        assertEquals(9,rows.get(2).last);
        assertEquals(1,rows.get(3).count());
        assertEquals(PAGE_SIZE,rows.get(4).last);
        int cursor = 1;
        for (int p=0;cursor<=10000;p++) {
            Span page = reports.all.page(p);
            assertEquals(cursor,page.first);
            assertTrue(page.count()<=PAGE_SIZE);
            for (Span span : page.rows(reports)) {
                assertEquals(cursor,span.first);
                cursor = span.last+1;
            }
        }
        assertEquals(10001,cursor);
        assertEquals(10000,reports.counts(reports.all).discarded);
    }
}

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

    @Test public void markedMetricsUseTheVisibleReadingAndRejectAReplacedReport() {
        for(int i=1;i<=46;i++) append(i,i>=24 && i<=26 ? "networkCacheReplay" : "fixAccepted",
                "1",i<27 ? "WIFI" : "NETWORK",""+i*1000,i*1000L);
        InspectorTrack track=reader.finish();
        var focus=new InspectorTrackProfile.Focus(track);
        focus.compare(InspectorTrackProfile.Filter.CHANGED,23);
        for(var metric:InspectorTrackProfile.Metric.values()) {
            focus.metric=metric;
            for(boolean alternate:new boolean[]{false,true}) {
                focus.clock=alternate ? InspectorTrackIntervals.Clock.SAMPLED : InspectorTrackIntervals.Clock.RECEIVED;
                focus.speed=alternate ? InspectorTrackSpeeds.Mode.BETWEEN : InspectorTrackSpeeds.Mode.REPORTED;
                focus.isolated=metric==InspectorTrackProfile.Metric.SOURCES && alternate;
                var mark=InspectorReviewMark.analysis(focus);
                assertNotNull(mark);
                assertEquals(focus.singlePoint() ? 27 : 23,mark.first);
                assertEquals(27,mark.last);
                var restored=mark.resolve(track).focus;
                assertEquals(metric,restored.metric);
                assertEquals(23,restored.point());
                assertTrue(mark.matches(InspectorReviewMark.analysis(restored)));
                assertNull(new InspectorReviewMark(mark.id,mark.reading,mark.first,mark.last,
                        "changed",mark.endID,-1,"").resolve(track));
            }
        }
    }

    @Test public void intervalClocksUseTheSamePlayableEndpointsAcrossDiscardedReports() {
        append(1,"fixAccepted","1","NETWORK","1000",1100);
        append(2,"sampleTimeRepeated","1","NETWORK","1000",1900);
        append(3,"fixAccepted","1","NETWORK","3000",3042);
        append(4,"fixAccepted","1","WIFI",null,4100);
        append(5,"fixAccepted","1","WIFI","5000",5299);
        append(6,"providerUnavailable","1","WIFI",null,7900);
        append(7,"fixAccepted","1","WIFI","9000",9100);
        append(8,"fixAccepted","1","WIFI","10001",10100);
        InspectorTrack track = reader.finish();
        InspectorTrackIntervals data = track.profile.intervals;
        assertTrue(track.receiptTimeline);
        assertArrayEquals(new Long[]{2000L,null,null,1001L},data.sampled.values);
        assertArrayEquals(new Long[]{1942L,1058L,1199L,1000L},data.received.values);
        assertEquals(Long.valueOf(1501),data.sampled.medianMs);
        assertEquals(Long.valueOf(1129),data.received.medianMs);
        assertEquals(2,data.sampled.count);
        assertEquals(2000,data.ceilingMs);
        InspectorTrackProfile.Focus focus = new InspectorTrackProfile.Focus(track);
        focus.compare(InspectorTrackProfile.Filter.CHANGED,0);
        assertEquals(2,focus.pair().end);
        focus.metric = InspectorTrackProfile.Metric.INTERVALS;
        assertEquals(1,focus.selection());
        assertEquals(InspectorTrackIntervals.Clock.RECEIVED,focus.clock);
        focus.clock = InspectorTrackIntervals.Clock.SAMPLED;
        assertEquals(2,focus.displayedPair().end);
        focus.select(data.sampled.longest);
        assertEquals(InspectorTrackProfile.Filter.ALL,focus.filter());
        assertEquals(1,focus.point());
        assertEquals(3,track.stops.get(focus.point()).report);
        focus.select(3);
        assertEquals(5,focus.point());
    }

    @Test public void intervalBinsKeepZeroAndIgnoreReversalsForScaleAndStatistics() {
        append(1,"fixAccepted","1","NETWORK","100",500);
        append(2,"fixAccepted","1","NETWORK","100",500);
        append(3,"fixAccepted","1","NETWORK","110",480);
        append(4,"fixAccepted","1","NETWORK","120",505);
        append(5,"fixAccepted","1","NETWORK","130",530);
        InspectorTrack track = reader.finish();
        InspectorTrackIntervals data = track.profile.intervals;
        assertFalse(track.receiptTimeline);
        assertArrayEquals(new Long[]{0L,-20L,25L,25L},data.received.values);
        assertEquals(1,data.received.reversed);
        assertEquals(3,data.received.count);
        assertEquals(Long.valueOf(25),data.received.medianMs);
        assertEquals(2,data.received.longest);
        assertEquals(25,data.ceilingMs);
        assertArrayEquals(new int[]{0,2},data.received.columns(track.profile.all.pairs,1,30));
        InspectorTrackIntervals.Readings empty = new InspectorTrackIntervals.Readings(new Long[]{null,-1L});
        assertNull(empty.medianMs);
        assertNull(empty.maximum());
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

    @Test public void focusSpansRealReceiptsAcrossTheDefaultPageBreak() {
        for (int n=1;n<=46;n++) {
            String outcome = n>23 && n<27 ? "networkCacheReplay" : "fixAccepted";
            append(n,outcome,"1","NETWORK",String.valueOf(n*1000),n*1000);
        }
        InspectorTrackReports reports = reader.finish().reports;
        Span focus = new Span(23,27);
        assertEquals(22,reports.stop(23));
        assertEquals(-1,reports.stop(24));
        assertEquals(23,reports.stop(27));
        Pages pages = new Pages(reports.all,focus);
        Span page = pages.at(pages.index(focus.first));
        assertEquals(23,page.first);
        assertTrue(page.contains(focus.last));
        List<Span> rows = page.rows(reports,focus);
        assertEquals(24,rows.get(1).first);
        assertEquals(26,rows.get(1).last);
        assertEquals(27,rows.get(2).first);
        assertEquals("row27",reports.at(27).id);
        assertEquals(3,reports.counts(focus).discarded);
    }

    @Test public void anchoredPagesRetainEveryReceiptAndEachShortSpan() {
        for (int count : new int[]{1,2,23,24,25,46,117,1182,10000}) {
            Span scope = new Span(1,count);
            for (int first : new int[]{1,Math.min(23,count),Math.min(24,count),Math.max(1,count-4),count}) {
                Span focus = new Span(first,Math.min(first+4,count));
                Pages pages = new Pages(scope,focus);
                assertEquals(pages.index(first),pages.index(focus.last));
                int next = 1;
                for (int i=0;i<pages.count;i++) {
                    Span page = pages.at(i);
                    assertEquals(next,page.first);
                    assertTrue(page.count()>0 && page.count()<=PAGE_SIZE);
                    assertEquals(i,pages.index(page.first));
                    assertEquals(i,pages.index(page.last));
                    next = page.last+1;
                }
                assertEquals(count+1,next);
            }
        }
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
        List<Span> split = new Span(11,24).rows(reports,new Span(15,19));
        assertEquals(3,split.size());
        assertEquals(15,split.get(1).first);
        assertEquals(19,split.get(1).last);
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

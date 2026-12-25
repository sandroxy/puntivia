package com.sandrox.puntivia.inspector;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorTrackSpeedsTest {
    private final InspectorTrack.Reader reader = new InspectorTrack.Reader(10000);
    private int n;

    private void append(String sample,String speed,String longitude,String outcome) {
        Map<String,String> fields = new HashMap<>();
        fields.put("session","watch");
        fields.put("attempt","1");
        fields.put("sequence",Integer.toString(n+1));
        fields.put("latitude","0");
        fields.put("longitude",longitude);
        fields.put("coordinateSystem","wgs84");
        fields.put("source","WIFI");
        fields.put("accuracyMeters","1");
        if (sample!=null) fields.put("sampledAtMs",sample);
        if (speed!=null) fields.put("speedMetersPerSecond",speed);
        reader.accept(new InspectorHistoryDatabase.Record("r"+n,10000+n*450L,outcome,
                fields,Collections.emptyMap(),Collections.emptyMap()));
        n++;
    }

    @Test public void originalSamplesAndUnbrokenPairsIgnoreRejectedValuesAndReceiptTime() {
        append("1000","0","0","fixAccepted");
        append("1000","90","1","sampleTimeRepeated");
        append("3000","2","0.0001","fixAccepted");
        append("4000",null,"0.0001","fixAccepted");
        append(null,"-1","0.01","fixAccepted");
        append("6000","NaN","0.02","fixAccepted");
        append(null,null,"0.1","providerUnavailable");
        append("7000","3","0.03","fixAccepted");
        append("8000","1","0.0301","fixAccepted");
        InspectorTrack track = reader.finish();
        InspectorTrackSpeeds s = track.profile.speeds;
        var pairs = track.profile.all.pairs;
        assertTrue(track.receiptTimeline);
        assertArrayEquals(new Double[]{0.0,2.0,null,null,null,3.0,1.0},s.reported.values);
        assertEquals(1,s.reported.zeros);
        assertEquals(1.5,s.reported.median,0);
        assertEquals(5,s.reported.peak);
        assertEquals(5,pairs.size());
        assertArrayEquals(new Double[]{pairs.get(0).meters/2,0.0,null,null,pairs.get(4).meters},s.between.values);
        assertEquals(1,s.between.zeros);
        assertEquals(4,s.between.peak);
        assertEquals(pairs.get(4).meters,s.ceiling,0);
        assertEquals((pairs.get(0).meters+pairs.get(4).meters)/4,s.average(),0);
        InspectorTrackProfile.Focus focus = new InspectorTrackProfile.Focus(track);
        focus.compare(InspectorTrackProfile.Filter.ALL,1);
        focus.metric = InspectorTrackProfile.Metric.SPEED;
        assertTrue(focus.singlePoint());
        for (int point : new int[]{0,1,5,6}) {
            focus.speed = InspectorTrackSpeeds.Mode.REPORTED;
            focus.select(point);
            assertEquals(point,focus.selection());
            focus.speed = InspectorTrackSpeeds.Mode.BETWEEN;
            assertEquals(point < 5 ? 1 : 6,focus.displayedPair().end);
            assertEquals(point,focus.point());
        }
    }

    @Test public void missingSpeedCanStillHaveAZeroEstimate() {
        append("100",null,"0","fixAccepted");
        append("110",null,"0","fixAccepted");
        InspectorTrack track = reader.finish();
        assertEquals(InspectorTrackSpeeds.Mode.BETWEEN,new InspectorTrackProfile.Focus(track).speed);
        assertEquals(-1,track.profile.speeds.reported.peak);
        assertArrayEquals(new Double[]{0.0},track.profile.speeds.between.values);
        assertEquals(0,track.profile.speeds.average(),0);
    }

    @Test public void missingClocksAreNotZeroSpeed() {
        append(null,"1","0","fixAccepted");
        append(null,"0","0","fixAccepted");
        InspectorTrackSpeeds speeds = reader.finish().profile.speeds;
        assertNull(speeds.average());
        assertArrayEquals(new Double[]{null},speeds.between.values);
    }

    @Test public void equalSampleTimesKeepBothReadingsButCannotTimeAnEdge() {
        append("100","0","0","fixAccepted");
        append("100","2","0","fixAccepted");
        append("500","1","0","fixAccepted");
        InspectorTrackSpeeds data = reader.finish().profile.speeds;
        assertArrayEquals(new Double[]{0.0,2.0,1.0},data.reported.values);
        assertArrayEquals(new Double[]{null,0.0},data.between.values);
        assertEquals(.4,data.seconds,0);
        assertEquals("<0.01 m/s",InspectorTrackSpeeds.format(.003));
        assertEquals("0 m/s",InspectorTrackSpeeds.format(0));
    }

    @Test public void denseColumnsRetainAnActualPeakAndDistinguishMissingFromZero() {
        Double[] readings = new Double[10000];
        readings[5] = 0.0;
        readings[9996] = 17.0;
        readings[9998] = 2.0;
        int[] bins = new InspectorTrackSpeeds.Readings(readings).columns(250,9999,k -> k);
        assertEquals(5,bins[0]);
        assertEquals(9996,bins[250]);
    }
}

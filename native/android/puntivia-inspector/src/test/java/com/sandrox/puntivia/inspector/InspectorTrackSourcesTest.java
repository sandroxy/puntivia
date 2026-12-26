package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorTrackSourcesTest {
    private InspectorTrack read(boolean repeated,String... labels) {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(labels.length);
        for (int i=0;i<labels.length;i++) {
            String label = labels[i];
            Map<String,String> f = new HashMap<>();
            f.put("session","watch");
            f.put("attempt","1");
            f.put("sequence",Integer.toString(i+1));
            f.put("latitude","0");
            f.put("longitude",repeated || i<2 ? "0" : "0.0001");
            f.put("coordinateSystem","wgs84");
            f.put("sampledAtMs",String.valueOf(1000+(repeated ? i/2 : i)*500));
            if (label != null) f.put("source",label);
            if (i != 2) f.put("accuracyMeters",i == 0 ? "0" : "12");
            if (i != 4) f.put("nativeCode",i == 0 ? "61" : "161");
            String outcome = "break".equals(label) ? "providerUnavailable" :
                    "old".equals(label) ? "sampleTimeRepeated" : "fixAccepted";
            reader.accept(new InspectorHistoryDatabase.Record("r"+i,10000+i*550L,outcome,
                    f,Collections.emptyMap(),Collections.emptyMap()));
        }
        return reader.finish();
    }

    @Test public void sharesUsePointsButDistancesRequireOriginalNeighbors() {
        InspectorTrack track = read(false,"wifi","network","WIFI","wifi",null,"other");
        InspectorTrackSources sources = track.profile.sources;
        InspectorTrackSources.Group wifi = sources.group(0);
        assertEquals(3,sources.groups.size());
        assertEquals(Source.WIFI,wifi.label);
        assertEquals(Arrays.asList(0,2,3),wifi.points);
        assertEquals(2,wifi.accuracy.count);
        assertEquals(6,wifi.accuracy.median,0);
        assertEquals(1,wifi.sequence.pairs.size());
        assertEquals(3,wifi.sequence.pairs.get(0).end);
        assertEquals(1,wifi.sequence.zeros);
        assertEquals(Arrays.asList(4,5),sources.group(4).points);
        assertEquals(1,sources.group(4).resultTypes.get(null).intValue());
        assertTrue(sources.group(4).sequence.pairs.isEmpty());
        assertTrue(sources.group(1).sequence.pairs.isEmpty());
        assertEquals(0,wifi.nearest(1));
        assertEquals(3,wifi.nearest(5));
        assertEquals(2,wifi.nearest(2));
        InspectorTrackProfile.Focus focus = new InspectorTrackProfile.Focus(track);
        focus.compare(InspectorTrackProfile.Filter.CHANGED,1);
        focus.metric = InspectorTrackProfile.Metric.SOURCES;
        focus.select(0);
        focus.isolated = true;
        assertEquals(-1,focus.adjacent(-1));
        assertEquals(2,focus.adjacent(1));
        focus.showSpacing(-1);
        assertEquals(0,focus.point());
        assertEquals(1,focus.pair().end);
        focus.metric = InspectorTrackProfile.Metric.SOURCES;
        focus.isolated = true;
        focus.select(2);
        assertEquals(2,focus.pair().end);
        focus.select(3);
        assertEquals(InspectorTrackProfile.Filter.ALL,focus.filter());
        assertEquals(-1,focus.adjacent(1));
        focus.metric = InspectorTrackProfile.Metric.ACCURACY;
        assertEquals(4,focus.adjacent(1));
    }

    @Test public void resultTypesAreIndependentOfLabelsAndBreaks() {
        InspectorTrack track = read(false,"gnss","old","gnss","break","gnss","gnss");
        InspectorTrackSources.Group group = track.profile.sources.group(0);
        assertEquals(1,track.profile.sources.groups.size());
        assertEquals(Arrays.asList(0,1,2,3),group.points);
        assertEquals(2,group.sequence.pairs.size());
        assertEquals(1,group.sequence.pairs.get(0).end);
        assertEquals(3,group.sequence.pairs.get(1).end);
        assertTrue(group.sequence.pairs.get(0).sameLabelAcrossResults);
        assertEquals(1,group.resultTypes.get("61").intValue());
        assertEquals(2,group.resultTypes.get("161").intValue());
        assertEquals(1,group.resultTypes.get(null).intValue());
        assertEquals(3,track.stops.get(1).report);
    }

    @Test public void denseInterleavedLabelsKeepEveryOriginalIndex() {
        String[] labels = new String[10000];
        for (int i=0;i<labels.length;i++) labels[i] = i%2 == 0 ? "wifi" : "network";
        InspectorTrack track = read(true,labels);
        InspectorTrackSources data = track.profile.sources;
        assertEquals(5000,data.group(0).points.size());
        assertEquals(2,data.adjacent(0,1));
        assertEquals(9997,data.adjacent(9999,-1));
        assertEquals(9998,data.group(0).nearest(9999));
        assertTrue(data.group(0).sequence.pairs.isEmpty());
    }
}

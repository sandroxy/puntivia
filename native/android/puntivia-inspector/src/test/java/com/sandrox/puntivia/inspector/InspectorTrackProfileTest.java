package com.sandrox.puntivia.inspector;

import java.util.Collections;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Change.*;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.*;

public final class InspectorTrackProfileTest {
    private InspectorTrack.Reader reader = new InspectorTrack.Reader(10000);
    private int sequence;

    private void add(long time, int x, String source, String outcome) {
        add(time, x, source, outcome, null);
    }

    private void add(long time, int x, String source, String outcome, String nativeCode) {
        add(time,x,source,outcome,nativeCode,null);
    }

    private void add(long time,int x,String source,String outcome,String nativeCode,Double accuracy) {
        Map<String,String> fields = new HashMap<>();
        if (accuracy != null) fields.put("accuracyMeters",accuracy.toString());
        if (nativeCode != null) fields.put("nativeCode",nativeCode);
        fields.put("session","session");
        fields.put("attempt","1");
        fields.put("sequence",Integer.toString(++sequence));
        fields.put("coordinateSystem","wgs84");
        fields.put("latitude","0");
        fields.put("longitude",String.valueOf(x / 100000.0));
        if (source != null) fields.put("source",source);
        reader.accept(new InspectorHistoryDatabase.Record("f"+sequence,time,outcome,
                fields,Collections.emptyMap(),Collections.emptyMap()));
    }

    @Test public void accuracyPreservesFixIdentityAndBoundariesWhenChangingMetrics() {
        add(0,0,"NETWORK","fixAccepted",null,0.0);
        add(10,90,"WIFI","fixAccepted",null,6.0);
        add(10,90,"WIFI","sampleOutOfOrder",null,99.0);
        add(10,90,"WIFI","fixAccepted",null,12.0);
        add(20,90,"WIFI","fixAccepted");
        add(30,0,"GNSS","providerUnavailable");
        add(40,50,"GNSS","fixAccepted",null,20.0);
        add(50,51,"GNSS","fixAccepted");
        InspectorTrack track = reader.finish();
        InspectorTrackProfile.Accuracy stats = track.profile.accuracy;
        assertEquals(4,stats.count);
        assertEquals(0,stats.minimum,0);
        assertEquals(9,stats.median,0);
        assertEquals(20,stats.maximum,0);
        assertEquals(4,stats.largest);
        int[] bins = InspectorTrackProfile.Accuracy.columns(track.stops,30,30);
        assertEquals(0,bins[0]);
        assertEquals(2,bins[10]);
        assertEquals(4,bins[20]);
        assertEquals(5,bins[30]);
        InspectorTrackProfile.Focus f = new InspectorTrackProfile.Focus(track);
        f.compare(InspectorTrackProfile.Filter.CHANGED,1);
        f.metric = InspectorTrackProfile.Metric.ACCURACY;
        assertEquals(1,f.selection());
        f.select(2);
        assertEquals(4,track.stops.get(f.point()).report);
        assertEquals(InspectorTrackProfile.Filter.ALL,f.filter());
        assertEquals(2,f.pair().end);
        f.select(3);
        assertNull(track.stops.get(f.point()).accuracy);
        assertEquals(3,f.pair().end);
        f.select(4);
        f.metric = InspectorTrackProfile.Metric.SPACING;
        assertEquals(5,f.pair().end);
        f.metric = InspectorTrackProfile.Metric.ACCURACY;
        assertEquals(4,f.selection());
    }

    @Test public void absenceIsNotAZeroRadius() {
        add(0,0,"SYSTEM","fixAccepted");
        add(20,0,"SYSTEM","fixAccepted");
        InspectorTrackProfile.Accuracy stats = reader.finish().profile.accuracy;
        assertEquals(0,stats.count);
        assertNull(stats.median);
        assertNull(stats.maximum);
        assertEquals(-1,stats.largest);
    }

    @Test public void comparesLabelsOnlyAcrossOriginalPlayableEdges() {
        add(0,0,"NETWORK","fixAccepted");
        add(10,90,"WIFI","fixAccepted");
        add(11,0,"NETWORK","sampleOutOfOrder");
        add(20,0,"NETWORK","fixAccepted");
        add(20,0,"network","fixAccepted");
        add(30,500,"GNSS","providerUnavailable");
        add(40,500,"GNSS","fixAccepted");
        add(50,501,null,"fixAccepted");
        add(60,502,"UNKNOWN","fixAccepted");
        InspectorTrack track = reader.finish();
        InspectorTrackProfile p = track.profile;
        assertTrue(track.receiptTimeline);
        assertTrue(track.hasGaps);
        assertEquals(5,p.all.pairs.size());
        assertEquals(2,p.changed.pairs.size());
        assertEquals(1,p.same.pairs.size());
        assertEquals(1,p.same.zeros);
        assertEquals(4,track.stops.get(p.changed.pairs.get(1).end).report);
        assertNull(p.all.pairs.get(4).comparison);
        assertEquals(3,p.all.near(4,track.stops));
        assertEquals(0,p.all.peak);
        assertEquals(track.distanceMeters,p.all.meters,1e-6);
        assertEquals(p.all.maximum()*2,p.changed.meters,1e-6);
    }

    @Test public void distinguishesNetworkDetailFromResultTypeWithoutChangingThePlottedPairs() {
        add(0,0,"gnss","fixAccepted","61");
        add(100,10,"WIFI","fixAccepted","161");
        add(200,0,"NETWORK","fixAccepted","161");
        add(210,90,"WIFI","sampleOutOfOrder","161");
        add(300,10,"WIFI","fixAccepted","161");
        add(400,13,"CELLULAR","fixAccepted","161");
        // A GNSS label can come from a network result. The next code changes but the label does not.
        add(500,16,"GNSS","fixAccepted","161");
        add(600,19,"GNSS","fixAccepted","61");
        add(700,27,"WIFI","fixAccepted","160");
        add(800,27,"GNSS","fixAccepted");
        add(900,28,null,"fixAccepted","161");
        InspectorTrackProfile p = reader.finish().profile;
        assertEquals(9,p.all.pairs.size());
        assertEquals(7,p.changed.pairs.size());
        assertEquals(1,p.same.pairs.size());
        assertEquals(1,p.total(SATELLITE_NETWORK).count);
        assertEquals(2,p.total(NETWORK_DETAIL).count);
        assertEquals(2,p.total(NETWORK_SUBTYPE).count);
        assertEquals(2,p.total(LABEL_ONLY).count);
        assertTrue(p.same.pairs.get(0).sameLabelAcrossResults);
        assertNull(p.same.pairs.get(0).change);
        assertNull(p.all.pairs.get(8).change);
        assertEquals(2*p.all.pairs.get(1).meters,p.total(NETWORK_DETAIL).meters,1e-6);
        double subtotal = 0;
        for (var kind : InspectorTrackProfile.Change.values()) subtotal += p.total(kind).meters;
        assertEquals(p.changed.meters,subtotal,1e-6);
    }

    @Test public void binsRetainPeaksAndDoNotInventOneForEmptyFilters() {
        for (int n=0; n<10000; n++) add(n,n==5000 ? 100 : 0,"SYSTEM","fixAccepted");
        InspectorTrack track = reader.finish();
        InspectorTrackProfile p = track.profile;
        assertEquals(9999,p.same.pairs.size());
        assertEquals(9997,p.all.zeros);
        assertEquals(4999,p.all.columns(100,9999)[50]);
        assertEquals(-1,p.changed.peak);
        assertEquals(-1,p.changed.near(0,track.stops));
        assertEquals(-1,p.changed.columns(100,9999)[50]);
    }
}

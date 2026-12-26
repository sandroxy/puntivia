package com.sandrox.puntivia.location;

import com.sandrox.puntivia.location.TrackAnalysis.Policy;
import com.sandrox.puntivia.location.TrackAnalysis.Sample;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static com.sandrox.puntivia.location.TrackAnalysis.Decision.*;
import static java.util.Arrays.asList;
import static org.junit.Assert.*;

public final class TrackAnalysisTest {
    private static Sample fix(long time, double lon) { return point(time,lon,1.0,false); }
    private static Sample point(Long time, double lon, Double accuracy, boolean start) {
        return new Sample(new GeoPoint(0,lon,CoordinateSystem.WGS84), time, accuracy, start);
    }

    @Test public void missingTimeAndStationaryZero() {
        TrackAnalysis track = new TrackAnalysis(asList(point(null,1,1.0,false), fix(50,2), fix(50,3), fix(25,4), fix(100,2)));
        assertEquals(asList(UNTIMED,START,REPEATED_TIME,OUT_OF_ORDER,CONTINUE), track.decisions);
        assertEquals(asList(asList(0),asList(1,4)), track.segments);
        assertEquals(0, track.distanceMeters, 0);
        assertEquals(Long.valueOf(50), track.durationMs);
        assertNull(new TrackAnalysis(asList(fix(0,0))).distanceMeters);
        assertNull(new TrackAnalysis(asList()).durationMs);
    }

    @Test public void onlyAnIsolatedSpikeIsSuppressed() {
        List<Sample> input = asList(fix(0,0),fix(1000,1),fix(2000,.0001),fix(3000,1),fix(4000,1));
        assertEquals(asList(asList(0,1,2,3,4)), new TrackAnalysis(input).segments);
        TrackAnalysis track = new TrackAnalysis(input,new Policy(2000L,null,10.0));
        assertEquals(asList(START,ISOLATED_SPIKE,CONTINUE,SPEED_BREAK,CONTINUE), track.decisions);
        assertEquals(asList(asList(0,2),asList(3,4)), track.segments);
        assertEquals(11.1195, track.distanceMeters, .001);
        assertEquals(Long.valueOf(3000), track.durationMs);
        assertEquals(SPEED_BREAK, new TrackAnalysis(input,new Policy(1000L,null,10.0)).decisions.get(1));
        input.set(1, fix(10,9));
        assertEquals(1, track.samples.get(1).coordinate.longitude, 0);
        assertThrows(UnsupportedOperationException.class, () -> track.segments.get(0).clear());
    }

    @Test public void gapsAndAccuracyNeverConnectSections() {
        TrackAnalysis result = new TrackAnalysis(asList(fix(0,0),fix(1001,1),point(1100L,2,null,false),
                point(1200L,3,8.0,false),point(1300L,4,7.0,false),point(10L,5,1.0,true),point(null,6,1.0,false)),
                new Policy(1000L,7.0,null));
        assertEquals(asList(START,GAP,ACCURACY_UNKNOWN,POOR_ACCURACY,START,START,UNTIMED), result.decisions);
        assertEquals(asList(asList(0),asList(1),asList(4),asList(5),asList(6)), result.segments);
        assertNull(result.distanceMeters);
    }

    @Test public void simplificationRetainsTurnsReturnsAndOriginalDistance() {
        TrackAnalysis result = new TrackAnalysis(asList(fix(0,179.9),fix(1,180),fix(2,-179.9),fix(3,179.9),
                point(4L,0,1.0,true),new Sample(new GeoPoint(.1,.1,CoordinateSystem.WGS84),5L,1.0,false),fix(6,.2)));
        Double distance = result.distanceMeters;
        assertEquals(result.segments, result.simplified(0));
        assertEquals(asList(asList(0,2,3),asList(4,5,6)), result.simplified(2));
        assertEquals(distance, result.distanceMeters);
        assertThrows(LocationProblem.class, () -> result.simplified(Double.NaN));
    }

    @Test public void longStraightRun() {
        List<Sample> input = new ArrayList<>();
        for (int i = 0; i <= 10000; i++) input.add(fix(i,i/100000.0));
        TrackAnalysis track = new TrackAnalysis(input);
        assertEquals(asList(asList(0,10000)), track.simplified(1));
        assertEquals(11119.508, track.distanceMeters, .001);
    }

    @Test public void rejectsMixedSystemsInvalidInputsAndOverflow() {
        Sample gcj = new Sample(new GeoPoint(0,0,CoordinateSystem.GCJ02),5L,null,false);
        assertThrows(LocationProblem.class, () -> new TrackAnalysis(asList(fix(0,0),gcj)));
        assertThrows(LocationProblem.class, () -> new Policy(null,null,Double.POSITIVE_INFINITY));
        assertThrows(LocationProblem.class, () -> new Policy(0L,null,null));
        assertThrows(LocationProblem.class, () -> point(0L,0,-1.0,false));
        assertThrows(LocationProblem.class, () -> new TrackAnalysis(asList(fix(0,0),fix(Long.MAX_VALUE,0),
                point(0L,0,1.0,true),fix(1,0))));
    }

    @Test public void displayPreservesPartialRetracingAndRespectsTolerance() {
        TrackAnalysis trace = new TrackAnalysis(asList(fix(0,0),fix(1,.0006),fix(2,.0004),fix(3,.001)));
        assertEquals(asList(asList(0,1,2,3)), trace.simplified(2));
        assertEquals(asList(asList(0,3)), trace.simplified(25));
        assertEquals(155.673, trace.distanceMeters, .001);
    }

    @Test public void cannotReplaceAnObservedIntercontinentalPathWithAnAmbiguousArc() {
        TrackAnalysis trace = new TrackAnalysis(asList(fix(0,0),fix(1,90),fix(2,180)));
        assertEquals(asList(asList(0,1,2)), trace.simplified(10));
    }

    @Test public void geometryOnlyQueriesAreReversibleAndKeepIndices() {
        TrackSimplifier line = new TrackSimplifier(asList(fix(0,0).coordinate,fix(0,.0006).coordinate,
                fix(0,.0004).coordinate,fix(0,.0004).coordinate,fix(0,.001).coordinate));
        assertEquals(asList(0,4),line.indices(25));
        assertEquals(asList(0,1,2,4),line.indices(2));
        assertEquals(asList(0,4),line.indices(25));
        assertEquals(asList(0,1,2,3,4),line.indices(0));
        assertThrows(LocationProblem.class,()->line.indices(-1));
        assertThrows(LocationProblem.class,()->new TrackSimplifier(asList(fix(0,0).coordinate,
                new GeoPoint(0,1,CoordinateSystem.GCJ02))));
        assertTrue(new TrackSimplifier(new ArrayList<>()).indices(2).isEmpty());
    }
}

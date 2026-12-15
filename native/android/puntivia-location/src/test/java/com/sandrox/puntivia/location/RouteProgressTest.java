package com.sandrox.puntivia.location;

import java.util.List;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.junit.Assert.*;
import static com.sandrox.puntivia.location.RouteProgress.Evidence.*;
import org.junit.Test;

public final class RouteProgressTest {
    private static GeoPoint p(double x, double y) { return new GeoPoint(y, x, CoordinateSystem.WGS84); }
    private static TrackAnalysis.Sample fix(Long time, double x) {
        return new TrackAnalysis.Sample(p(x, 0), time, null, false);
    }
    @Test public void onlyConsecutiveConnectedStepsContributeGeometry() {
        GeoPoint a=p(0,0), b=p(1,0), c=p(2,0);
        List<RoutePath.Section> sections = RoutePath.sections(asList(asList(a,a,b),asList(b,c),emptyList(),
            asList(c,b),asList(b),asList(b,a),asList(c,b)));
        assertEquals(4,sections.size());
        assertEquals(asList(0,1), sections.get(0).stepIndices);
        assertEquals(asList(3), sections.get(1).stepIndices);
        assertEquals(asList(5), sections.get(2).stepIndices);
        assertEquals(asList(6), sections.get(3).stepIndices);
        assertEquals(a.distanceTo(c), sections.get(0).path.lengthMeters, .0001);
        assertTrue(RoutePath.sections(asList(asList(a),asList(b,b))).isEmpty());
        assertThrows(LocationProblem.class, () -> RoutePath.sections(asList(asList(a),
            asList(new GeoPoint(0,0,CoordinateSystem.GCJ02)))));
    }
    @Test public void resolvesOnlyReachableCrossingAndRetainsTheAlternatives() {
        RoutePath path = new RoutePath(asList(p(-1,0),p(1,0),p(0,1),p(0,-1)));
        RouteProgress progress = new RouteProgress(path, 2, 1, 15, 2500);
        assertEquals(AMBIGUOUS, progress.observe(fix(0L,0)).evidence);
        assertEquals(UNIQUE, progress.observe(fix(1000L,-.0001)).evidence);
        assertEquals(REPEATED_TIME, progress.observe(fix(1000L,1)).evidence);
        assertEquals(OUT_OF_ORDER, progress.observe(fix(1L,1)).evidence);
        RouteProgress.Update cross = progress.observe(fix(2000L,0));
        assertEquals(CONTINUOUS,cross.evidence);
        assertEquals(0,cross.selected.segmentIndex);
        assertEquals(2,cross.candidates.size());
        assertEquals(UNREACHABLE, progress.observe(fix(2010L,1)).evidence);
        assertEquals(CONTINUOUS, progress.observe(fix(3000L,-.0001)).evidence);
        assertEquals(AMBIGUOUS, progress.observe(fix(6000L,0)).evidence);
        assertEquals(UNTIMED, progress.observe(fix(null,0)).evidence);
        assertEquals(UNIQUE, progress.observe(new TrackAnalysis.Sample(p(-.1,0), 0L,null,true)).evidence);
        assertEquals(OUTSIDE, progress.observe(new TrackAnalysis.Sample(p(-70,2), 1L,null,false)).evidence);
        assertThrows(LocationProblem.class, () -> new RouteProgress(path, 2, 1, Double.NaN, 100));
    }
}

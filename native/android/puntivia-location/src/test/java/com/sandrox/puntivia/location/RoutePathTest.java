package com.sandrox.puntivia.location;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RoutePathTest {
    private static GeoPoint p(double lat, double lon) {
        return new GeoPoint(lat, lon, CoordinateSystem.WGS84);
    }
    private static RoutePath route(GeoPoint... points) { return new RoutePath(Arrays.asList(points)); }

    @Test public void dateLineAndPolarDistancesRoundTrip() {
        RoutePath path = route(p(0, 179.99), p(0, -179.99));
        assertEquals(2223.902, path.lengthMeters, .001);
        assertEquals(180, Math.abs(path.pointAt(path.lengthMeters / 2).longitude), 1e-9);
        GeoPoint sample = p(.001, 180);
        RoutePath.Match match = path.matches(sample, 120, 0).get(0);
        assertEquals(111.195, match.offsetMeters, .001);
        assertEquals(match.remainingMeters, match.progressMeters, 1e-6);
        assertTrue(path.matches(sample, 100, 100).isEmpty());
        RoutePath polar = route(p(85, -90), p(85, 90));
        for (int i = 0; i <= 20; i++) {
            double s = i / 20.0 * polar.lengthMeters;
            assertEquals(s, polar.matches(polar.pointAt(s), .001, 0).get(0).progressMeters, 1e-5);
        }
    }

    @Test public void returnTripDuplicatesAndSharedVertices() {
        GeoPoint a = p(30,120), b = p(30.01,120);
        RoutePath path = route(a,a,b,b,a);
        List<RoutePath.Match> both = path.matches(p(30.005,120), 0, 0);
        assertEquals(2, both.size());
        assertEquals(1, both.get(0).segmentIndex);
        assertEquals(3, both.get(1).segmentIndex);
        assertEquals(both.get(0).progressMeters, both.get(1).remainingMeters, 1e-6);
        assertEquals(1, path.matches(b, 0, 0).size());
        assertEquals(1, path.matches(b, 0, 0).get(0).segmentIndex);
    }

    @Test public void crossingsAndParallelCandidates() {
        RoutePath crossing = route(p(-1,-1), p(1,1), p(1,-1), p(-1,1));
        assertEquals(2, crossing.matches(p(0,0), 0, 0).size());
        RoutePath path = route(p(0,0), p(0,1), p(.001,1), p(.001,0));
        GeoPoint sample = p(.0006,.5);
        assertEquals(1, path.matches(sample, 80, 10).size());
        assertEquals(2, path.matches(sample, 80, 10).get(0).segmentIndex);
        assertEquals(2, path.matches(sample, 80, 25).size());
    }

    @Test public void invalidInputNeverBecomesProgress() {
        GeoPoint a = p(0,0), b = p(0,1);
        GeoPoint other = new GeoPoint(0,1,CoordinateSystem.GCJ02);
        assertThrows(LocationProblem.class, () -> route(a,a));
        assertThrows(LocationProblem.class, () -> route(a,p(0,180)));
        assertThrows(LocationProblem.class, () -> route(a,other));
        RoutePath path = route(a,b);
        assertThrows(LocationProblem.class, () -> path.pointAt(Double.NaN));
        assertThrows(LocationProblem.class, () -> path.pointAt(path.lengthMeters+1));
        assertThrows(LocationProblem.class, () -> path.matches(other, 1, 0));
        assertThrows(LocationProblem.class, () -> path.matches(a, 1, -1));
    }
}

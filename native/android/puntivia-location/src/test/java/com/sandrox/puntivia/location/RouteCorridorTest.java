package com.sandrox.puntivia.location;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.sandrox.puntivia.location.RouteCorridor.*;

public final class RouteCorridorTest {
    private static GeoPoint point(double lat, double lon) { return new GeoPoint(lat, lon, CoordinateSystem.WGS84); }
    private final RoutePath path = new RoutePath(Arrays.asList(point(0, -1), point(0, 1)));
    private final RouteCorridor channel = new RouteCorridor(path, 10, 20, Margin.REPORTED_ACCURACY, 3000L);

    private static TrackAnalysis.Sample fix(Long ms, double lat, Double accuracy) {
        return new TrackAnalysis.Sample(point(lat, 0), ms, accuracy, false);
    }

    @Test public void crossingsRequireTwoFirmSidesAndDoNotRepeat() {
        Update initial = channel.observe(fix(0L, .001, 5.0));
        assertEquals(Side.OUTSIDE, initial.lastConfirmed);
        assertNull(initial.crossing);
        assertEquals(Evidence.UNRESOLVED, channel.observe(fix(100L, .00013, 0.0)).evidence);
        assertEquals(Crossing.ENTERED, channel.observe(fix(200L, 0, 10.0)).crossing);
        assertNull(channel.observe(fix(300L, 0, 0.0)).crossing);
        Update uncertain = channel.observe(fix(400L, .00021, 6.0));
        assertEquals(Evidence.UNRESOLVED, uncertain.evidence);
        assertEquals(Side.INSIDE, uncertain.lastConfirmed);
        assertEquals(Long.valueOf(300), uncertain.lastConfirmedAtMs);
        assertEquals(Crossing.EXITED, channel.observe(fix(500L, .001, 1.0)).crossing);
    }

    @Test public void missingAccuracyDoesNotBecomeZeroOrRenewContinuity() {
        channel.observe(fix(1000L, 0, 0.0));
        Update missing = channel.observe(fix(3500L, .001, null));
        assertEquals(Evidence.ACCURACY_UNKNOWN, missing.evidence);
        assertEquals(111.195, missing.offsetMeters, .001);
        assertEquals(Long.valueOf(1000), missing.lastConfirmedAtMs);
        Update resumed = channel.observe(fix(4001L, .001, 0.0));
        assertTrue(resumed.exceededGap);
        assertNull(resumed.crossing);
        assertEquals(Crossing.ENTERED, channel.observe(fix(7001L, 0, 0.0)).crossing);
    }

    @Test public void staleFixesAndSessionBoundariesCannotCreateCrossings() {
        channel.observe(fix(100L, 0, 0.0));
        assertEquals(Evidence.REPEATED_TIME, channel.observe(fix(100L, .01, 0.0)).evidence);
        assertEquals(Evidence.OUT_OF_ORDER, channel.observe(fix(99L, .01, 0.0)).evidence);
        assertEquals(Crossing.EXITED, channel.observe(fix(101L, .01, 0.0)).crossing);
        assertNull(channel.observe(fix(null, 0, 0.0)).lastConfirmed);
        assertNull(channel.observe(fix(102L, 0, 0.0)).crossing);
        Update fresh = channel.observe(new TrackAnalysis.Sample(point(.01, 0), 1L, 0.0, true));
        assertNull(fresh.crossing);
        assertEquals(Side.OUTSIDE, fresh.lastConfirmed);
        channel.reset();
        assertNull(channel.observe(fix(0L, 0, 0.0)).crossing);
    }

    @Test public void exactEdgesEndpointsAndPolesAreMeasuredOnTheFinitePath() {
        assertEquals(111195.08, path.offsetMeters(point(0, 2)), .01);
        assertEquals(Math.PI * 6371008.8 / 2, path.offsetMeters(point(90, 0)), 1e-6);
        RoutePath back = new RoutePath(Arrays.asList(point(0, 179), point(0, -179), point(0, 179)));
        assertEquals(0, back.offsetMeters(point(0, 180)), 0);
        RouteCorridor line = new RouteCorridor(path, 0, 0, Margin.COORDINATE_ONLY, null);
        assertEquals(Evidence.INSIDE, line.observe(fix(0L, 0, null)).evidence);
        assertEquals(Crossing.EXITED, line.observe(fix(Long.MAX_VALUE, .001, null)).crossing);
    }

    @Test public void invalidPolicyAndWrongSystemNeverChangeState() {
        for (double width : new double[]{-1, 21, Double.NaN, Double.POSITIVE_INFINITY})
            assertThrows(LocationProblem.class, () -> new RouteCorridor(path, width, 20, Margin.COORDINATE_ONLY, null));
        assertThrows(LocationProblem.class, () -> new RouteCorridor(path, 0, 1, Margin.COORDINATE_ONLY, 0L));
        channel.observe(fix(0L, 0, 0.0));
        GeoPoint wrong = new GeoPoint(0, 0, CoordinateSystem.BD09LL);
        assertThrows(LocationProblem.class, () -> channel.observe(new TrackAnalysis.Sample(wrong, 1L, 0.0, true)));
        assertEquals(Crossing.EXITED, channel.observe(fix(1L, .001, 0.0)).crossing);
    }
}

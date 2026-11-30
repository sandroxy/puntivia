package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LocationContractTest {
    @Test public void offlineFailureKeepsContinuousRequestsUntilRecovery() {
        assertTrue(BaiduLocationResult.temporarilyUnavailable(67));
        assertFalse(BaiduLocationResult.temporarilyUnavailable(505));
        int[] updates = {0};
        FixRequests requests = new FixRequests(() -> fail("A transient failure must not stop this watch"));
        requests.add(1, false, listener(() -> updates[0]++, () -> fail()), () -> {});
        requests.deliver(null);
        LocationProblem failure = assertThrows(LocationProblem.class, () -> BaiduLocationResult.requireSuccess(67));
        requests.rejectSample(failure, false);
        requests.deliver(null);
        assertEquals(2, updates[0]);
    }

    @Test public void reportsOnlySourceAndSatelliteDetailsAvailableForThisFix() {
        LocationDetails network = new LocationDetails(161, null, -1, null, 0, 1);
        assertEquals(LocationDetails.Source.NETWORK, network.source);
        assertEquals(LocationDetails.Environment.UNKNOWN, network.environment);
        assertNull(network.satellites);
        assertEquals(LocationDetails.Signal.UNKNOWN, network.satelliteSignal);
        assertEquals(LocationDetails.Source.WIFI, new LocationDetails(161, "wf", -1, null, -1, 0).source);
        assertEquals(LocationDetails.Source.CELLULAR, new LocationDetails(161, "cl", -1, null, -1, 0).source);
        LocationDetails satellite = new LocationDetails(61, null, 0, null, 12, 2);
        assertEquals(Integer.valueOf(12), satellite.satellites);
        assertEquals(LocationDetails.Signal.MODERATE, satellite.satelliteSignal);
        assertEquals(LocationDetails.Environment.OUTDOOR, satellite.environment);
        assertEquals(LocationDetails.Environment.INDOOR, new LocationDetails(161, "wf", -1, "F2", -1, 0).environment);
    }

    @Test public void distanceCrossesTheDateLineAndRejectsMixedCoordinates() {
        GeoPoint from = new GeoPoint(0, 179.999, CoordinateSystem.WGS84);
        assertEquals(222.39, from.distanceTo(new GeoPoint(0, -179.999, CoordinateSystem.WGS84)), .1);
        assertEquals(0, from.distanceTo(from), 0);
        assertThrows(LocationProblem.class, () -> from.distanceTo(new GeoPoint(0, 0, CoordinateSystem.GCJ02)));
    }

    @Test public void motionPreservesMeasuredZeroAndUsesMetresPerSecond() {
        LocationDetails moving = new LocationDetails(61, null, 0, null, 0, 0, -10.0, 36.0, 0.0);
        assertEquals(-10.0, moving.altitudeMeters, 0);
        assertEquals(10.0, moving.speedMetersPerSecond, 0);
        assertEquals(0.0, moving.courseDegrees, 0);
        LocationDetails missing = new LocationDetails(161, "wf", 0, null, 0, 0, null, null, 0.0);
        assertNull(missing.courseDegrees);
        assertNull(missing.speedMetersPerSecond);
    }

    @Test public void foreignSamplesRequireAnExplicitWgs84Result() {
        LocationDetails details = new LocationDetails(61, null, 0, null, 0, 0);
        LocationFix tokyo = BaiduLocationResult.decode(CoordinateSystem.WGS84, 61, BDLocation.LOCATION_WHERE_OUT_CN,
                "wgs84", 35.68, 139.76, true, 10, 1000, 1000, details);
        assertEquals(CoordinateSystem.WGS84, tokyo.coordinate.coordinateSystem);
        assertThrows(LocationProblem.class, () -> BaiduLocationResult.decode(CoordinateSystem.WGS84, 61,
                BDLocation.LOCATION_WHERE_IN_CN, "wgs84", 39.9, 116.4, true, 10, 1000, 1000, details));
    }

    private LocationFix fix(int where, String crs, boolean hasRadius, double radius, long sampledAt) {
        return BaiduLocationResult.decode(CoordinateSystem.GCJ02, 161, where, crs, 39.9, 116.4,
                hasRadius, radius, sampledAt, 2000, new LocationDetails(161, null, -1, null, -1, 0));
    }

    @Test public void qualityAndTimingKeepMissingValues() {
        LocationFix unknown = fix(1, "gcj02", false, 0, 0);
        assertNull(unknown.horizontalAccuracyMeters);
        assertNull(unknown.sampledAtMs);
        assertEquals(2000, unknown.receivedAtMs);
        LocationFix measured = fix(1, null, true, 0, 1000);
        assertEquals(Double.valueOf(0), measured.horizontalAccuracyMeters);
        assertEquals(Long.valueOf(1000), measured.sampledAtMs);
        assertNull(fix(1, "gcj02", true, Double.NaN, 1000).horizontalAccuracyMeters);
    }

    @Test public void foreignAndAmbiguousCoordinatesStayUnlabeled() {
        assertEquals("coordinateSystemUnavailable", assertThrows(LocationProblem.class,
                () -> fix(BDLocation.LOCATION_WHERE_OUT_CN, "gcj02", true, 3, 1000)).code);
        assertThrows(LocationProblem.class, () -> fix(BDLocation.LOCATION_WHERE_UNKNOW, null, true, 3, 1000));
        assertThrows(LocationProblem.class, () -> fix(1, "wgs84", false, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(0, 181, CoordinateSystem.GCJ02));
        assertThrows(IllegalArgumentException.class, () -> new GeoPoint(Double.NaN, 0, CoordinateSystem.GCJ02));
        assertEquals(CoordinateSystem.BD09LL, new GeoPoint(0, 0, CoordinateSystem.BD09LL).coordinateSystem);
    }

    @Test public void vendorErrorsRetainTheOriginalCodeAndStage() {
        LocationProblem failure = assertThrows(LocationProblem.class, () -> BaiduLocationResult.requireSuccess(505));
        assertEquals("authenticationFailed", failure.code);
        assertEquals("location", failure.stage);
        assertEquals(Integer.valueOf(505), failure.nativeCode);
        assertEquals("providerFailed", assertThrows(LocationProblem.class, () -> BaiduLocationResult.requireSuccess(63)).code);
        assertTrue(BaiduLocationResult.temporarilyUnavailable(62));
        assertTrue(BaiduLocationResult.temporarilyUnavailable(63));
        assertTrue(BaiduLocationResult.temporarilyUnavailable(167));
        assertEquals("permissionDenied", assertThrows(LocationProblem.class, () -> BaiduLocationResult.requireSuccess(70)).code);
        assertEquals("servicesDisabled", assertThrows(LocationProblem.class, () -> BaiduLocationResult.requireSuccess(69)).code);
        assertFalse(BaiduLocationResult.temporarilyUnavailable(505));
        BaiduLocationResult.requireSuccess(BDLocation.TypeCacheLocation);
    }

    @Test public void oneShotAndWatchOwnIndependentLifetimes() {
        int[] stops = {0}, singles = {0}, updates = {0}, deadlines = {0};
        FixRequests requests = new FixRequests(() -> stops[0]++);
        requests.add(1, true, listener(() -> singles[0]++, () -> fail()), () -> deadlines[0]++);
        requests.add(2, false, listener(() -> updates[0]++, () -> fail()), () -> {});
        requests.deliver(null);
        requests.deliver(null);
        assertEquals(1, singles[0]);
        assertEquals(2, updates[0]);
        assertEquals(1, deadlines[0]);
        assertEquals(0, stops[0]);
        requests.cancel(2);
        requests.cancel(2);
        assertEquals(1, stops[0]);
    }

    @Test public void retryInsideFailureStartsAfterPreviousProviderStopped() {
        int[] stops = {0}, failures = {0};
        FixRequests requests = new FixRequests(() -> stops[0]++);
        requests.add(1, true, listener(() -> fail(), () -> {
            assertEquals(1, stops[0]);
            failures[0]++;
            requests.add(3, true, listener(() -> {}, () -> fail()), () -> {});
        }), () -> {});
        requests.add(2, false, listener(() -> fail(), () -> failures[0]++), () -> {});
        requests.failAll(new LocationProblem("authenticationFailed", "location", 505, ""));
        assertEquals(2, failures[0]);
        requests.deliver(null);
        assertEquals(2, stops[0]);
    }

    @Test public void aDeadlineOnlyEndsItsOwnRequest() {
        int[] failures = {0}, updates = {0}, stops = {0};
        FixRequests requests = new FixRequests(() -> stops[0]++);
        requests.add(1, true, listener(() -> fail(), () -> failures[0]++), () -> {});
        requests.add(2, false, listener(() -> updates[0]++, () -> fail()), () -> {});
        requests.expire(1);
        requests.expire(1);
        requests.deliver(null);
        assertEquals(1, failures[0]);
        assertEquals(1, updates[0]);
        assertEquals(0, stops[0]);
    }

    @Test public void rejectedFirstCoordinateWaitsForAUsableFixWithinEachDeadline() {
        FixRequests requests = new FixRequests(() -> {});
        LocationProblem outside = new LocationProblem("coordinateSystemUnavailable", "location", 161, "Outside coverage");
        List<LocationProblem> failures = new ArrayList<>();
        int[] delivered = {0};
        FixRequests.Listener observer = new FixRequests.Listener() {
            public void fix(LocationFix fix) { delivered[0]++; }
            public void failed(LocationProblem problem) { failures.add(problem); }
        };
        requests.add(1, true, observer, () -> {});
        requests.add(2, false, observer, () -> {});
        requests.rejectSample(outside, true);
        assertTrue(failures.isEmpty());
        requests.add(3, true, observer, () -> {});
        requests.expire(1);
        requests.expire(3);
        assertSame(outside, failures.get(0));
        assertEquals("timeout", failures.get(1).code);
        requests.deliver(null);
        requests.expire(2);
        assertEquals(1, delivered[0]);
        requests.rejectSample(new LocationProblem("providerFailed", "location", 63, "Network unavailable"), false);
        requests.deliver(null);
        assertEquals(2, delivered[0]);
        requests.rejectSample(outside, true);
        assertEquals(3, failures.size());
        assertSame(outside, failures.get(2));
    }

    @Test public void cancellingAnotherListenerInsideCallbackPreventsDelivery() {
        FixRequests requests = new FixRequests(() -> {});
        requests.add(1, true, listener(() -> requests.cancel(2), () -> fail()), () -> {});
        requests.add(2, false, listener(() -> fail(), () -> fail()), () -> {});
        requests.deliver(null);
    }

    private FixRequests.Listener listener(Runnable receive, Runnable error) {
        return new FixRequests.Listener() {
            public void fix(LocationFix fix) { receive.run(); }
            public void failed(LocationProblem problem) { error.run(); }
        };
    }
}

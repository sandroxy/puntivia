package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;
import org.junit.Test;
import static org.junit.Assert.*;

public final class LocationContractTest {
    private LocationFix fix(int where, String crs, boolean hasRadius, double radius, long sampledAt) {
        return BaiduLocationResult.decode(CoordinateSystem.GCJ02, 161, where, crs, 39.9, 116.4,
                hasRadius, radius, sampledAt, 2000);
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
        requests.fail(1, new LocationProblem("timeout", "firstFix", ""));
        requests.fail(1, new LocationProblem("timeout", "firstFix", ""));
        requests.deliver(null);
        assertEquals(1, failures[0]);
        assertEquals(1, updates[0]);
        assertEquals(0, stops[0]);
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

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.GeoPoint;
import org.junit.Test;
import static com.sandrox.puntivia.location.CoordinateSystem.GCJ02;
import static com.sandrox.puntivia.location.LocationDetails.Source.*;
import static org.junit.Assert.*;

public final class InspectorMapSamplesTest {
    private final InspectorMapSamples samples = new InspectorMapSamples();
    private final GeoPoint a = new GeoPoint(0, 0, GCJ02);
    private final GeoPoint b = new GeoPoint(0, 0.001, GCJ02);

    @Test public void returningMapDoesNotReviveAnOlderUntimedNetworkEstimate() {
        samples.beginWatch();
        assertTrue(samples.accept(1, null, WIFI, "b", b, 61.6));
        assertTrue(samples.accept(1, null, NETWORK, "a", a, 100.0));
        samples.beginWatch();
        assertFalse(samples.accept(2, null, NETWORK, "b", new GeoPoint(0, 0.001, GCJ02), 61.6));
        assertFalse(samples.accept(2, null, NETWORK, "b", b, 61.6));
        assertTrue(samples.accept(2, null, NETWORK, "new", b, 61.6));
        assertTrue(samples.accept(2, null, WIFI, "b", a, 61.6));
        samples.clear();
        samples.beginWatch();
        assertTrue(samples.accept(3, null, NETWORK, "new", b, 61.6));
    }

    @Test public void aNewMeasurementOrUnknownIdentityPassesRegardlessOfDistanceOrQuality() {
        samples.beginWatch();
        assertTrue(samples.accept(1, null, GNSS, "gps", a, 125.0));
        assertTrue(samples.accept(1, null, WIFI, "wifi", b, 90.0));
        assertTrue(samples.accept(1, null, GNSS, "gps", a, 125.0));
        samples.beginWatch();
        assertTrue(samples.accept(2, null, GNSS, "gps", a, 125.0));
        assertTrue(samples.accept(2, null, NETWORK, null, b, 90.0));
        assertTrue(samples.accept(2, null, NETWORK, "wifi", b, 80.0));
        assertTrue(samples.accept(2, null, NETWORK, "wifi", b, 80.0));
    }

    @Test public void onlyComparableSamplingTimesCanRejectAnOlderFixOnResume() {
        samples.beginWatch();
        assertTrue(samples.accept(1, 50L, NETWORK, "x", a, 100.0));
        samples.beginWatch();
        assertFalse(samples.accept(2, 49L, GNSS, null, b, 5.0));
        assertFalse(samples.accept(2, 50L, NETWORK, "x", a, 100.0));
        assertTrue(samples.accept(2, 51L, NETWORK, "x", a, 100.0));
        assertTrue(samples.accept(2, null, UNKNOWN, null, b, null));
    }
}

package com.sandrox.puntivia.location;

import org.junit.Test;
import static org.junit.Assert.*;

public final class CoordinateTransformsTest {
    @Test public void allDirectionsPreserveOriginalPointsWithoutRounding() {
        for (double longitude = 100; longitude <= 125; longitude += .5) {
            for (double latitude = 20; latitude <= 45; latitude += .5) {
                GeoPoint original = new GeoPoint(latitude, longitude, CoordinateSystem.WGS84);
                for (CoordinateSystem source : CoordinateSystem.values()) {
                    GeoPoint input = CoordinateTransforms.convert(original, source, CoordinateTransforms.Region.DOMESTIC);
                    for (CoordinateSystem target : CoordinateSystem.values()) {
                        GeoPoint converted = CoordinateTransforms.convert(input, target, CoordinateTransforms.Region.DOMESTIC);
                        GeoPoint restored = CoordinateTransforms.convert(converted, source, CoordinateTransforms.Region.DOMESTIC);
                        assertTrue("Round trip exceeds one millimetre", input.distanceTo(restored) < .001);
                    }
                }
                assertEquals(longitude, original.longitude, 0);
                assertEquals(latitude, original.latitude, 0);
            }
        }
    }
    @Test public void overseasNeverBecomesAnUnchangedPointWithAnotherLabel() {
        for (GeoPoint point : new GeoPoint[]{new GeoPoint(35.68124,139.76712,CoordinateSystem.WGS84),
                new GeoPoint(21.0285,105.8542,CoordinateSystem.WGS84)}) {
            assertSame(point, CoordinateTransforms.convert(point, CoordinateSystem.WGS84, CoordinateTransforms.Region.OVERSEAS));
            assertEquals("coordinateSystemUnavailable", assertThrows(LocationProblem.class,
                    () -> CoordinateTransforms.convert(point, CoordinateSystem.BD09LL, CoordinateTransforms.Region.OVERSEAS)).code);
        }
    }
    @Test public void mercatorUsesMetresAndRejectsSilentClampingOrWrongDatum() {
        for (double latitude : new double[]{-74,-60,-45,-30,-15,0,15,30,45,60,74}) {
            GeoPoint original = new GeoPoint(latitude, 121.48, CoordinateSystem.BD09LL);
            BaiduMercator.Point projected = BaiduMercator.project(original);
            assertTrue(Math.abs(projected.easting) > 1_000_000);
            assertTrue(original.distanceTo(BaiduMercator.unproject(projected)) < .2);
        }
        assertThrows(LocationProblem.class, () -> BaiduMercator.project(new GeoPoint(80,120,CoordinateSystem.BD09LL)));
        assertThrows(LocationProblem.class, () -> BaiduMercator.project(new GeoPoint(30,120,CoordinateSystem.GCJ02)));
        BaiduMercator.Point limit = BaiduMercator.project(new GeoPoint(74, 120, CoordinateSystem.BD09LL));
        assertThrows(LocationProblem.class, () -> BaiduMercator.unproject(new BaiduMercator.Point(limit.easting, limit.northing + 1)));
    }
}

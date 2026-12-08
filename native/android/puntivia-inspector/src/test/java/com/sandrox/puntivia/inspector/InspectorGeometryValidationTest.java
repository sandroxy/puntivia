package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.CoordinateSystem;
import com.sandrox.puntivia.location.GeoPoint;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorGeometryValidationTest {
    private List<GeoPoint> points(double... xy) {
        List<GeoPoint> result = new ArrayList<>();
        for (int i = 0; i < xy.length; i += 2)
            result.add(new GeoPoint(xy[i + 1], xy[i], CoordinateSystem.GCJ02));
        return result;
    }

    @Test public void orderedConcaveBoundaryIsValidInEitherDirection() {
        List<GeoPoint> boundary = points(0,0, 4,0, 4,4, 0,4, 2,2);
        assertTrue(InspectorGeometryValidation.valid(boundary, true));
        assertEquals(2, boundary.get(4).longitude, 0);
        Collections.reverse(boundary);
        assertTrue(InspectorGeometryValidation.valid(boundary, true));
        assertTrue(InspectorGeometryValidation.valid(points(0,0, 2,0, 4,0, 4,4, 0,4), true));
    }

    @Test public void rejectsDegenerateCrossingAndTouchingBoundariesWithoutRepairingThem() {
        for (List<GeoPoint> boundary : Arrays.asList(
                points(), points(0,0), points(0,0, 1,1),
                points(0,0, 1,1, 2,2),
                points(0,0, 4,4, 0,3, 4,0),
                points(0,0, 4,0, 4,4, 2,0, 0,4),
                points(0,0, 4,0, 4,0, 4,4, 0,4),
                points(0,0, 4,0, 4,4, 0,4, 0,0))) {
            int count = boundary.size();
            assertFalse(InspectorGeometryValidation.valid(boundary, true));
            assertEquals(count, boundary.size());
        }
    }

    @Test public void openLinesMayCrossAndBoundaryCanCrossTheDateline() {
        assertTrue(InspectorGeometryValidation.valid(points(0,0, 4,4, 0,3, 4,0), false));
        assertFalse(InspectorGeometryValidation.valid(points(0,0, 0,0), false));
        assertTrue(InspectorGeometryValidation.valid(points(179,0, -179,0, -179,2, 179,2), true));
        List<GeoPoint> mixed = points(0,0, 1,1);
        mixed.set(1, new GeoPoint(1, 1, CoordinateSystem.WGS84));
        assertFalse(InspectorGeometryValidation.valid(mixed, false));
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorCoordinateTextTest {
    @Test public void copiedCoordinatesRoundTripInLongitudeFirstOrder() {
        GeoPoint point = InspectorCoordinateText.parse(" 121.4737，31.2304 ", CoordinateSystem.GCJ02);
        assertEquals(121.4737, point.longitude, 0);
        assertEquals(31.2304, point.latitude, 0);
        assertEquals("121.47370000,31.23040000", InspectorCoordinateText.format(point));
        assertEquals(point.latitude, InspectorCoordinateText.parse(InspectorCoordinateText.format(point), point.coordinateSystem).latitude, 0);
        for (String invalid : new String[]{"", "121,", "121,31,20", "31,121", "181,31", "NaN,31", "121,Infinity"})
            assertThrows(invalid, IllegalArgumentException.class, () -> InspectorCoordinateText.parse(invalid, CoordinateSystem.GCJ02));
    }
}

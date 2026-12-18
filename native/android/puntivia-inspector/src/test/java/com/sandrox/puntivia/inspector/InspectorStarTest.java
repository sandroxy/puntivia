package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorStarTest {
    @Test public void oldPointsStayVisibleAndReferenceRingsNeverBecomeCircleGeometry() throws Exception {
        InspectorPlace center = new InspectorPlace(new GeoPoint(31, 121, CoordinateSystem.GCJ02));
        InspectorStars.Item saved = new InspectorStars.Item("station", "Station", 0, Collections.singletonList(center));
        org.json.JSONObject old = new org.json.JSONObject(saved.json());
        old.remove("display");
        assertEquals(InspectorObjectDisplay.DEFAULT, InspectorStars.Item.read(old.toString()).display);
        InspectorObjectDisplay display = new InspectorObjectDisplay(false, 100, true).toggleHidden();
        InspectorStars.Item restored = InspectorStars.Item.read(saved.withDisplay(display).json());
        assertEquals(0, restored.kind);
        assertNull(restored.radiusMeters);
        assertEquals(display, restored.display);
        assertTrue(restored.display.hidden);
        assertTrue(restored.display.rangeEnabled);
        InspectorStars.Item disabled = restored.withDisplay(new InspectorObjectDisplay(false, 100, false));
        assertEquals(Integer.valueOf(100), InspectorStars.Item.read(disabled.json()).display.rangeMeters);
        assertThrows(IllegalArgumentException.class, () -> new InspectorObjectDisplay(false, null, true));
        assertThrows(IllegalArgumentException.class, () -> new InspectorObjectDisplay(false, 0, true));
    }

    @Test public void circleRoundTripKeepsRadiusAndRegionIdentity() throws Exception {
        InspectorPlace center=new InspectorPlace(new GeoPoint(31,121,CoordinateSystem.GCJ02));
        InspectorStars.Item circle=new InspectorStars.Item("saved-circle","Park",3,Arrays.asList(center),125.5,"region-a");
        InspectorStars.Item restored=InspectorStars.Item.read(circle.json());
        assertEquals(3,restored.kind);assertEquals(Double.valueOf(125.5),restored.radiusMeters);assertEquals("region-a",restored.regionId);
        assertEquals(1,restored.points.size());
        assertThrows(IllegalArgumentException.class,()->new InspectorStars.Item("bad","",3,Arrays.asList(center),null,null));
        assertThrows(IllegalArgumentException.class,()->new InspectorStars.Item("bad","",3,Arrays.asList(center),Double.NaN,null));
    }
    @Test public void listSeparatesAxesWithoutChangingStoredCoordinatesOrPickerValues() {
        InspectorPlace point = new InspectorPlace(new GeoPoint(-31.125, -121.5, CoordinateSystem.GCJ02));
        String axes = "121.50000000°W\n31.12500000°S";
        InspectorStars.Item named = new InspectorStars.Item("star", "Harbor", 0, Arrays.asList(point));
        assertEquals("Harbor", named.listTitle());
        assertEquals(axes + "\nGCJ-02", named.listDetail());
        InspectorStars.Item unnamed = new InspectorStars.Item("raw", "", 0, Arrays.asList(point));
        assertEquals(axes, unnamed.listTitle());
        assertEquals("-121.50000000,-31.12500000", unnamed.title());
    }
    @Test public void listUsesAddressOnceAndKeepsCoordinatesAvailableWithoutAnAddress() {
        GeoPoint coordinate = new GeoPoint(31, 121, CoordinateSystem.GCJ02);
        InspectorPlace address = new InspectorPlace(coordinate, "", "Address", "");
        assertEquals("", new InspectorStars.Item("address", "", 0, Arrays.asList(address)).listDetail());
        assertEquals("Address", new InspectorStars.Item("alias", "Home", 0, Arrays.asList(address)).listDetail());
        InspectorPlace missing = new InspectorPlace(coordinate);
        assertEquals("GCJ-02", new InspectorStars.Item("unnamed", "", 0, Arrays.asList(missing)).listDetail());
        assertTrue(new InspectorStars.Item("named", "Home", 0, Arrays.asList(missing)).listDetail().contains("121"));
    }
    @Test public void persistenceKeepsTaggedCoordinatesReadableNamesAndAllGeometryKinds() throws Exception {
        List<InspectorPlace> points = new ArrayList<>();
        for (CoordinateSystem system : CoordinateSystem.values())
            points.add(new InspectorPlace(new GeoPoint(31.234567891234, 121.456789012345, system), "Name", "Address", "uid"));
        for (int kind = 0; kind < 3; kind++) {
            InspectorStars.Item item = new InspectorStars.Item("local-id", "Shape", kind, points.subList(0, kind + 1));
            InspectorStars.Item read = InspectorStars.Item.read(item.json());
            assertEquals(item.id, read.id); assertEquals(kind, read.kind); assertEquals("Shape", read.title());
            for (int i = 0; i < read.points.size(); i++) {
                assertEquals(points.get(i).point.coordinateSystem, read.points.get(i).point.coordinateSystem);
                assertEquals(points.get(i).point.latitude, read.points.get(i).point.latitude, 0);
                assertEquals(points.get(i).point.longitude, read.points.get(i).point.longitude, 0);
                assertEquals("Address", read.points.get(i).detail());
            }
        }
        assertThrows(IllegalArgumentException.class, () -> new InspectorStars.Item("bad", "", 2, points.subList(0, 1)));
        org.json.JSONObject invalid = points.get(0).json().put("system", "unknown");
        assertThrows(org.json.JSONException.class, () -> InspectorPlace.read(invalid));
    }
}

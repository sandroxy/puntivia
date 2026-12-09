package com.sandrox.puntivia.inspector;

import com.baidu.mapapi.search.geocode.ReverseGeoCodeResult;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorAddressTest {
    private final InspectorAddress address = new InspectorAddress();
    private final GeoPoint first = new GeoPoint(31,121,CoordinateSystem.GCJ02);
    private final GeoPoint far = new GeoPoint(31.01,121,CoordinateSystem.GCJ02);
    private PuntiviaGeocoder.Listener reply;
    private int calls, closed;
    private void update(GeoPoint point, boolean device, String known, long now) {
        address.update(point,device,known,now,listener -> { calls++; reply=listener; return () -> closed++; },() -> {});
    }
    private PlaceAddress value(String line) throws Exception {
        ReverseGeoCodeResult result = new ReverseGeoCodeResult(); result.setAddress(line);
        java.lang.reflect.Constructor<PlaceAddress> constructor = PlaceAddress.class.getDeclaredConstructor(ReverseGeoCodeResult.class);
        constructor.setAccessible(true); return constructor.newInstance(result);
    }
    @Test public void cooldownDoesNotPretendToQueryOrReuseAnUnrelatedAddress() throws Exception {
        update(first,true,null,0); reply.onAddress(value("First address"));
        update(new GeoPoint(31.00001,121,CoordinateSystem.GCJ02),true,null,1000);
        assertEquals("First address",address.address); assertEquals(1,calls);
        update(far,true,null,2000);
        assertEquals(InspectorAddress.State.WAITING,address.state); assertNull(address.address); assertNull(address.result);
        update(far,true,null,30000); assertEquals(2,calls); assertEquals(InspectorAddress.State.QUERYING,address.state);
        reply.onAddress(value("New address")); assertEquals("New address",address.address);
    }
    @Test public void knownAddressCancelsQueryAndRejectsLateCallbacks() throws Exception {
        update(first,true,null,0); PuntiviaGeocoder.Listener old=reply;
        update(first,true,"Sample address",10);
        assertEquals(1,closed); assertEquals(InspectorAddress.State.AVAILABLE,address.state);
        old.onAddress(value("Old lookup")); assertEquals("Sample address",address.address);
        update(far,true,"Moved sample",20); assertEquals("Moved sample",address.address); assertEquals(1,calls);
    }
    @Test public void equalityIncludesCoordinateSystemAndFailureNeedsExplicitRetry() {
        update(first,false,null,0);
        update(new GeoPoint(31,121,CoordinateSystem.GCJ02),false,null,1); assertEquals(1,calls);
        PuntiviaGeocoder.Listener old=reply;
        update(new GeoPoint(31,121,CoordinateSystem.BD09LL),false,null,2); assertEquals(2,calls);
        old.onError(new LocationProblem("late","test","late")); assertFalse(address.failed());
        reply.onError(new LocationProblem("failed","test","failed")); assertTrue(address.failed());
        update(new GeoPoint(31,121,CoordinateSystem.BD09LL),false,null,3); assertEquals(2,calls);
        address.clear(); update(first,false,null,4); assertEquals(3,calls);
    }
    @Test public void suspensionKeepsResolvedAddressesAndReleasesUnfinishedQueries() throws Exception {
        update(first,false,null,0); reply.onAddress(value("Resolved")); address.pause();
        update(first,false,null,1); assertEquals(1,calls); assertEquals("Resolved",address.address);
        update(far,false,null,2); PuntiviaGeocoder.Listener old=reply; address.pause();
        old.onAddress(value("Late")); assertEquals(InspectorAddress.State.WAITING,address.state);
        update(far,false,null,3); assertEquals(3,calls); assertEquals(InspectorAddress.State.QUERYING,address.state);
    }
    @Test public void immediateCompletionReleasesTheHandle() throws Exception {
        PlaceAddress result=value("Immediate");
        address.update(first,false,null,0,listener -> { listener.onAddress(result); return () -> closed++; },() -> {});
        assertEquals(InspectorAddress.State.AVAILABLE,address.state); assertEquals(1,closed);
        address.clear(); assertEquals(1,closed);
    }
}

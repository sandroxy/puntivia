package com.sandrox.puntivia.location;

import android.os.Bundle;
import com.baidu.location.BDLocation;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28, instrumentedPackages = "com.baidu.location")
public final class BaiduLocationSnapshotTest {
    @Test public void altitudePresenceComesFromTheNativeSampleIncludingMeasuredZero() {
        BDLocation sample = new BDLocation();
        assertFalse(sample.hasAltitude()); assertNull(LocationDetails.from(sample).altitudeMeters);
        sample.setAltitude(0);
        assertTrue(sample.hasAltitude()); assertEquals(0.0,LocationDetails.from(sample).altitudeMeters,0);
        sample.setAltitude(12.5); assertEquals(12.5,LocationDetails.from(sample).altitudeMeters,0);
    }

    @Test public void snapshotPreservesDistinctIndoorNetworkAndSupportStates() {
        BDLocation source = new BDLocation();
        source.setIndoorLocationSurpport(1);
        source.setIndoorNetworkState(2);
        source.setLocationID("fixture");
        BDLocation snapshot = BaiduLocationSnapshot.copy(source);
        assertEquals(1, snapshot.getIndoorLocationSurpport());
        assertEquals(2, snapshot.getIndoorNetworkState());
        assertEquals("fixture", snapshot.getLocationID());
    }

    @Test public void structuredExtrasAndComparisonCannotMutatePublishedSupplement() {
        BDLocation source = new BDLocation();
        Bundle nested = new Bundle(); nested.putIntArray("values", new int[] {3, 5});
        Bundle extras = new Bundle(); extras.putBundle("nested", nested);
        source.setExtrainfo(extras);
        source.setMockGnssStrategy(1);
        source.setDisToRealLocation(0);
        BDLocation comparison = new BDLocation(); comparison.setLatitude(39.9); comparison.setLongitude(116.4);
        comparison.setIndoorNetworkState(2);
        source.setReallLocation(comparison);
        LocationSupplement supplement = new LocationSupplement(source);
        nested.getIntArray("values")[0] = 99;
        comparison.setLatitude(0);
        Bundle firstRead = supplement.nativeExtras();
        assertEquals(3, firstRead.getBundle("nested").getIntArray("values")[0]);
        firstRead.getBundle("nested").getIntArray("values")[0] = 66;
        assertEquals(3, supplement.nativeExtras().getBundle("nested").getIntArray("values")[0]);
        assertEquals(39.9, supplement.realLocation().getLatitude(), 0);
        assertEquals(2, supplement.realLocation().getIndoorNetworkState());
        assertEquals(0, supplement.distanceToRealLocationMeters, 0);
        assertNull(new LocationSupplement(new BDLocation()).distanceToRealLocationMeters);
    }
}

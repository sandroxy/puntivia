package com.sandrox.puntivia.location;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.sandrox.puntivia.location.BaiduLocationSettings.Option.*;
import static com.sandrox.puntivia.location.PuntiviaLocation.RecoveryAction.*;

public final class LocationSettingsTest {
    @Test public void optionsValidateBeforeChangingTheProfile() {
        BaiduLocationSettings initial = BaiduLocationSettings.initial();
        BaiduLocationSettings edited = initial.with(WIFI_CACHE_MS, "20000");
        assertFalse(initial.overrides(WIFI_CACHE_MS));
        assertTrue(edited.overrides(WIFI_CACHE_MS));
        assertFalse(edited.with(WIFI_CACHE_MS, null).overrides(WIFI_CACHE_MS));
        assertThrows(IllegalArgumentException.class, () -> initial.with(WIFI_CACHE_MS, "9999"));
        assertThrows(IllegalArgumentException.class, () -> initial.with(MODE, "accurate-first"));
        assertTrue(PROXY_PASSWORD.isPrivate());
        assertNull(SCAN_MS.initial(true));
        assertNull(SCAN_MS.initial(false));
        assertNull(initial.arguments(false).get(WIFI_CACHE_MS));
        assertEquals("0", initial.with(SCAN_MS, "0").arguments(false).get(SCAN_MS));
        assertFalse(initial.followingSdk(FIRST_FIX).arguments(false).containsKey(FIRST_FIX));
        assertEquals("ACCURACY_IN_FIRST_LOC", initial.followingSdk(FIRST_FIX).with(FIRST_FIX, null).arguments(false).get(FIRST_FIX));
    }
    @Test public void freshCoarseFixRetainsItsProviderTypeAndEstimate() {
        int raw = com.baidu.location.BDLocation.TypeCoarseLocation;
        BaiduLocationResult.requireSuccess(raw);
        LocationDetails details = new LocationDetails(raw, null, 0, null, 0, 0);
        LocationFix fix = BaiduLocationResult.decode(CoordinateSystem.GCJ02, raw,
                com.baidu.location.BDLocation.LOCATION_WHERE_IN_CN, "gcj02", 30, 120, true, 351, 1300, 1400, details);
        assertEquals(Integer.valueOf(160), fix.providerCode);
        assertEquals(351, fix.horizontalAccuracyMeters, 0);
        assertEquals(LocationDetails.Source.UNKNOWN, fix.details.source);
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(raw, 1300L, null, 0));
        assertEquals("sampleOutOfOrder", order.record(raw, 1200L, null, 0));
    }

    @Test public void legacyRecoveryOnlyActsOnWatchSilenceWhenSelected() {
        assertEquals(NONE, PuntiviaLocation.RecoveryPolicy.PASSIVE.action(90000));
        PuntiviaLocation.RecoveryPolicy legacy = PuntiviaLocation.RecoveryPolicy.LEGACY_WATCHDOG;
        assertEquals(NONE, legacy.action(14999));
        assertEquals(REQUEST, legacy.action(15000));
        assertEquals(REQUEST, legacy.action(44999));
        assertEquals(RESTART, legacy.action(45000));
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.BaiduLocationSettings;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorLocationConfigurationTest {
    @Test public void everySharedArgumentMatchesAcrossInitialDefaultAndEditedRequests() {
        for (BaiduLocationSettings shared : new BaiduLocationSettings[]{
                BaiduLocationSettings.initial(), BaiduLocationSettings.vendorDefaults(),
                BaiduLocationSettings.initial().with(Option.SCAN_MS, "3000").with(Option.ADDRESS, "true"),
                BaiduLocationSettings.initial().followingSdk(Option.GNSS_NOTIFY),
                BaiduLocationSettings.vendorDefaults().with(Option.GNSS_NOTIFY, "true")}) {
            Map<Option, String> once = new EnumMap<>(InspectorLocationConfiguration.settings(shared, true).arguments(true));
            Map<Option, String> watch = new EnumMap<>(InspectorLocationConfiguration.settings(shared, false).arguments(false));
            assertEquals("true", once.remove(Option.ONCE));
            assertEquals("false", watch.remove(Option.ONCE));
            assertEquals(watch, once);
        }
    }

    @Test public void requestMappingDoesNotMutateTheDraftOrRestoreAnOmittedValue() {
        BaiduLocationSettings shared = BaiduLocationSettings.initial().followingSdk(Option.GNSS_NOTIFY);
        Map<Option, String> before = new EnumMap<>(shared.arguments(false));
        assertFalse(InspectorLocationConfiguration.settings(shared, true).arguments(true).containsKey(Option.GNSS_NOTIFY));
        assertEquals(before, shared.arguments(false));
        assertTrue(shared.followsSdk(Option.GNSS_NOTIFY));
    }
}

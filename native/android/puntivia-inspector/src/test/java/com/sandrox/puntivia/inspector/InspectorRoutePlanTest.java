package com.sandrox.puntivia.inspector;

import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorRoutePlanTest {
    @Test public void onlyMatchingStandaloneDistancesAreRedundant() {
        java.util.function.DoubleFunction<String> format = value -> String.format(java.util.Locale.ROOT, value >= 1000 ? "%.1f km" : "%.0f m", value >= 1000 ? value / 1000 : value);
        assertTrue(InspectorRoutePlan.isDistanceOnly("步行587米", 587, format));
        assertTrue(InspectorRoutePlan.isDistanceOnly("骑行 1.2 公里。", 1200, format));
        assertTrue(InspectorRoutePlan.isDistanceOnly("Walk 587 metres.", 587, format));
        assertTrue(InspectorRoutePlan.isDistanceOnly("Driving 1.2 km", 1200, format));
        assertTrue(InspectorRoutePlan.isDistanceOnly("步行1.1公里", 1096, format));
        assertFalse(InspectorRoutePlan.isDistanceOnly("步行1.2公里", 1096, format));
        for (String instruction : new String[]{"步行约587米", "步行587米到2号出口", "沿站内通道步行587米", "向北骑行587米", "向右转后行驶587米", "步行588米", ""})
            assertFalse(instruction, InspectorRoutePlan.isDistanceOnly(instruction, 587, format));
    }
}

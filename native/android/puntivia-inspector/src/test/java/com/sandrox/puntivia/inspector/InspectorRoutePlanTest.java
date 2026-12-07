package com.sandrox.puntivia.inspector;

import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorRoutePlanTest {
    @Test public void structuredDistanceDoesNotDuplicateTheInstruction() {
        for (String value : new String[]{"步行20米", "步行约20米", "骑行 1.2 公里。", "Walk 20 metres.", "Driving 1.2 km"})
            assertEquals(value, "", InspectorRoutePlan.instructionDetail(value));
        assertEquals("到2号出口", InspectorRoutePlan.instructionDetail("步行20米到2号出口"));
        assertEquals("沿站内通道", InspectorRoutePlan.instructionDetail("沿站内通道步行351米"));
        assertEquals("向北", InspectorRoutePlan.instructionDetail("向北骑行587米"));
        assertEquals("向右转后", InspectorRoutePlan.instructionDetail("向右转后行驶587米"));
        assertEquals("从2号出口进入7号线", InspectorRoutePlan.instructionDetail("从2号出口进入7号线"));
    }
    @Test public void ambiguousInstructionsKeepTheirOwnDistances() {
        assertNull(InspectorRoutePlan.instructionDetail("步行20米后右转，再步行30米"));
        assertNull(InspectorRoutePlan.instructionDetail("站内通道长度351米"));
    }
}

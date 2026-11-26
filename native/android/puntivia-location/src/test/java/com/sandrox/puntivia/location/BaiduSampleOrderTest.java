package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;
import org.junit.Test;
import static org.junit.Assert.*;

public class BaiduSampleOrderTest {
    private static final int NETWORK = BDLocation.TypeNetWorkLocation;
    private static final int GPS = BDLocation.TypeGpsLocation;
    private static final String EARLY = "2026-11-26 14:58:03";
    private static final String CURRENT = "2026-11-26 14:58:12";

    @Test public void delayedNetworkReplayCannotReplaceNewerFixFromSameSession() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, null, EARLY));
        assertNull(order.record(NETWORK, null, CURRENT));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, EARLY));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, null, CURRENT));
        assertNull(order.record(NETWORK, null, "2026-11-26 14:58:24"));
        assertNull(order.record(NETWORK, null, "2026-11-26 14:58:30"));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, "2026-11-26 14:58:24"));
        assertNull(new BaiduSampleOrder().record(NETWORK, null, EARLY));
    }

    @Test public void finerProviderClockCanResolveDistinctSamplesWithinASecond() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, 5000L, CURRENT));
        assertNull(order.record(NETWORK, 5100L, CURRENT));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, 5100L, CURRENT));
        assertEquals("sampleOutOfOrder", order.record(GPS, 5099L, null));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, 5150L, EARLY));
        assertNull(order.record(GPS, 5110L, EARLY));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, null, CURRENT));
    }

    @Test public void unidentifiedClocksDoNotSuppressFixesOrResetNetworkOrdering() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, null, CURRENT));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, 5100L, CURRENT));
        assertNull(order.record(GPS, null, EARLY));
        assertNull(order.record(NETWORK, null, null));
        assertNull(order.record(NETWORK, null, "2026-11-99 14:58:00"));
        assertNull(order.record(NETWORK, null, "unavailable"));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, EARLY));
    }
}

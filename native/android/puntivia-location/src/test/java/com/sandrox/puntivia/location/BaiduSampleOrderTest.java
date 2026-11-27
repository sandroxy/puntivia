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
        assertNull(order.record(NETWORK, null, EARLY, 0));
        assertNull(order.record(NETWORK, null, CURRENT, 0));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, EARLY, 0));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, null, CURRENT, 0));
        assertNull(order.record(NETWORK, null, "2026-11-26 14:58:24", 0));
        assertNull(order.record(NETWORK, null, "2026-11-26 14:58:30", 0));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, "2026-11-26 14:58:24", 0));
        assertNull(new BaiduSampleOrder().record(NETWORK, null, EARLY, 0));
    }

    @Test public void finerProviderClockCanResolveDistinctSamplesWithinASecond() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, 5000L, CURRENT, 0));
        assertNull(order.record(NETWORK, 5100L, CURRENT, 0));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, 5100L, CURRENT, 0));
        assertEquals("sampleOutOfOrder", order.record(GPS, 5099L, null, 0));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, 5150L, EARLY, 0));
        assertNull(order.record(GPS, 5110L, EARLY, 0));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, null, CURRENT, 0));
    }

    @Test public void unidentifiedClocksDoNotSuppressFixesOrResetNetworkOrdering() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, null, CURRENT, 0));
        assertEquals("sampleTimeRepeated", order.record(NETWORK, 5100L, CURRENT, 0));
        assertNull(order.record(GPS, null, EARLY, 0));
        assertNull(order.record(NETWORK, null, null, 0));
        assertNull(order.record(NETWORK, null, "2026-11-99 14:58:00", 0));
        assertNull(order.record(NETWORK, null, "unavailable", 0));
        assertEquals("sampleOutOfOrder", order.record(NETWORK, null, EARLY, 0));
    }

    @Test public void restampedWifiCannotDisplaceAnActiveNetworkFixOrAdvanceEitherClock() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertNull(order.record(NETWORK, null, "2026-11-27 09:21:03", 0));
        assertNull(order.record(NETWORK, null, "2026-11-27 09:21:44", 0));
        assertEquals("networkCacheReplay", order.record(NETWORK, null, "2026-11-27 09:21:45", 41));
        assertEquals("networkCacheReplay", order.record(NETWORK, 8200L, "2026-11-27 09:21:47", 43));
        assertNull(order.record(NETWORK, null, "2026-11-27 09:21:46", 0));
        assertNull(order.record(GPS, 8000L, null, 0));
    }

    @Test public void cacheAloneCannotCompleteAFreshRequest() {
        BaiduSampleOrder order = new BaiduSampleOrder();
        assertEquals("networkCacheReplay", order.record(NETWORK, null, null, 23));
        assertNull(order.record(NETWORK, null, CURRENT, 0));
    }
}

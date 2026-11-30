package com.sandrox.puntivia.location;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class ProviderObservationStreamTest {
    private ProviderObservation sample(int index, String outcome) {
        return new ProviderObservation(7, index, null, 10, outcome, LocationAccess.Permission.PRECISE, null);
    }
    @Test public void adjacentCallbacksAreDeliveredInOrderWithoutCoalescing() {
        List<Runnable> pending = new ArrayList<>(); List<String> received = new ArrayList<>();
        ProviderObservationStream stream = new ProviderObservationStream(pending::add);
        Subscription handle = stream.observe((sample, config) -> received.add(sample.sequence + ":" + sample.outcome));
        stream.publish(sample(1, "fixAccepted"), null);
        stream.publish(sample(2, "sampleOutOfOrder"), null);
        stream.publish(sample(3, "fixAccepted"), null);
        assertTrue(received.isEmpty()); pending.forEach(Runnable::run);
        assertEquals(Arrays.asList("1:fixAccepted", "2:sampleOutOfOrder", "3:fixAccepted"), received);
        handle.close();
    }
    @Test public void cancellationAndWithdrawalSuppressQueuedDeliveries() {
        List<Runnable> pending = new ArrayList<>(); List<Integer> received = new ArrayList<>();
        ProviderObservationStream stream = new ProviderObservationStream(pending::add);
        Subscription cancelled = stream.observe((sample, config) -> fail("Cancelled observer"));
        Subscription retained = stream.observe((sample, config) -> received.add(sample.sequence));
        stream.publish(sample(1, "fixAccepted"), null);
        cancelled.close(); stream.invalidate();
        stream.publish(sample(2, "fixAccepted"), null);
        pending.forEach(Runnable::run);
        assertEquals(Arrays.asList(2), received); retained.close();
    }
    @Test public void configurationIsCapturedWithEachCallbackAndCannotBeMutated() {
        List<Runnable> pending = new ArrayList<>(); List<Boolean> profiles = new ArrayList<>();
        ProviderObservationStream stream = new ProviderObservationStream(pending::add);
        Subscription handle = stream.observe((sample, config) -> profiles.add(config.single));
        assertTrue(pending.isEmpty());
        java.util.Map<BaiduLocationSettings.Option,String> values = new java.util.LinkedHashMap<>();
        ProviderConfiguration single = new ProviderConfiguration(1, true, BaiduLocationSettings.initial(), CoordinateSystem.GCJ02, values, "fixture");
        ProviderConfiguration watch = new ProviderConfiguration(2, false, BaiduLocationSettings.initial(), CoordinateSystem.GCJ02, values, "fixture");
        stream.publish(sample(1, "fixAccepted"), single); stream.publish(sample(2, "fixAccepted"), watch);
        values.put(BaiduLocationSettings.Option.SCAN_MS, "1000");
        assertTrue(single.values.isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> single.values.put(BaiduLocationSettings.Option.SCAN_MS, "1000"));
        pending.forEach(Runnable::run); assertEquals(Arrays.asList(true, false), profiles); handle.close();
    }
}

package com.sandrox.puntivia.location;

import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28, instrumentedPackages = "com.baidu.location")
public final class ConsentLifecycleTest {
    @Test public void regrantFromCloseWaitsForCompleteWithdrawal() {
        PuntiviaLocation runtime = PuntiviaLocation.configure(RuntimeEnvironment.getApplication());
        List<Boolean> events = new ArrayList<>();
        Subscription observer = runtime.observeConsent(events::add);
        runtime.setConsent(true);
        List<Boolean> during = new ArrayList<>();
        Subscription release = runtime.onConsentWithdrawn(() -> {
            runtime.setConsent(true);
            during.add(runtime.hasConsent());
        });
        runtime.setConsent(false);
        release.close();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(java.util.Arrays.asList(false), during);
        assertTrue(runtime.hasConsent());
        assertEquals(java.util.Arrays.asList(true, false, true), events);
        observer.close();
        runtime.setConsent(false);
    }

    @Test public void finalRefusalInsideCleanupWinsWithoutReopening() {
        PuntiviaLocation runtime = PuntiviaLocation.configure(RuntimeEnvironment.getApplication());
        runtime.setConsent(true);
        int[] calls = {0};
        Subscription release = runtime.onConsentWithdrawn(() -> {
            if (++calls[0] == 1) {
                runtime.setConsent(true);
                runtime.setConsent(false);
            }
        });
        runtime.setConsent(false);
        release.close();
        assertFalse(runtime.hasConsent());
        assertEquals(1, calls[0]);
    }

    @Test public void aFailedReleaseDoesNotSkipOtherConsumersOrReopen() {
        PuntiviaLocation runtime = PuntiviaLocation.configure(RuntimeEnvironment.getApplication());
        runtime.setConsent(true);
        int[] calls = {0};
        RuntimeException failure = new IllegalStateException("fixture");
        Subscription a = runtime.onConsentWithdrawn(() -> { runtime.setConsent(true); throw failure; });
        Subscription b = runtime.onConsentWithdrawn(() -> calls[0]++);
        assertSame(failure, assertThrows(IllegalStateException.class, () -> runtime.setConsent(false)));
        assertEquals(1, calls[0]);
        assertFalse(runtime.hasConsent());
        a.close();
        b.close();
    }
}

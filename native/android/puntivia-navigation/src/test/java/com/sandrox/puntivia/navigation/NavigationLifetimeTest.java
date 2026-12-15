package com.sandrox.puntivia.navigation;

import android.app.Activity;
import android.os.Looper;
import com.sandrox.puntivia.location.LocationProblem;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class NavigationLifetimeTest {
    @Test public void releasingTheOwnerSilencesQueuedCallbacksAndDeadlines() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup();
             var other = Robolectric.buildActivity(Activity.class).setup()) {
            AtomicInteger closes = new AtomicInteger(), results = new AtomicInteger();
            NavigationLifetime[] lifetime = new NavigationLifetime[1];
            NavigationLifetime scope = lifetime[0] = new NavigationLifetime(controller.get(),
                    () -> { closes.incrementAndGet(); lifetime[0].close(); }, results::incrementAndGet);
            other.pause().stop().destroy();
            assertEquals(0,closes.get());
            scope.arm(5000);
            controller.pause().stop().destroy();
            assertEquals(1,closes.get());
            scope.post(results::incrementAndGet);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
            scope.close();
            assertEquals(0,results.get());
        }
    }

    @Test public void deadlinesDoNotRunDuringSelectionOrSurviveRearming() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            AtomicInteger fires = new AtomicInteger();
            NavigationLifetime scope = new NavigationLifetime(controller.get(), () -> fail("unexpected teardown"), fires::incrementAndGet);
            try {
                scope.arm(100);
                scope.disarm();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
                scope.arm(100);
                scope.arm(500);
                assertThrows(LocationProblem.class, () -> scope.arm(0));
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
                assertEquals(0, fires.get());
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
                assertEquals(1, fires.get());
            } finally { scope.close(); }
        }
    }

    @Test public void throwingListenerReleasesOnceAndPreservesBothFailures() {
        try (var controller = Robolectric.buildActivity(Activity.class).setup()) {
            NavigationLifetime[] lifetime = new NavigationLifetime[1];
            RuntimeException listener = new IllegalStateException(), cleanup = new IllegalArgumentException();
            NavigationLifetime scope = lifetime[0] = new NavigationLifetime(controller.get(),
                    () -> { lifetime[0].close(); throw cleanup; }, () -> fail("late timeout"));
            scope.arm(1);
            Throwable error = assertThrows(IllegalStateException.class, () -> scope.notifyHost(() -> { throw listener; }));
            assertSame(listener,error);
            assertArrayEquals(new Throwable[]{cleanup}, error.getSuppressed());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(5));
        }
    }
}

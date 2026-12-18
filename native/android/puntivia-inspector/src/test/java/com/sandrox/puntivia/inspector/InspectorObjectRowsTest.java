package com.sandrox.puntivia.inspector;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import com.sandrox.puntivia.location.CoordinateSystem;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.location.PuntiviaLocation;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, instrumentedPackages = "com.baidu.location.LocationClientOption")
public final class InspectorObjectRowsTest {
    public static final class Host extends PuntiviaInspectorActivity {
        @Override protected PuntiviaLocation provideRuntime() { return PuntiviaLocation.configure(this); }
        @Override protected boolean standaloneMap() { return true; }
    }

    @Test public void hidingAStarAndItsGroupKeepsTheSecondPageAndIndividualChoice() throws Exception {
        try (var lifecycle = Robolectric.buildActivity(Host.class).setup()) {
            Host host = lifecycle.get();
            AtomicReference<Exception> failure = new AtomicReference<>();
            AtomicInteger writes = new AtomicInteger();
            for (int index = 0; index < 55; index++) {
                InspectorPlace place = new InspectorPlace(new GeoPoint(31, 121 + index * .001, CoordinateSystem.GCJ02));
                host.stars().save(new InspectorStars.Item("point-" + index, "Point " + index, 0,
                        Collections.singletonList(place)), error -> {
                    if (error != null) failure.set(error);
                    writes.incrementAndGet();
                });
            }
            await(() -> writes.get() == 55);
            assertNull(failure.get());
            host.ui.tab[1].performClick();
            host.tools.open(InspectorTools.Page.STARS);
            View root = host.ui.root;
            await(() -> root.findViewWithTag("puntivia.starsMore") != null);
            assertTrue(root.findViewWithTag("puntivia.starsMore").performClick());
            await(() -> root.findViewWithTag("puntivia.star54") != null);
            View last = root.findViewWithTag("puntivia.star54");
            View eye = root.findViewWithTag("puntivia.starVisibility52");
            String original = eye.getContentDescription().toString();
            assertTrue(eye.performClick());
            await(() -> !original.contentEquals(eye.getContentDescription()));
            assertEquals(host.ui.s(R.string.pv_object_show), eye.getContentDescription());
            assertSame(last, root.findViewWithTag("puntivia.star54"));

            for (boolean hidden : new boolean[]{true, false}) {
                assertTrue(root.findViewWithTag("puntivia.objectLayers").performClick());
                Dialog dialog = ShadowDialog.getLatestDialog();
                android.widget.CompoundButton toggle = dialog.getWindow().getDecorView().findViewWithTag("puntivia.layer_stars");
                assertEquals(hidden, toggle.isChecked());
                toggle.performClick();
                assertEquals(!hidden, toggle.isChecked());
                dialog.dismiss();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertSame(eye, root.findViewWithTag("puntivia.starVisibility52"));
                assertSame(last, root.findViewWithTag("puntivia.star54"));
                assertEquals(host.ui.s(hidden ? R.string.pv_object_follow_layer : R.string.pv_object_show),
                        eye.getContentDescription());
            }
        }
    }

    private static void await(BooleanSupplier ready) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!ready.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(2);
        }
        assertTrue(ready.getAsBoolean());
    }
}

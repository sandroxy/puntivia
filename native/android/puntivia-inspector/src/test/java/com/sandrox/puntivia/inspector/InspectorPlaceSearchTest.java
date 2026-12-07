package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorPlaceSearchTest {
    public static final class Host extends PuntiviaInspectorActivity {
        protected PuntiviaLocation provideRuntime() { return null; }
    }
    private final GeoPoint first = new GeoPoint(31.2304, 121.4737, CoordinateSystem.GCJ02);
    private final GeoPoint moved = new GeoPoint(31.2560, 121.4270, CoordinateSystem.GCJ02);

    @Test public void pagesAndResumedReadingKeepTheSubmittedCentre() {
        InspectorPlaceSearch search = new InspectorPlaceSearch(new Host());
        assertSame(first, search.captureCenter(false, () -> first));
        search.close();
        assertSame(first, search.captureCenter(true, () -> { fail("Pagination must not resolve a moving location"); return moved; }));
        assertSame(moved, search.captureCenter(false, () -> moved));
        search.edited(false);
        assertThrows(LocationProblem.class, () -> search.captureCenter(true, () -> first));
    }
    @Test public void failedFreshSearchCannotReuseAnOldCentre() {
        InspectorPlaceSearch search = new InspectorPlaceSearch(new Host());
        search.captureCenter(false, () -> first);
        assertThrows(LocationProblem.class, () -> search.captureCenter(false, () -> {
            throw new LocationProblem("missingCoordinate", "test", "No current position");
        }));
        assertThrows(LocationProblem.class, () -> search.captureCenter(true, () -> moved));
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.Subscription;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorBackgroundDeliveryTest {
    private int starts, stops;
    private final InspectorBackgroundDelivery delivery = new InspectorBackgroundDelivery(() -> {
        starts++;
        return () -> stops++;
    });

    @Test public void joinsAndPausesDoNotToggleAnotherWatch() {
        Subscription first=delivery.join(problem -> assertNull(problem));
        delivery.ready(1);
        Subscription second=delivery.join(problem -> assertNull(problem));
        delivery.ready(1);
        first.close();
        first.close();
        assertEquals(0,stops);
        Subscription resumed=delivery.join(problem -> assertNull(problem));
        delivery.ready(1);
        second.close();
        assertEquals(1,starts);
        assertEquals(0,stops);
        resumed.close();
        assertEquals(1,stops);
    }

    @Test public void rebindsOnceInForegroundAndReportsLostServiceInBackground() {
        List<String> failures=new ArrayList<>();
        Subscription first=delivery.join(problem -> { if (problem!=null) failures.add(problem.code); });
        delivery.ready(3);
        delivery.ready(4);
        delivery.ready(4);
        assertEquals(2,starts);
        delivery.visibility(true);
        delivery.ready(5);
        assertEquals(Arrays.asList("foregroundRequired"),failures);
        assertEquals(2,stops);
        delivery.visibility(false);
        delivery.ready(5);
        first.close();
        assertEquals(2,starts);
    }

    @Test public void preparationMayBeCancelledOrRefusedWithoutTouchingAnotherClient() {
        List<String> failures=new ArrayList<>();
        InspectorBackgroundDelivery busy=new InspectorBackgroundDelivery(() -> {
            throw new LocationProblem("alreadyActive","background","Owned by host");
        });
        busy.join(problem -> fail("Cancelled caller notified")).close();
        busy.join(problem -> failures.add(problem.code));
        busy.ready(1);
        busy.ready(1);
        delivery.join(problem -> failures.add(problem.code));
        delivery.visibility(true);
        delivery.ready(2);
        assertEquals(Arrays.asList("alreadyActive","foregroundRequired"),failures);
        assertEquals(0,starts);
    }
}

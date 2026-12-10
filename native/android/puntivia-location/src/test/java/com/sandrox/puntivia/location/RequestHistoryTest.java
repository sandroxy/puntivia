package com.sandrox.puntivia.location;

import android.os.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public final class RequestHistoryTest {
    @Test public void immutableTransitionsIncludeFailureWithoutCallbacks(){
        RequestHistory history=new RequestHistory(new Handler(Looper.getMainLooper()));List<LocationRequestSnapshot> values=new ArrayList<>();
        Subscription handle=history.observe(values::add);history.open(1,true,1000,LocationRequestSnapshot.Origin.CALLER);history.bind(1,7,null);
        assertEquals(Collections.singletonList(1L),history.activeIDs(7));
        history.finish(1,LocationRequestSnapshot.State.FAILED,new LocationProblem("firstFixTimeout","firstFix","Timed out"));
        assertTrue(values.isEmpty());shadowOf(Looper.getMainLooper()).idle();assertEquals(3,values.size());
        assertEquals(LocationRequestSnapshot.State.WAITING,values.get(0).state);assertNull(values.get(0).endedAtMs);
        assertEquals(LocationRequestSnapshot.State.FAILED,values.get(2).state);assertEquals(0,values.get(2).callbackCount);assertTrue(history.activeIDs(7).isEmpty());handle.close();history.clear();
    }
    @Test public void cancellationAndConsentInvalidationSuppressPendingTransitions(){
        RequestHistory history=new RequestHistory(new Handler(Looper.getMainLooper()));List<Long> values=new ArrayList<>();
        Subscription closed=history.observe(v->fail("Closed observer")),retained=history.observe(v->values.add(v.id));
        history.open(1,true,1000,LocationRequestSnapshot.Origin.CALLER);closed.close();history.clear();history.open(2,false,1000,LocationRequestSnapshot.Origin.MAP);
        shadowOf(Looper.getMainLooper()).idle();assertEquals(Collections.singletonList(2L),values);retained.close();history.clear();
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorMapRequestsTest {
    private static final class Fixture implements InspectorMapRequests.Source, InspectorMapRequests.Listener {
        PuntiviaLocation.Listener watch;
        Consumer<PuntiviaLocation.Freshness> freshness;
        LocationProblem error;
        int opened, closed, fixes, stale;
        boolean immediateFailure;
        final InspectorMapRequests requests = new InspectorMapRequests(this, this);
        public Subscription watch(Consumer<PuntiviaLocation.Freshness> value, PuntiviaLocation.Listener reply) {
            opened++; freshness = value; watch = reply;
            if (immediateFailure) reply.onError(new LocationProblem("timeout", "firstFix", "No fix"));
            return () -> closed++;
        }
        public void onFix(LocationFix fix) { fixes++; }
        public void onError(LocationProblem problem) { error = problem; }
        public void onStale() { stale++; }
        public void onState() {}
    }
    @Test public void repeatedRecenterUsesCurrentFixWithoutInterruptingTheWatch() {
        Fixture f = new Fixture();
        f.requests.resume();
        assertFalse(f.requests.takeFocus(false));
        assertTrue(f.requests.takeFocus(true));
        assertFalse(f.requests.takeFocus(true));
        for (int i=0; i<4; i++) assertTrue(f.requests.recenter(true, i, 1000));
        assertFalse(f.requests.takeFocus(true));
        assertFalse(f.requests.waitingForCenter());
        assertEquals(1, f.opened); assertEquals(0, f.closed);
    }
    @Test public void staleWaitUsesOnlyNextFreshFixAndDoesNotExtendDeadline() {
        Fixture f = new Fixture();
        f.requests.resume();
        f.freshness.accept(PuntiviaLocation.Freshness.STALE);
        assertEquals(1, f.stale);
        assertFalse(f.requests.recenter(false, 10, 1000));
        assertFalse(f.requests.takeFocus(false));
        assertFalse(f.requests.recenter(false, 500, 1000));
        assertFalse(f.requests.expireCenter(1009));
        assertTrue(f.requests.expireCenter(1010));
        assertFalse(f.requests.takeFocus(true));
        assertFalse(f.requests.recenter(false, 1100, 1000));
        assertTrue(f.requests.takeFocus(true));
        assertFalse(f.requests.takeFocus(true));
        assertEquals(1, f.opened); assertEquals(0, f.closed);
    }
    @Test public void gestureAndExitCancelCameraAndRejectLateReplies() {
        Fixture f = new Fixture();
        assertFalse(f.requests.recenter(false, 0, 1000));
        f.requests.cancelFocus();
        assertFalse(f.requests.takeFocus(true));
        f.requests.recenter(false, 1, 1000);
        PuntiviaLocation.Listener old = f.watch;
        Consumer<PuntiviaLocation.Freshness> stale = f.freshness;
        f.requests.stop(); f.requests.resume();
        old.onFix(null); stale.accept(PuntiviaLocation.Freshness.STALE);
        assertEquals(1, f.closed); assertEquals(0, f.fixes); assertEquals(0, f.stale);
        assertFalse(f.requests.takeFocus(true));
        f.requests.resetCamera();
        assertTrue(f.requests.takeFocus(true));
    }
    @Test public void failureWaitsForExplicitRetryAndHandlesSynchronousCompletion() {
        Fixture f = new Fixture(); f.immediateFailure = true;
        assertFalse(f.requests.recenter(false, 0, 1000));
        assertFalse(f.requests.running()); assertFalse(f.requests.waitingForCenter());
        assertEquals("timeout", f.error.code);
        f.requests.resume();
        assertEquals(1, f.opened); assertEquals(1, f.closed);
        f.immediateFailure = false;
        assertFalse(f.requests.recenter(false, 1, 1000));
        assertTrue(f.requests.running()); assertEquals(2, f.opened);
        LocationProblem problem = new LocationProblem("providerFailed", "location", 506, "Failed");
        f.watch.onError(problem);
        assertSame(problem, f.error); assertFalse(f.requests.waitingForCenter());
        f.requests.stop(); f.requests.resume();
        assertTrue(f.requests.running());
    }
}

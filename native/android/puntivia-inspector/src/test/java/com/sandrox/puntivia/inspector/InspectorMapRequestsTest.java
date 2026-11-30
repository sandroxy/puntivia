package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorMapRequestsTest {
    private static final class Fixture implements InspectorMapRequests.Source, InspectorMapRequests.Listener {
        final List<String> calls = new ArrayList<>();
        PuntiviaLocation.Listener single, watch;
        Consumer<PuntiviaLocation.Freshness> freshness;
        LocationProblem error;
        int fixes, stale;
        boolean immediate;
        final InspectorMapRequests requests = new InspectorMapRequests(this, this);
        public Subscription watch(Consumer<PuntiviaLocation.Freshness> value, PuntiviaLocation.Listener reply) {
            calls.add("watch"); freshness = value; watch = reply;
            return () -> calls.add("closeWatch");
        }
        public Subscription locate(PuntiviaLocation.Listener reply) {
            calls.add("locate"); single = reply;
            if (immediate) reply.onFix(null);
            return () -> calls.add("closeSingle");
        }
        public void onFix(LocationFix fix, boolean refreshed) { fixes++; }
        public void onError(LocationProblem problem, boolean refreshed) { error = problem; }
        public void onStale() { stale++; }
        public void onState() {}
    }
    @Test public void refreshReleasesMapWatchAndRestoresItAfterOneOutcome() {
        Fixture f = new Fixture();
        f.requests.resume(); f.requests.refresh(); f.requests.refresh();
        assertEquals(List.of("watch", "closeWatch", "locate"), f.calls);
        f.single.onFix(null);
        assertEquals(List.of("watch", "closeWatch", "locate", "watch"), f.calls);
        assertEquals(1, f.fixes);
        assertEquals(InspectorMapRequests.Phase.WATCHING, f.requests.phase());
    }
    @Test public void leavingDuringRefreshRejectsLateReplyAndNeverRestarts() {
        Fixture f = new Fixture();
        f.requests.resume();
        PuntiviaLocation.Listener prior = f.watch;
        Consumer<PuntiviaLocation.Freshness> stale = f.freshness;
        f.requests.refresh(); f.requests.stop();
        f.single.onFix(null); prior.onFix(null); stale.accept(PuntiviaLocation.Freshness.STALE);
        assertEquals(List.of("watch", "closeWatch", "locate", "closeSingle"), f.calls);
        assertEquals(0, f.fixes); assertEquals(0, f.stale);
        assertFalse(f.requests.running());
    }
    @Test public void refreshErrorIsReportedAndContinuousAcquisitionResumes() {
        Fixture f = new Fixture(); f.requests.refresh();
        LocationProblem error = new LocationProblem("nativeFailure", "test", "Original native problem");
        f.single.onError(error);
        assertSame(error, f.error);
        assertEquals(InspectorMapRequests.Phase.WATCHING, f.requests.phase());
    }
    @Test public void terminalWatchFailureWaitsForAnExplicitLifecycleRestart() {
        Fixture f = new Fixture(); f.requests.resume();
        f.watch.onError(new LocationProblem("timeout", "test", "No outcome"));
        f.requests.resume();
        assertEquals(List.of("watch"), f.calls);
        f.requests.stop(); f.requests.resume();
        assertEquals(List.of("watch", "watch"), f.calls);
    }
    @Test public void synchronousCompletionCannotOverwriteTheResumedWatchHandle() {
        Fixture f = new Fixture(); f.immediate = true;
        f.requests.refresh(); f.requests.stop();
        assertEquals(List.of("locate", "watch", "closeSingle", "closeWatch"), f.calls);
    }
}

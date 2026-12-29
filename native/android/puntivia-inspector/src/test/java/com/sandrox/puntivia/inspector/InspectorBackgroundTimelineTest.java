package com.sandrox.puntivia.inspector;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorBackgroundTimelineTest {
    @Test public void aSharedObservationBelongsOnlyToTheCapturedRequestInItsSession() {
        InspectorBackgroundTask.Run run = new InspectorBackgroundTask.Run();
        run.request = "one:request:7";
        InspectorBackgroundTask.Run restarted = new InspectorBackgroundTask.Run();
        restarted.request = "one:request:9";
        java.util.List<InspectorBackgroundTask.Run> runs = Arrays.asList(restarted, run);
        assertNull(InspectorBackgroundTask.Run.owner(runs, "two", Collections.singletonList(7L)));
        assertNull(InspectorBackgroundTask.Run.owner(runs, "one", Arrays.asList(8L, 17L)));
        assertNull(InspectorBackgroundTask.Run.owner(runs, "one", Collections.emptyList()));
        assertSame(run, InspectorBackgroundTask.Run.owner(runs, "one", Arrays.asList(8L, 7L)));
        assertSame(restarted, InspectorBackgroundTask.Run.owner(runs, "one", Collections.singletonList(9L)));
    }

    @Test public void queuedReceiptsUseVisibilityAtReceiptIncludingBothEdges() throws Exception {
        InspectorBackgroundTask.Run run = new InspectorBackgroundTask.Run();
        long start = run.started;
        run.visibility.set(true, start + 10);
        run.visibility.set(true, start + 12);
        run.visibility.set(false, start + 20);
        run.visibility.set(false, start + 22);
        run.receive(start + 20, "sampleTimeRepeated");
        run.receive(start + 10, "fixAccepted");
        run.receive(start + 19, "providerUnavailable");
        assertEquals(2, run.background);
        assertEquals(1, run.accepted);
        assertEquals(1, run.discarded);
        assertEquals(1, run.errors);
        assertEquals(Long.valueOf(start + 20), run.lastReceived);
        InspectorBackgroundTask.Run saved = new InspectorBackgroundTask.Run(run.json());
        assertEquals(2, saved.visibility.edges.size());
        assertTrue(saved.visibility.hidden(start + 18));
        assertFalse(saved.visibility.hidden(start + 20));
        org.json.JSONObject summary = run.json();
        summary.remove("visibility");
        assertNull(new InspectorBackgroundTask.Run(summary).visibility);
    }

    @Test public void aCompleteIntervalHasDurationEvenWithoutReceipts() {
        InspectorBackgroundTimeline timeline = new InspectorBackgroundTimeline(0);
        InspectorBackgroundTimeline.Visibility visibility = new InspectorBackgroundTimeline.Visibility(0);
        visibility.set(true, 200);
        visibility.set(false, 12_745);
        visibility.set(true, 19_000);
        visibility.set(false, 19_025);
        InspectorBackgroundTimeline.Window view = timeline.window(visibility, 20_000, 1);
        assertEquals("12.5 s", view.bands.get(0).duration());
        assertEquals("<0.1 s", view.bands.get(1).duration());
        assertNull(view.latest);
    }

    @Test public void visibleWindowClipsIntervalsPreservesCoincidentOutcomesAndLeavesSilenceEmpty() {
        InspectorBackgroundTimeline timeline = new InspectorBackgroundTimeline(0);
        InspectorBackgroundTimeline.Visibility visibility = new InspectorBackgroundTimeline.Visibility(0);
        visibility.set(true, 5_000);
        visibility.set(false, 20_000);
        visibility.set(true, 35_000);
        timeline.append(5_000, "accepted");
        timeline.append(50_000, "accepted");
        timeline.append(50_000, "error");
        timeline.append(50_000, "discarded");
        InspectorBackgroundTimeline.Window view = timeline.window(visibility,70_000,7);
        assertEquals(10_000,view.start);
        assertEquals(2,view.bands.size());
        assertNull(view.bands.get(0).duration());
        assertNull(view.bands.get(1).duration());
        assertEquals(10_000,view.bands.get(0).start);
        assertEquals(70_000,view.bands.get(1).end);
        assertNull(view.columns[0]);
        assertEquals(1,view.columns[4].accepted);
        assertEquals(1,view.columns[4].discarded);
        assertEquals(1,view.columns[4].errors);
        assertNull(timeline.window(visibility,111_000,10).latest);
    }
}

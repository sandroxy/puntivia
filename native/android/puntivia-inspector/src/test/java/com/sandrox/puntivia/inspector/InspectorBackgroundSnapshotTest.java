package com.sandrox.puntivia.inspector;

import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorBackgroundSnapshotTest {
    private final InspectorBackgroundTask.Run run = new InspectorBackgroundTask.Run();
    private final List<InspectorBackgroundSnapshot.Receipt> rows = new ArrayList<>();

    public InspectorBackgroundSnapshotTest() {
        run.started = 0;
        run.state = "background_running";
        run.visibility = new InspectorBackgroundTimeline.Visibility(0);
        run.visibility.set(true, 1000);
        run.visibility.set(false, 1800000);
    }
    private void add(long time, String outcome) {
        String category = run.receive(time, outcome);
        rows.add(new InspectorBackgroundSnapshot.Receipt("r" + rows.size(), time, category));
    }
    private InspectorBackgroundSnapshot snapshot() {
        return new InspectorBackgroundSnapshot(run, 1800000, rows);
    }

    @Test public void scopePreservesTheSelectedBoundaryEvenWhenEvidenceIsPartial() {
        add(999,"fixAccepted");
        add(1000,"sampleTimeRepeated");
        InspectorBackgroundSnapshot complete = snapshot();
        assertFalse(InspectorReviewScope.interval(complete,complete.entire,null).local);
        assertFalse(InspectorReviewScope.interval(complete,complete.periods.get(1),null).partial);
        rows.remove(0);
        InspectorBackgroundSnapshot data = snapshot();
        InspectorReviewScope period = InspectorReviewScope.interval(data,data.periods.get(1),"Walk");
        assertTrue(period.local);
        assertTrue(period.partial);
        assertFalse(InspectorReviewScope.request(1000,null).local);
        assertFalse(InspectorReviewScope.recording("Walk").local);
    }

    @Test public void waitsUseEveryReceiptAndHalfOpenEdges() {
        add(999, "fixAccepted");
        add(1000, "fixAccepted");
        add(2000, "sampleTimeRepeated");
        add(3000, "providerUnavailable");
        add(1800000, "fixAccepted");
        InspectorBackgroundSnapshot view = snapshot();
        assertEquals(Long.valueOf(1799000), view.backgroundDuration);
        assertEquals(3, view.periods.size());
        InspectorBackgroundSnapshot.Period slice = view.periods.get(1);
        assertEquals(3, slice.count());
        assertEquals(1, slice.accepted);
        assertEquals(1, slice.discarded);
        assertEquals(1, slice.failed);
        assertEquals(Long.valueOf(0), slice.firstWait);
        assertEquals(Long.valueOf(1000), slice.longest);
        assertEquals(Long.valueOf(1797000), slice.lastWait);
        assertEquals(1, view.periods.get(2).count());
    }

    @Test public void silenceCoincidenceAndMissingEvidenceAreDifferent() {
        assertNull(snapshot().periods.get(1).longest);
        add(1200, "fixAccepted");
        assertNull(snapshot().periods.get(1).longest);
        add(1200, "fixAccepted");
        assertEquals(Long.valueOf(0), snapshot().periods.get(1).longest);
        rows.remove(0);
        assertFalse(snapshot().complete);
        assertNull(snapshot().periods.get(1).lastWait);
        run.visibility = null;
        assertTrue(snapshot().periods.isEmpty());
        assertNull(snapshot().backgroundDuration);
    }

    @Test public void interruptedTaskDoesNotTreatTheLastSaveAsACutoffForHistory() {
        run.state = "background_process_ended";
        assertFalse(snapshot().complete);
        add(1500, "fixAccepted");
        assertFalse(snapshot().complete);
        rows.add(new InspectorBackgroundSnapshot.Receipt("later", 1900000, "discarded"));
        InspectorBackgroundSnapshot view = snapshot();
        assertEquals(1, view.total);
        assertEquals(2, view.entire.count());
        assertEquals(1900000, view.entire.end);
        assertEquals(1, view.entire.discarded);
        assertNull(view.entire.longest);
        assertNull(view.entire.lastWait);
        assertNull(view.backgroundDuration);
    }

    @Test public void interruptionAndClockReversalDoNotInventCoverage() {
        add(1700, "fixAccepted");
        run.state = "background_process_ended";
        assertEquals(1800000, new InspectorBackgroundSnapshot(run, 2200000, rows).entire.end);
        assertNull(snapshot().backgroundDuration);
        assertNull(snapshot().entire.lastWait);
        add(1600, "fixAccepted");
        assertFalse(snapshot().ordered);
        assertTrue(snapshot().periods.isEmpty());
    }

    @Test public void focusedScaleRebinsWithoutLosingSimultaneousOutcomes() {
        add(999, "fixAccepted");
        for (int i = 0; i < 9999; i++)
            add(1000 + i / 3, i % 3 == 0 ? "fixAccepted" : i % 3 == 1 ? "sampleTimeRepeated" : "providerUnavailable");
        InspectorBackgroundSnapshot view = snapshot();
        InspectorBackgroundTimeline.Column[] overview = view.columns(view.entire, 90);
        assertEquals(3334, overview[0].accepted);
        assertEquals(3333, overview[0].discarded);
        assertEquals(3333, overview[0].errors);
        InspectorBackgroundSnapshot.Period part = view.periods.get(1);
        assertEquals(9999, part.count());
        assertEquals(Long.valueOf(1), part.longest);
        assertEquals(3333, view.columns(part, 1)[0].accepted);
    }

    @Test public void tinyIntervalExpandsInsideLongSessionWithExactLastBoundary() {
        run.visibility = new InspectorBackgroundTimeline.Visibility(0);
        run.visibility.set(true, 90000000);
        run.visibility.set(false, 90000002);
        add(90000000, "fixAccepted");
        add(90000001, "sampleTimeRepeated");
        add(90000002, "providerUnavailable");
        InspectorBackgroundSnapshot view = new InspectorBackgroundSnapshot(run, 100000000, rows);
        InspectorBackgroundTimeline.Column[] upper = view.columns(view.entire, 101);
        InspectorBackgroundTimeline.Column[] local = view.columns(view.periods.get(1), 101);
        assertEquals(1, upper[90].errors);
        assertEquals(1, upper[90].discarded);
        assertEquals(1, local[0].accepted);
        assertEquals(1, local[50].discarded);
        assertEquals(0, local[100].errors);
        assertEquals(1, view.periods.get(2).failed);
    }

    @Test public void truncatedActivityKeepsUnknownPrefixAndPreservesRemainingMembership() {
        run.visibility = new InspectorBackgroundTimeline.Visibility(0);
        add(5, "fixAccepted");
        for (int i = 1; i <= 514; i++) run.visibility.set(i % 2 != 0, i * 10L);
        add(30, "sampleTimeRepeated");
        InspectorBackgroundSnapshot view = snapshot();
        assertNull(view.backgroundDuration);
        assertEquals(InspectorBackgroundSnapshot.Phase.UNKNOWN, view.periods.get(0).phase);
        assertNull(view.periods.get(0).firstWait);
        assertEquals(1, view.periods.get(0).accepted);
        assertEquals(1, view.periods.get(2).discarded);
        assertEquals(2, view.periods.stream().mapToInt(InspectorBackgroundSnapshot.Period::count).sum());
    }

    @Test public void fixedTaskSnapshotSpansPagesAndIgnoresConcurrentTasks() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null)) {
            List<InspectorHistoryDatabase.Record> batch = new ArrayList<>();
            for (int i = 0; i < 128; i++) {
                if (i % 2 == 0) run.receive(2000 + i, "fixAccepted");
                batch.add(new InspectorHistoryDatabase.Record("id" + i, 2000 + i, "fixAccepted",
                    Collections.singletonMap("backgroundTaskID", i % 2 == 0 ? run.id : "other"),
                    Collections.emptyMap(), Collections.emptyMap()));
            }
            db.append(batch, 3000);
            InspectorBackgroundSnapshot frozen = db.backgroundSnapshot(run, 3000);
            assertEquals(64, frozen.rows.size());
            assertEquals("id126", frozen.rows.get(63).id);
            run.receive(4000, "fixAccepted");
            assertEquals(64, frozen.total);
            assertFalse(db.backgroundSnapshot(run, 4000).complete);
            assertTrue(db.backgroundSnapshot(run, 8 * 86400000L).rows.isEmpty());
        }
    }

    @Test public void selectedReceiptsKeepTiesAndDiscardedRowsWithoutBorrowingPlayableNeighbors() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null)) {
            InspectorBackgroundTask.Run other = new InspectorBackgroundTask.Run();
            long[] times = {999, 1000, 1000, 1001, 1800000};
            List<InspectorHistoryDatabase.Record> entries = new ArrayList<>();
            for (int i = 0; i < times.length; i++) {
                String outcome = i == 2 ? "sampleOutOfOrder" : "fixAccepted";
                run.receive(times[i], outcome);
                Map<String, String> fields = new HashMap<>();
                fields.put("backgroundTaskID", run.id);
                fields.put("sequence", String.valueOf(i + 1));
                fields.put("session", "s");
                fields.put("attempt", "1");
                fields.put("coordinateSystem", "wgs84");
                fields.put("latitude", "31");
                fields.put("longitude", "121");
                entries.add(new InspectorHistoryDatabase.Record("p"+i, times[i], outcome, fields,
                        Collections.emptyMap(), Collections.emptyMap()));
                if (i == 1) entries.add(new InspectorHistoryDatabase.Record("concurrent", times[i], outcome,
                        Collections.singletonMap("backgroundTaskID", other.id), Collections.emptyMap(), Collections.emptyMap()));
            }
            db.append(entries, 1800000);
            Map<String, InspectorBackgroundSnapshot> archive = db.backgroundSnapshots(Arrays.asList(run, other), 1800000);
            assertEquals(1, archive.get(other.id).rows.size());
            InspectorBackgroundSnapshot data = archive.get(run.id);
            db.append(Collections.singletonList(new InspectorHistoryDatabase.Record("late", 1800000, "providerUnavailable",
                    Collections.singletonMap("backgroundTaskID", run.id), Collections.emptyMap(), Collections.emptyMap())), 1800000);
            InspectorTrack local = db.backgroundTrack(data, data.periods.get(1), 1800000);
            assertEquals(3, local.retained);
            assertEquals("p2", local.reports.at(2).id);
            assertEquals(2, local.measured);
            assertTrue(local.singlePlace);
            assertEquals(1, local.playback.durationMs);
            assertNull(db.backgroundTrack(data, data.periods.get(0), 1800000).playback);
            InspectorTrack whole = db.backgroundTrack(data, data.entire, 1800000);
            assertEquals(5, whole.retained);
            assertEquals(1, whole.sections);
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,
                    () -> db.backgroundTrack(data, data.entire, 7 * 86400000L + 1000));
        }
    }
}

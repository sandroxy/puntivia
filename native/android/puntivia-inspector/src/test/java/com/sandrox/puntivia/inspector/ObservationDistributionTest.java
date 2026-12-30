package com.sandrox.puntivia.inspector;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class ObservationDistributionTest {
    private static InspectorHistoryDatabase.Record report(int i, long time, String outcome, String source) {
        Map<String, String> values = new HashMap<>();
        if (source != null)
            values.put("source", source);
        values.put("requestIDs", "request");
        return new InspectorHistoryDatabase.Record(
                "r" + i, time, outcome, values, Collections.emptyMap(), Collections.emptyMap());
    }
    private static InspectorHistoryFilter scope(
            Long ceiling, String kind, String reason, ObservationDistribution.Focus selection) {
        return new InspectorHistoryFilter(kind, null, reason, null, null, null, null, ceiling, false, null, selection);
    }
    @Test
    public void independentOfPageAndReasonButNotSourceOrReceiptWindow() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null)) {
            List<InspectorHistoryDatabase.Record> rows = new ArrayList<>();
            long time = 1704000000000L;
            assertEquals(0, db.read(null, 50, time).distribution.total);
            for (int i = 0; i < 120; i++)
                rows.add(report(i, time + i * 1000, i % 3 == 0 ? "sampleTimeRepeated" : "fixAccepted",
                        i % 2 == 0 ? "WiFi" : "network"));
            rows.add(report(120, time + 119000, "providerFailed", null));
            db.append(rows, time + 120000);
            InspectorHistoryDatabase.Page first = db.read(null, 50, time + 120000);
            ObservationDistribution d = first.distribution;
            assertTrue(d.hasFlow);
            assertEquals(50, first.records.size());
            assertArrayEquals(new int[] {80, 40, 1}, d.counts);
            assertEquals(1, d.flows.get("")[2]);
            db.append(report(121, time + 121000, "sampleTimeRepeated", "wifi"), time + 121000);
            InspectorHistoryFilter focus =
                    scope(first.ceiling, "discarded", "sampleTimeRepeated", new ObservationDistribution.Focus("wifi"));
            InspectorHistoryDatabase.Page subset = db.read(focus, 50, 0, time + 121000, false);
            assertSame(d, subset.distribution);
            assertEquals(20, subset.records.size());
            assertEquals(1, subset.newer);
            assertArrayEquals(new int[] {40, 20, 0}, d.detail(focus.focus).counts);
            assertEquals(Integer.valueOf(20), d.detail(focus.focus).reasons.get("sampleTimeRepeated"));
            assertNull(db.read(focus, 50, 0, time + 121000, true).distribution);
            assertSame(d, db.read(scope(first.ceiling, null, null, null), 50, 50, time + 121000, false).distribution);
            int total = 0;
            for (int i = 0; i < d.days.length; i++) {
                ObservationDistribution.Focus window =
                        new ObservationDistribution.Focus(d.boundaries.get(i), d.boundaries.get(i + 1));
                InspectorHistoryDatabase.Page p =
                        db.read(scope(first.ceiling, null, null, window), 50, 0, time + 121000, false);
                assertArrayEquals(d.days[i], d.detail(window).counts);
                assertEquals(Arrays.stream(d.days[i]).sum(), p.total());
                total += p.total();
            }
            assertEquals(121, total);
            assertEquals(122, db.read(null, 50, time + 121000).distribution.total);
            InspectorHistoryFilter wifi =
                    new InspectorHistoryFilter(null, "wifi", null, null, null, null, null, null, false);
            ObservationDistribution single = db.read(wifi, 50, 0, time + 121000, false).distribution;
            assertEquals(61, single.total);
            assertFalse(single.hasFlow);
            InspectorHistoryFilter request =
                    new InspectorHistoryFilter(null, null, null, null, "request", null, null, null, false);
            assertNull(db.read(request, 50, 0, time + 121000, false).distribution);
        }
    }

    @Test
    public void expirationCannotPutNewDataInsideAnOldSnapshot() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null, 10, 100000, 100)) {
            db.append(report(1, 100, "fixAccepted", "wifi"), 100);
            InspectorHistoryDatabase.Page before = db.read(null, 50, 100);
            assertFalse(before.distribution.hasFlow);
            db.append(report(2, 201, "fixAccepted", "wifi"), 201);
            InspectorHistoryDatabase.Page old = db.read(
                    scope(before.ceiling, null, null, new ObservationDistribution.Focus("wifi")), 50, 0, 201, false);
            assertTrue(old.selectionExpired);
            assertEquals(0, old.total());
            assertEquals(1, old.newer);
            assertTrue(old.retentionRevision > before.retentionRevision);
            assertEquals(1, db.read(null, 50, 201).total());
        }
    }

    @Test
    public void distributionConservesReportsAcrossLocalDayChangesAndEmptyBuckets() {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            ObservationDistribution d =
                    new ObservationDistribution(new ObservationDistribution.Scope(scope(null, null, null, null), 0));
            Calendar day = Calendar.getInstance();
            day.clear();
            day.set(2026, Calendar.MARCH, 7, 23, 59, 59);
            long t = day.getTimeInMillis();
            for (int i = 0; i < 9999; i++) d.add(t, "accepted", "fixAccepted", "system");
            d.add(t + 24 * 3600000L, "discarded", "sampleTimeRepeated", "system");
            d.finish();
            assertFalse(d.hasFlow);
            assertEquals(3, d.days.length);
            assertArrayEquals(new int[] {0, 0, 0}, d.days[1]);
            assertEquals(23 * 3600000L, d.boundaries.get(2) - d.boundaries.get(1));
            assertEquals(10000, Arrays.stream(d.bins).flatMapToInt(Arrays::stream).sum());
            assertEquals(1, d.days[2][1]);
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    public void unknownAndMissingLabelsDoNotProduceAnArtificialSplit() {
        var d = new ObservationDistribution(new ObservationDistribution.Scope(scope(null, null, null, null), 100));
        String[] labels = {"wifi", "wifi", "", "unknown", "unsupported"};
        for (int i = 0; i < labels.length; i++)
            d.add(1000 + i, i == 1 ? "discarded" : "accepted", i == 1 ? "sampleTimeRepeated" : "fixAccepted",
                    labels[i]);
        d.finish();
        assertFalse(d.hasFlow);
        assertArrayEquals(new int[] {1, 0, 0}, d.detail(new ObservationDistribution.Focus("")).counts);
        assertArrayEquals(new int[] {1, 0, 0}, d.detail(new ObservationDistribution.Focus("unknown")).counts);
        assertNull(d.detail(new ObservationDistribution.Focus("system")));
        assertEquals(1, d.days.length);
    }
}

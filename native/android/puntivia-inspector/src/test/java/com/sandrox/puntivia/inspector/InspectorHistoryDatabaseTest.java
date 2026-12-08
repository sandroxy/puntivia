package com.sandrox.puntivia.inspector;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorHistoryDatabaseTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    private InspectorHistoryDatabase.Record record(String id, long time, String outcome, Map<String,String> fields) {
        return new InspectorHistoryDatabase.Record(id, time, outcome, fields,
                Collections.singletonMap("fixture", "requested"), Collections.singletonMap("fixture", "readback"));
    }
    private InspectorHistoryDatabase.Record record(String id, long time) { return record(id, time, "fixAccepted", Collections.emptyMap()); }
    private List<String> ids(InspectorHistoryDatabase.Page page) {
        List<String> values = new ArrayList<>(); for (InspectorHistoryDatabase.Record record : page.records) values.add(record.id); return values;
    }
    @Test
    public void taskScopeKeepsCountsAndPagingIsolatedWithoutDuplicatingRecords() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null)) {
            database.append(record("outside", 100), 100);
            database.append(
                record("a1", 101, "fixAccepted", Collections.singletonMap("backgroundTaskID", "a")), 101);
            database.append(
                record("a2", 102, "sampleOutOfOrder", Collections.singletonMap("backgroundTaskID", "a")),
                102);
            database.append(
                record("b1", 103, "fixAccepted", Collections.singletonMap("backgroundTaskID", "b")), 103);
            InspectorHistoryDatabase.Page page = database.read(null, 1, 0, 103, "a");
            assertEquals(2, page.total());
            assertEquals(Collections.singletonList("a2"), ids(page));
            assertEquals(Collections.singletonList("a1"), ids(database.read(null, 1, 1, 103, "a")));
            assertEquals(Collections.singletonList("a2"), ids(database.read("discarded", 50, 0, 103, "a")));
            assertEquals(0, database.read(null, 50, 0, 103, "missing").total());
            assertEquals(4, database.read(null, 50, 103).total());
        }
    }
    @Test
    public void addingTaskIndexPreservesLegacyHistory() throws Exception {
        File file = new File(directory.newFolder(), "legacy.sqlite");
        android.database.sqlite.SQLiteDatabase legacy =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        legacy.execSQL(
            "CREATE TABLE observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)");
        String payload = record("legacy", 100).json();
        legacy.execSQL("INSERT INTO observations VALUES (?,?,?,?,?)",
            new Object[] {
                "legacy", 100, "accepted", payload.getBytes(StandardCharsets.UTF_8).length, payload});
        legacy.close();
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            database.append(
                record("task", 101, "fixAccepted", Collections.singletonMap("backgroundTaskID", "a")), 101);
            assertEquals(Arrays.asList("task", "legacy"), ids(database.read(null, 50, 101)));
            assertEquals(Collections.singletonList("task"), ids(database.read(null, 50, 0, 101, "a")));
        }
    }
    @Test public void reopeningPreservesRejectedSamplesMeasuredZeroAndActualConfiguration() throws Exception {
        File file = new File(directory.newFolder(), "history.sqlite");
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            database.append(record("zero", 100, "fixAccepted", Collections.singletonMap("accuracyMeters", "0")), 100);
            database.append(record("rejected", 101, "sampleOutOfOrder", Collections.emptyMap()), 101);
        }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            InspectorHistoryDatabase.Page page = database.read(null, 50, 101);
            assertEquals(2, page.total()); assertEquals(Integer.valueOf(1), page.counts.get("discarded"));
            assertNull(page.records.get(0).fields.get("accuracyMeters"));
            assertEquals("0", page.records.get(1).fields.get("accuracyMeters"));
            assertEquals("readback", page.records.get(0).actual.get("fixture"));
            assertEquals("requested", page.records.get(0).arguments.get("fixture"));
            assertEquals(Collections.singletonList("rejected"), ids(database.read("discarded", 50, 101)));
        }
    }
    @Test public void countAgeDeduplicationAndPagingStayBounded() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 3, 4096, 100)) {
            for (int i = 1; i <= 5; i++) database.append(record("" + i, i * 10), 50);
            database.append(record("5", 50), 50);
            InspectorHistoryDatabase.Page page = database.read(null, 2, 50);
            assertEquals(3, page.total()); assertEquals(Arrays.asList("5", "4"), ids(page));
            assertEquals(Collections.singletonList("3"), ids(database.read(null, 2, 2, 50)));
            database.append(record("expired", -1000), 50);
            assertEquals(Collections.singletonList("5"), ids(database.read(null, 50, 145)));
            assertEquals(0, database.read(null, 50, 151).total());
        }
    }
    @Test public void byteQuotaKeepsNewestAndOversizedRecordDoesNotDestroyHistory() throws Exception {
        Map<String,String> payload = Collections.singletonMap("payload", String.join("", Collections.nCopies(100, "x")));
        InspectorHistoryDatabase.Record sample = record("1", 100, "fixAccepted", payload);
        int quota = sample.json().getBytes(StandardCharsets.UTF_8).length * 2;
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 10, quota, 1000)) {
            database.append(sample, 100);
            database.append(record("2", 101, "fixAccepted", payload), 101);
            database.append(record("3", 102, "fixAccepted", payload), 102);
            database.append(record("0", 99, "fixAccepted", payload), 102);
            assertEquals(Arrays.asList("3", "2"), ids(database.read(null, 50, 102)));
            Map<String,String> huge = Collections.singletonMap("payload", String.join("", Collections.nCopies(4096, "x")));
            assertThrows(IllegalArgumentException.class, () -> database.append(record("huge", 103, "fixAccepted", huge), 103));
            assertEquals(2, database.read(null, 50, 103).total());
            assertTrue(database.read(null, 50, 103).bytes <= quota);
            database.clear(); assertEquals(0, database.read(null, 50, 103).total());
        }
    }
    @Test public void tenThousandRecordsKeepFilteredPagesBoundedAcrossReopen() throws Exception {
        File file = new File(directory.newFolder(), "history.sqlite");
        List<InspectorHistoryDatabase.Record> batch = new ArrayList<>();
        Map<String,String> fields = Collections.singletonMap("payload", String.join("", Collections.nCopies(1200, "x")));
        for (int i = 0; i < 10080; i++) batch.add(record(String.format(Locale.ROOT, "%05d", i), 100000 + i / 2,
                i % 3 == 0 ? "sampleOutOfOrder" : "fixAccepted", fields));
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) { database.append(batch, 110000); }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            long start = System.nanoTime();
            InspectorHistoryDatabase.Page page = database.read(null, 50, 110000);
            assertEquals(10000, page.total()); assertEquals(50, page.records.size()); assertEquals("10079", page.records.get(0).id);
            assertEquals("00080", database.read(null, 50, 9950, 110000).records.get(49).id);
            InspectorHistoryDatabase.Page filtered = database.read("discarded", 50, 3000, 110000);
            assertEquals(50, filtered.records.size());
            for (InspectorHistoryDatabase.Record record : filtered.records) assertEquals("discarded", record.category());
            database.append(batch.subList(10000, 10080), 110000);
            InspectorHistoryDatabase.Page repeated = database.read(null, 50, 110000);
            assertEquals(page.counts, repeated.counts); assertEquals(page.bytes, repeated.bytes);
            System.out.println("History 10k: reopen/read/deep-page/filter/deduplicate checks ms=" + (System.nanoTime() - start) / 1000000);
        }
    }
    @Test public void failedBatchRollsBackEvictionsAndCachedSummary() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 2, 2048, 100)) {
            database.append(Arrays.asList(record("1", 100), record("2", 101)), 101);
            InspectorHistoryDatabase.Page before = database.read(null, 50, 101);
            InspectorHistoryDatabase.Record huge = record("huge", 102, "fixAccepted",
                    Collections.singletonMap("payload", String.join("", Collections.nCopies(4096, "x"))));
            assertThrows(IllegalArgumentException.class, () -> database.append(Arrays.asList(record("3", 102), huge), 102));
            InspectorHistoryDatabase.Page after = database.read(null, 50, 102);
            assertEquals(ids(before), ids(after)); assertEquals(before.counts, after.counts); assertEquals(before.bytes, after.bytes);
            database.append(record("3", 102), 102);
            assertEquals(Arrays.asList("3", "2"), ids(database.read(null, 50, 102)));
        }
    }
}

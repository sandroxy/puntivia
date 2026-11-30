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
}

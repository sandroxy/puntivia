package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** One worker owns this connection. Payload quotas exclude SQLite's bounded page and transaction overhead. */
final class InspectorHistoryDatabase implements AutoCloseable {
    static final class Record {
        final String id, outcome;
        final long receivedAtMs;
        final Map<String, String> fields, arguments, actual;
        Record(String id, long receivedAtMs, String outcome, Map<String,String> fields,
                Map<String,String> arguments, Map<String,String> actual) {
            this.id = id; this.receivedAtMs = receivedAtMs; this.outcome = outcome;
            this.fields = new LinkedHashMap<>(fields); this.arguments = new LinkedHashMap<>(arguments);
            this.actual = new LinkedHashMap<>(actual);
        }
        String category() {
            if (outcome.equals("fixAccepted")) return "accepted";
            return java.util.Arrays.asList("coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder").contains(outcome)
                    ? "discarded" : "error";
        }
        String json() throws JSONException {
            return new JSONObject().put("id", id).put("receivedAtMs", receivedAtMs).put("outcome", outcome)
                    .put("fields", new JSONObject(fields)).put("arguments", new JSONObject(arguments))
                    .put("actual", new JSONObject(actual)).toString();
        }
        static Record parse(String json) throws JSONException {
            JSONObject value = new JSONObject(json);
            return new Record(value.getString("id"), value.getLong("receivedAtMs"), value.getString("outcome"),
                    map(value.getJSONObject("fields")), map(value.getJSONObject("arguments")), map(value.getJSONObject("actual")));
        }
        private static Map<String,String> map(JSONObject object) throws JSONException {
            Map<String,String> values = new LinkedHashMap<>();
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) { String key = keys.next(); values.put(key, object.getString(key)); }
            return values;
        }
    }
    static final class Page {
        final List<Record> records;
        final Map<String,Integer> counts;
        final long bytes;
        Page(List<Record> records, Map<String,Integer> counts, long bytes) {
            this.records = records; this.counts = counts; this.bytes = bytes;
        }
        int total() { int total = 0; for (int count : counts.values()) total += count; return total; }
    }
    private final SQLiteDatabase database;
    private final int maxCount;
    private final long maxBytes, ageMs;
    private Map<String,Integer> counts = new LinkedHashMap<>();
    private long retainedBytes, oldest = Long.MAX_VALUE;
    private int retainedCount;
    InspectorHistoryDatabase(File file) { this(file, 10000, 32 * 1024 * 1024, 7L * 24 * 60 * 60 * 1000); }
    InspectorHistoryDatabase(File file, int count, long bytes, long ageMs) {
        if (count <= 0 || bytes <= 0 || ageMs <= 0) throw new IllegalArgumentException("Invalid history quota");
        maxCount = count; maxBytes = bytes; this.ageMs = ageMs;
        if (file != null && !file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            throw new IllegalStateException("Unable to create history directory");
        database = file == null ? SQLiteDatabase.create(null) : SQLiteDatabase.openOrCreateDatabase(file, null);
        try {
        database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
        database.setMaximumSize(96 * 1024 * 1024);
        database.execSQL("CREATE TABLE IF NOT EXISTS observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_order ON observations(received DESC, id DESC)");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_category_order ON observations(category, received DESC, id DESC)");
        boolean hasTask = false;
        try (Cursor columns = database.rawQuery("PRAGMA table_info(observations)", null)) {
            while (columns.moveToNext())
                if (columns.getString(1).equals("task"))
                    hasTask = true;
        }
        if (!hasTask)
            database.execSQL("ALTER TABLE observations ADD COLUMN task TEXT");
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS observation_task_order ON observations(task,received DESC,id DESC)");
        try (Cursor cursor = database.rawQuery("SELECT category, COUNT(*), SUM(bytes), MIN(received) FROM observations GROUP BY category", null)) {
            while (cursor.moveToNext()) {
                counts.put(cursor.getString(0), cursor.getInt(1)); retainedCount += cursor.getInt(1);
                retainedBytes += cursor.getLong(2); oldest = Math.min(oldest, cursor.getLong(3));
            }
        }
        } catch (RuntimeException error) { database.close(); throw error; }
    }
    private interface Transaction { void run() throws JSONException; }
    private void transaction(Transaction work) throws JSONException {
        Map<String,Integer> before = new LinkedHashMap<>(counts);
        int count = retainedCount; long bytes = retainedBytes, time = oldest;
        database.beginTransaction();
        boolean committed = false;
        try {
            try { work.run(); database.setTransactionSuccessful(); }
            finally { database.endTransaction(); }
            committed = true;
        } finally {
            if (!committed) { counts = before; retainedCount = count; retainedBytes = bytes; oldest = time; }
        }
    }
    private boolean needsPruning(long now) {
        return retainedCount > maxCount || retainedBytes > maxBytes || oldest < now - ageMs;
    }
    /** Scan only the expired/over-quota prefix, never payloads or the whole retained window. */
    private void prune(long now) {
        if (!needsPruning(now)) return;
        List<String> removed = new ArrayList<>();
        oldest = Long.MAX_VALUE;
        try (Cursor cursor = database.rawQuery("SELECT id, category, bytes, received FROM observations ORDER BY received, id", null)) {
            while (cursor.moveToNext()) {
                long time = cursor.getLong(3);
                if (retainedCount <= maxCount && retainedBytes <= maxBytes && time >= now - ageMs) { oldest = time; break; }
                removed.add(cursor.getString(0));
                String category = cursor.getString(1); int count = counts.get(category) - 1;
                if (count == 0) counts.remove(category); else counts.put(category, count);
                retainedCount--; retainedBytes -= cursor.getLong(2);
            }
        }
        try (SQLiteStatement delete = database.compileStatement("DELETE FROM observations WHERE id = ?")) {
            for (String id : removed) { delete.bindString(1, id); delete.executeUpdateDelete(); }
        }
    }
    void append(Record record, long now) throws JSONException { append(java.util.Collections.singletonList(record), now); }
    void append(List<Record> records, long now) throws JSONException {
        transaction(() -> {
            prune(now);
            try (
                SQLiteStatement insert = database.compileStatement(
                    "INSERT OR IGNORE INTO observations (id, received, category, bytes, payload, task) VALUES (?, ?, ?, ?, ?, ?)")) {
                for (Record record : records) {
                    if (record.receivedAtMs < now - ageMs) continue;
                    String payload = record.json(); int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
                    if (bytes > maxBytes) throw new IllegalArgumentException("Observation exceeds the history quota");
                    insert.bindString(1, record.id); insert.bindLong(2, record.receivedAtMs); insert.bindString(3, record.category());
                    insert.bindLong(4, bytes); insert.bindString(5, payload);
                    String task = record.fields.get("backgroundTaskID");
                    if (task == null)
                        insert.bindNull(6);
                    else
                        insert.bindString(6, task);
                    if (insert.executeInsert() == -1) continue;
                    counts.put(record.category(), counts.getOrDefault(record.category(), 0) + 1);
                    retainedCount++; retainedBytes += bytes; oldest = Math.min(oldest, record.receivedAtMs);
                    prune(now);
                }
            }
        });
    }
    Page read(String category, int limit, long now) throws JSONException { return read(category, limit, 0, now); }
    Page read(String category, int limit, int offset, long now) throws JSONException {
        return read(category, limit, offset, now, null);
    }
    Page read(String category, int limit, int offset, long now, String task) throws JSONException {
        if (needsPruning(now)) transaction(() -> prune(now));
        List<Record> records = new ArrayList<>();
        List<String> clauses = new ArrayList<>(), bindings = new ArrayList<>();
        if (category != null) {
            clauses.add("category = ?");
            bindings.add(category);
        }
        if (task != null) {
            clauses.add("task = ?");
            bindings.add(task);
        }
        try (Cursor cursor = database.query("observations", new String[] {"payload"},
                 clauses.isEmpty() ? null : String.join(" AND ", clauses),
                 bindings.isEmpty() ? null : bindings.toArray(new String[0]), null, null,
                 "received DESC, id DESC",
                 Math.max(0, offset) + "," + Math.min(maxCount, Math.max(1, limit)))) {
            while (cursor.moveToNext()) records.add(Record.parse(cursor.getString(0)));
        }
        Map<String, Integer> selectedCounts = new LinkedHashMap<>(counts);
        long selectedBytes = retainedBytes;
        if (task != null) {
            selectedCounts.clear();
            selectedBytes = 0;
            try (
                Cursor cursor = database.rawQuery(
                    "SELECT category, COUNT(*), SUM(bytes) FROM observations WHERE task = ? GROUP BY category",
                    new String[] {task})) {
                while (cursor.moveToNext()) {
                    selectedCounts.put(cursor.getString(0), cursor.getInt(1));
                    selectedBytes += cursor.getLong(2);
                }
            }
        }
        return new Page(records, selectedCounts, selectedBytes);
    }

    void clear() {
        database.delete("observations", null, null);
        counts.clear(); retainedCount = 0; retainedBytes = 0; oldest = Long.MAX_VALUE;
        database.execSQL("PRAGMA incremental_vacuum");
    }
    @Override public void close() { database.close(); }
}

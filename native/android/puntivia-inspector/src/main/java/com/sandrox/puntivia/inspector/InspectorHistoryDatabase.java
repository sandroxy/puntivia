package com.sandrox.puntivia.inspector;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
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
    InspectorHistoryDatabase(File file) { this(file, 2000, 4 * 1024 * 1024, 7L * 24 * 60 * 60 * 1000); }
    InspectorHistoryDatabase(File file, int count, long bytes, long ageMs) {
        if (count <= 0 || bytes <= 0 || ageMs <= 0) throw new IllegalArgumentException("Invalid history quota");
        maxCount = count; maxBytes = bytes; this.ageMs = ageMs;
        if (file != null && !file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            throw new IllegalStateException("Unable to create history directory");
        database = file == null ? SQLiteDatabase.create(null) : SQLiteDatabase.openOrCreateDatabase(file, null);
        try {
        database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
        database.setMaximumSize(8 * 1024 * 1024);
        database.execSQL("CREATE TABLE IF NOT EXISTS observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_time ON observations(received DESC, id)");
        } catch (RuntimeException error) { database.close(); throw error; }
    }
    private long scalar(String sql) {
        try (Cursor cursor = database.rawQuery(sql, null)) { cursor.moveToFirst(); return cursor.getLong(0); }
    }
    private void prune(long now) {
        database.delete("observations", "received < ?", new String[]{Long.toString(now - ageMs)});
        database.execSQL("DELETE FROM observations WHERE id IN (SELECT id FROM observations ORDER BY received DESC, id DESC LIMIT -1 OFFSET " + maxCount + ")");
    }
    void append(Record record, long now) throws JSONException {
        if (record.receivedAtMs < now - ageMs) { prune(now); return; }
        String payload = record.json(); int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > maxBytes) throw new IllegalArgumentException("Observation exceeds the history quota");
        database.beginTransaction();
        try {
            prune(now);
            boolean duplicate;
            try (Cursor cursor = database.rawQuery("SELECT 1 FROM observations WHERE id = ?", new String[]{record.id})) { duplicate = cursor.moveToFirst(); }
            if (!duplicate) {
                ContentValues values = new ContentValues(); values.put("id", record.id); values.put("received", record.receivedAtMs);
                values.put("category", record.category()); values.put("bytes", bytes); values.put("payload", payload);
                database.insertOrThrow("observations", null, values);
            }
            prune(now);
            while (scalar("SELECT COALESCE(SUM(bytes),0) FROM observations") > maxBytes)
                database.execSQL("DELETE FROM observations WHERE id = (SELECT id FROM observations ORDER BY received, id LIMIT 1)");
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
    }
    Page read(String category, int limit, long now) throws JSONException { return read(category, limit, 0, now); }
    Page read(String category, int limit, int offset, long now) throws JSONException {
        prune(now);
        Map<String,Integer> counts = new LinkedHashMap<>(); List<Record> records = new ArrayList<>();
        try (Cursor cursor = database.rawQuery("SELECT category, COUNT(*) FROM observations GROUP BY category", null)) {
            while (cursor.moveToNext()) counts.put(cursor.getString(0), cursor.getInt(1));
        }
        try (Cursor cursor = database.query("observations", new String[]{"payload"}, category == null ? null : "category = ?",
                category == null ? null : new String[]{category}, null, null, "received DESC, id DESC", Math.max(0, offset) + "," + Math.min(maxCount, Math.max(1, limit)))) {
            while (cursor.moveToNext()) records.add(Record.parse(cursor.getString(0)));
        }
        return new Page(records, counts, scalar("SELECT COALESCE(SUM(bytes),0) FROM observations"));
    }
    void clear() { database.delete("observations", null, null); database.execSQL("PRAGMA incremental_vacuum"); }
    @Override public void close() { database.close(); }
}

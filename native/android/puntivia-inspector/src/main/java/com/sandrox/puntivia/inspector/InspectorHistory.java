package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.sandrox.puntivia.location.*;
import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns a bounded history connection and serial worker; the SDK remains storage-free. */
final class InspectorHistory implements AutoCloseable {
    private static final String SESSION = UUID.randomUUID().toString();
    final boolean persistent;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File file;
    private final Runnable changed;
    private final Subscription observer;
    private InspectorHistoryDatabase database;
    private boolean closed, saving;
    private final java.util.ArrayDeque<InspectorHistoryDatabase.Record> pending = new java.util.ArrayDeque<>();
    private long revision;
    interface TaskAssociation {
        String task(ProviderObservation sample, ProviderConfiguration configuration);
    }
    TaskAssociation taskForObservation;
    String task, taskTitle;
    void selectTask(String id, String title) {
        task = id;
        taskTitle = title;
        category = null;
        offset = 0;
        reload();
    }
    String category, error;
    int offset;
    boolean loading = true;
    InspectorHistoryDatabase.Page page = new InspectorHistoryDatabase.Page(Collections.emptyList(), Collections.emptyMap(), 0);
    InspectorHistory(Context context, PuntiviaLocation runtime, boolean persistent, Runnable changed) {
        this.persistent = persistent; this.changed = changed;
        file = persistent ? new File(context.getNoBackupFilesDir(), "puntivia-inspector/history.sqlite") : null;
        observer = runtime.observeProviderObservations(this::append);
        reload();
    }
    int filteredCount() { return category == null ? page.total() : page.counts.getOrDefault(category, 0); }
    void filter(String category) { this.category = category; offset = 0; reload(); }
    void movePage(int step) { offset = Math.max(0, offset + step * 50); reload(); }
    void clear() { offset = 0; pending.clear(); perform(db -> db.clear()); }
    void reload() { perform(db -> {}); }
    private interface Work { void run(InspectorHistoryDatabase database) throws Exception; }
    private void perform(Work operation) { perform(operation, null); }
    private void perform(Work operation, Runnable finished) {
        if (closed) return;
        long token = ++revision;
        String filter = category, selectedTask = task;
        int start = offset;
        worker.execute(() -> {
            try {
                if (database == null) database = new InspectorHistoryDatabase(file);
                operation.run(database);
                InspectorHistoryDatabase.Page result =
                    database.read(filter, 50, start, System.currentTimeMillis(), selectedTask);
                main.post(() -> {
                    if (finished != null) finished.run();
                    if (closed || revision != token) return;
                    page = result; loading = false; error = null;
                    if (offset > 0 && offset >= filteredCount()) { offset = Math.max(0, (filteredCount() - 1) / 50 * 50); reload(); }
                    changed.run();
                });
            } catch (Exception failure) {
                main.post(() -> {
                    if (finished != null) finished.run();
                    if (closed || revision != token) return;
                    loading = false; error = failure.getClass().getSimpleName() + ": " + failure.getMessage(); changed.run();
                });
            }
        });
    }
    private static void put(Map<String,String> fields, String key, Object value) { if (value != null) fields.put(key, value.toString()); }
    private void append(ProviderObservation sample, ProviderConfiguration configuration) {
        Map<String,String> fields = new LinkedHashMap<>(), arguments = new LinkedHashMap<>(), actual = new LinkedHashMap<>();
        put(fields, "attempt", sample.attempt); put(fields, "sequence", sample.sequence);
        put(fields, "source", sample.source.name()); put(fields, "permission", sample.permission.name());
        put(fields, "sampledAtMs", sample.sampledAtMs); put(fields, "accuracyMeters", sample.accuracyMeters);
        put(fields, "nativeCode", sample.nativeCode); put(fields, "sdkDelaySeconds", sample.sdkDelaySeconds);
        put(fields, "buildingID", sample.buildingId); put(fields, "coveredBuildingID", sample.coveredBuildingId);
        put(fields, "floor", sample.floor); put(fields, "buildingName", sample.buildingName);
        if (sample.coordinate != null) {
            put(fields, "latitude", sample.coordinate.latitude); put(fields, "longitude", sample.coordinate.longitude);
            put(fields, "coordinateSystem", sample.coordinate.coordinateSystem.identifier);
        }
        if (configuration != null) {
            put(fields, "profile", configuration.single ? "single" : "watch");
            put(fields, "configurationSystem", configuration.coordinateSystem.identifier);
            put(fields, "configuredAtMs", configuration.configuredAtMs); put(fields, "processID", configuration.processId);
            put(fields, "providerVersion", configuration.providerVersion);
            configuration.arguments.forEach((key, value) -> arguments.put(key.name(), value));
            configuration.values.forEach((key, value) -> actual.put(key.name(), value));
        }
        if (taskForObservation != null)
            put(fields, "backgroundTaskID", taskForObservation.task(sample, configuration));
        InspectorHistoryDatabase.Record record = new InspectorHistoryDatabase.Record(
                SESSION + ":" + sample.attempt + ":" + sample.sequence, sample.receivedAtMs, sample.outcome, fields, arguments, actual);
        pending.addLast(record);
        while (pending.size() > 2000) pending.removeFirst();
        flushSamples();
    }
    private void flushSamples() {
        if (closed || saving || pending.isEmpty()) return;
        saving = true;
        java.util.List<InspectorHistoryDatabase.Record> batch = new java.util.ArrayList<>(pending); pending.clear();
        perform(db -> { db.append(batch, System.currentTimeMillis()); },
                () -> { saving = false; flushSamples(); });
    }
    @Override public void close() {
        if (closed) return;
        observer.close(); closed = true;
        java.util.List<InspectorHistoryDatabase.Record> remaining = new java.util.ArrayList<>(pending); pending.clear();
        worker.execute(() -> {
            try {
                if (!remaining.isEmpty()) {
                    if (database == null) database = new InspectorHistoryDatabase(file);
                    database.append(remaining, System.currentTimeMillis());
                }
            } catch (Exception error) { android.util.Log.e("Puntivia", "Unable to finish history writes", error); }
            finally { if (database != null) database.close(); }
        });
        worker.shutdown();
    }
}

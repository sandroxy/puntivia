package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.sandrox.puntivia.location.*;
import java.io.File;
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
    interface TaskAssociation {
        String task(ProviderObservation sample, ProviderConfiguration configuration);
    }
    TaskAssociation taskForObservation;
    final InspectorHistoryQuery all;
    private final java.util.List<java.lang.ref.WeakReference<InspectorHistoryQuery>> readers =
        new java.util.ArrayList<>();
    String writeError;
    InspectorHistory(Context context, PuntiviaLocation runtime, boolean persistent, Runnable changed) {
        this.persistent = persistent; this.changed = changed;
        file = persistent ? new File(context.getNoBackupFilesDir(), "puntivia-inspector/history.sqlite") : null;
        all = query(null, null);
        observer = runtime.observeProviderObservations(this::append);
    }
    InspectorHistoryQuery query(String task, String title) {
        InspectorHistoryQuery query = new InspectorHistoryQuery(this, task, title);
        readers.removeIf(reader -> reader.get() == null);
        readers.add(new java.lang.ref.WeakReference<>(query));
        query.reload();
        return query;
    }
    void clear() {
        pending.clear();
        for (java.lang.ref.WeakReference<InspectorHistoryQuery> reader : readers) {
            InspectorHistoryQuery query = reader.get();
            if (query != null)
                query.offset = 0;
        }
        perform(db -> db.clear());
    }
    void read(InspectorHistoryQuery query) {
        if (closed) return;
        long token = ++query.revision;
        String category = query.category, task = query.task;
        int offset = query.offset;
        worker.execute(() -> {
            try {
                if (database == null) database = new InspectorHistoryDatabase(file);
                InspectorHistoryDatabase.Page page =
                    database.read(category, 50, offset, System.currentTimeMillis(), task);
                main.post(() -> {
                    if (closed || query.revision != token)
                        return;
                    query.page = page;
                    query.loading = false;
                    query.error = writeError;
                    if (query.offset > 0 && query.offset >= query.filteredCount()) {
                        query.offset = Math.max(0, (query.filteredCount() - 1) / 50 * 50);
                        query.reload();
                    }
                    changed.run();
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (closed || query.revision != token)
                        return;
                    query.loading = false;
                    query.error = describe(error);
                    changed.run();
                });
            }
        });
    }
    private interface Work {
        void run(InspectorHistoryDatabase database) throws Exception;
    }
    private void perform(Work operation) {
        perform(operation, null);
    }
    private void perform(Work operation, Runnable finished) {
        if (closed)
            return;
        worker.execute(() -> {
            String failure = null;
            try {
                if (database == null)
                    database = new InspectorHistoryDatabase(file);
                operation.run(database);
            } catch (Exception error) {
                failure = describe(error);
            }
            final String problem = failure;
            main.post(() -> {
                if (closed)
                    return;
                writeError = problem;
                if (finished != null)
                    finished.run();
                readers.removeIf(reader -> reader.get() == null);
                for (java.lang.ref.WeakReference<InspectorHistoryQuery> reader : readers) {
                    InspectorHistoryQuery query = reader.get();
                    if (query != null)
                        query.reload();
                }
            });
        });
    }
    private static String describe(Exception error) {
        return error.getClass().getSimpleName() + ": " + error.getMessage();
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

package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.sandrox.puntivia.location.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns a bounded history connection and serial worker; the SDK remains storage-free. */
final class InspectorHistory implements AutoCloseable {
    static final String SESSION = UUID.randomUUID().toString();
    final boolean persistent;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final File file;
    Runnable changed;
    private final Subscription observer, requestObserver, eventObserver;
    private final LinkedHashMap<String,InspectorHistoryDatabase.Record> pendingRequests=new LinkedHashMap<>(),pendingEvents=new LinkedHashMap<>();
    private final java.util.Set<String> seenEvents=new java.util.LinkedHashSet<>();
    private final Map<Long,Long> firstDelivered=new LinkedHashMap<>();
    private final Map<Long,java.util.Set<Long>> attempts=new LinkedHashMap<>();
    private final LinkedHashMap<String,Map<String,String>> transientExtras=new LinkedHashMap<>();
    private final Runnable flushJournal=this::flushJournal;
    private boolean journalScheduled;
    private final LinkedHashMap<String,String> diagnosticMessages=new LinkedHashMap<>();
    String diagnosticMessage(String id){return diagnosticMessages.get(id);}
    private void captureDiagnostic(DiagnosticEvent event){
        if(event==null||event.diagnosticMessage==null)return;
        diagnosticMessages.put(InspectorHistorySnapshot.event(event,SESSION).id,event.diagnosticMessage);
        while(diagnosticMessages.size()>8)diagnosticMessages.remove(diagnosticMessages.keySet().iterator().next());
    }
    InspectorHistoryQuery requests;
    Map<String,String> extras(String id){return transientExtras.getOrDefault(id,java.util.Collections.emptyMap());}
    InspectorHistoryQuery requests(){if(requests==null)requests=query(null,null,null,true);return requests;}
    private InspectorHistoryDatabase database;
    private boolean closed, saving;
    private final java.util.ArrayDeque<InspectorHistoryDatabase.Record> pending = new java.util.ArrayDeque<>();
    interface TaskAssociation {
        String task(ProviderObservation sample);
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
        observer = runtime.observeProviderObservations((sample, configuration) -> append(sample, configuration, runtime.indoorState()));
        requestObserver=runtime.observeRequests(this::captureRequest);
        eventObserver=runtime.observeDiagnostics(()->{if(runtime.hasConsent()){captureEvents(runtime.recentDiagnostics());captureDiagnostic(runtime.lastSdkDiagnostic());}});
        if(runtime.hasConsent()){for(LocationRequestSnapshot request:runtime.requestHistory())captureRequest(request);captureEvents(runtime.recentDiagnostics());captureDiagnostic(runtime.lastSdkDiagnostic());}
    }
    InspectorHistoryQuery query(String task, String title) {
        return query(task,title,null,false);
    }
    InspectorHistoryQuery query(String task,String title,String request,boolean requests) {
        InspectorHistoryQuery query=reader(task,title,request,requests);
        // History home is constructed with the map. Defer its projection until the first visit.
        if (query.home) query.loading=false;
        else query.reload();
        return query;
    }
    InspectorHistoryQuery reader(String task,String title,String request,boolean requests) {
        InspectorHistoryQuery query = new InspectorHistoryQuery(this, task, title,request,requests);
        readers.removeIf(reader -> reader.get() == null);
        readers.add(new java.lang.ref.WeakReference<>(query));
        return query;
    }
    void clear() {
        pending.clear();diagnosticMessages.clear();pendingRequests.clear();pendingEvents.clear();transientExtras.clear();
        for (java.lang.ref.WeakReference<InspectorHistoryQuery> reader : readers) {
            InspectorHistoryQuery query = reader.get();
            if (query != null)
                {query.offset = 0;query.ceiling=null;}
        }
        perform(db -> db.clear());
    }
    void read(InspectorHistoryQuery query,InspectorHistoryFilter filter,int offset,boolean metadataOnly) {
        read(query,filter,offset,metadataOnly,0);
    }
    void read(InspectorHistoryQuery query,InspectorHistoryFilter filter,int offset,boolean metadataOnly,int requestOffset) {
        if(closed)return;
        if(metadataOnly&&query.polling)return;
        Integer directoryOffset = query.home ? requestOffset : null;
        InspectorRequestReading previous = query.page.reading;
        query.polling=metadataOnly;
        long token=++query.revision;
        if(!metadataOnly){query.loading=true;main.post(() -> { if (!closed) changed.run(); });}
        worker.execute(()->{
            try{
                if(database==null)database=new InspectorHistoryDatabase(file);
                InspectorHistoryDatabase.Page page=database.read(filter,50,offset,System.currentTimeMillis(),metadataOnly,directoryOffset,previous);
                main.post(()->{
                    if(closed||query.revision!=token)return;
                    query.polling=false;
                    // Metadata only reports retention and arrivals. Only a full read can clear a page failure.
                    if (!metadataOnly) query.pageReadError = null;
                    query.error = query.pageReadError != null ? query.pageReadError : writeError;
                    if(metadataOnly){
                        query.newer=page.newer;
                        query.snapshotExpired=!query.requests && page.retentionRevision!=query.page.retentionRevision;
                        query.changed=(query.requests&&page.journalRevision!=query.page.journalRevision)
                                || (previous != null && previous.revision()!=page.journalRevision) || page.newer>0;
                    }
                    else{
                        query.accept(filter,page,offset);
                        if(query.offset>0&&query.offset>=query.filteredCount()){query.repairOffset();return;}
                    }
                    changed.run();
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (closed || query.revision != token) return;
                    query.loading = false;
                    query.polling = false;
                    String message = describe(error);
                    if (!metadataOnly) query.pageReadError = message;
                    query.error = query.pageReadError != null ? query.pageReadError : message;
                    changed.run();
                });
            }
        });
    }
    void backgroundSnapshot(InspectorBackgroundTask.Run run,
            java.util.function.BiConsumer<InspectorBackgroundSnapshot, Exception> done) {
        backgroundSnapshots(java.util.Collections.singletonList(run),
                (snapshots, error) -> done.accept(error == null ? snapshots.get(run.id) : null, error));
    }

    void backgroundSnapshots(java.util.List<InspectorBackgroundTask.Run> runs,
            java.util.function.BiConsumer<Map<String, InspectorBackgroundSnapshot>, Exception> done) {
        long captured = System.currentTimeMillis();
        java.util.List<InspectorBackgroundTask.Run> frozen = new java.util.ArrayList<>();
        try {
            for (InspectorBackgroundTask.Run run : runs) frozen.add(new InspectorBackgroundTask.Run(run.json()));
        } catch (org.json.JSONException error) {
            done.accept(null, error);
            return;
        }
        // Queue the tail behind any in-flight batch, ahead of this read and any later callbacks.
        if (!pending.isEmpty()) {
            java.util.List<InspectorHistoryDatabase.Record> batch = new java.util.ArrayList<>(pending);
            pending.clear();
            perform(db -> db.append(batch, captured));
        }
        lookup(db -> db.backgroundSnapshots(frozen, captured), done);
    }

    void backgroundTrack(InspectorBackgroundSnapshot data, InspectorBackgroundSnapshot.Period part,
            java.util.function.BiConsumer<InspectorTrack, Exception> done) {
        lookup(db -> db.backgroundTrack(data, part, System.currentTimeMillis()), done);
    }

    void activity(String category, String source, String outcome,
                  java.util.function.BiConsumer<InspectorHistoryActivity,Exception> done) {
        lookup(db -> db.activity(category,source,outcome,System.currentTimeMillis()),done);
    }

    void evidence(InspectorHistoryDatabase.Record record, InspectorRequestEvidence.Link link,
            java.util.function.BiConsumer<List<InspectorRequestEvidence>,Exception> done) {
        lookup(db -> db.evidence(record,link,System.currentTimeMillis()),done);
    }
    void collect(InspectorSavedHistory.Draft draft,java.util.function.BiConsumer<InspectorSavedHistory.Batch,Exception> done) {
        if(journalScheduled) { main.removeCallbacks(flushJournal); flushJournal(); }
        lookup(db -> db.collect(draft,System.currentTimeMillis()),done);
    }
    void track(InspectorRequestEvidence evidence, java.util.function.BiConsumer<InspectorTrack,Exception> done) {
        lookup(db -> db.track(evidence,System.currentTimeMillis()),done);
    }

    void requestSummary(String id,java.util.function.BiConsumer<InspectorHistoryDatabase.Record,Exception> done) {
        lookup(db -> db.requestSummary(id,System.currentTimeMillis()),done);
    }

    void observation(String id, java.util.function.BiConsumer<InspectorHistoryDatabase.Record,Exception> done) {
        lookup(db -> db.observation(id,System.currentTimeMillis()),done);
    }

    private interface Lookup<T> { T read(InspectorHistoryDatabase db) throws Exception; }
    private <T> void lookup(Lookup<T> query, java.util.function.BiConsumer<T,Exception> done) {
        if (closed) return;
        worker.execute(() -> {
            try {
                if (database == null) database = new InspectorHistoryDatabase(file);
                T result = query.read(database);
                main.post(() -> { if (!closed) done.accept(result,null); });
            } catch (Exception error) {
                main.post(() -> { if (!closed) done.accept(null,error); });
            }
        });
    }

    void runs(InspectorHistoryDatabase.Record request,Map<String,InspectorHistoryDatabase.Record> open,
              java.util.function.BiConsumer<List<InspectorServiceRun>,Exception> done) {
        if(journalScheduled) { main.removeCallbacks(flushJournal); flushJournal(); }
        lookup(db -> db.runs(request,open,System.currentTimeMillis()),done);
    }

    void journal(java.util.function.BiConsumer<InspectorEventJournal,Exception> done) {
        if(journalScheduled) { main.removeCallbacks(flushJournal); flushJournal(); }
        lookup(db -> db.journal(System.currentTimeMillis()),done);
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
                        {if(query.visible){if(query.ceiling==null){if(!query.loading)query.reload();}else query.poll();}}
                }
            });
        });
    }
    static String describe(Exception error) {
        return error.getClass().getSimpleName() + ": " + error.getMessage();
    }
    private static void put(Map<String,String> fields, String key, Object value) { if (value != null) fields.put(key, value.toString()); }
    static void observationFields(Map<String,String> fields, ProviderObservation sample) {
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
    }
    static InspectorHistoryDatabase.Record snapshot(ProviderObservation sample, ProviderConfiguration configuration,
                                                    PuntiviaLocation.IndoorState indoor, String task) {
        Map<String,String> fields = new LinkedHashMap<>(), arguments = new LinkedHashMap<>(), actual = new LinkedHashMap<>();
        observationFields(fields, sample);
        put(fields, "indoorState", indoor.name().toLowerCase(java.util.Locale.ROOT));
        if (configuration != null) {
            put(fields, "profile", configuration.single ? "single" : "watch");
            put(fields, "configurationSystem", configuration.coordinateSystem.identifier);
            put(fields, "configuredAtMs", configuration.configuredAtMs); put(fields, "processID", configuration.processId);
            put(fields, "providerVersion", configuration.providerVersion);
            configuration.arguments.forEach((key, value) -> arguments.put(key.name(), value));
            configuration.values.forEach((key, value) -> actual.put(key.name(), value));
        }
        put(fields, "backgroundTaskID", task);
        InspectorHistorySnapshot.sample(fields,sample,SESSION);
        return new InspectorHistoryDatabase.Record(
                SESSION + ":" + sample.attempt + ":" + sample.sequence, sample.receivedAtMs, sample.outcome, fields, arguments, actual);
    }
    private void append(ProviderObservation sample, ProviderConfiguration configuration, PuntiviaLocation.IndoorState indoor) {
        String task = taskForObservation == null ? null : taskForObservation.task(sample);
        InspectorHistoryDatabase.Record record = snapshot(sample,configuration,indoor,task);
        if(sample.details!=null&&sample.details.supplement()!=null&&!sample.details.supplement().extras.isEmpty()){
            transientExtras.put(record.id,sample.details.supplement().extras);
            while(transientExtras.size()>8)transientExtras.remove(transientExtras.keySet().iterator().next());
        }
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
    private void captureRequest(LocationRequestSnapshot request){
        java.util.Set<Long> bound=attempts.computeIfAbsent(request.id,id->new java.util.LinkedHashSet<>());
        if(request.attempt>0)bound.add(request.attempt);
        if(request.deliveredCount==1&&request.lastDelivered!=null)firstDelivered.putIfAbsent(request.id,request.lastDelivered.receivedAtMs);
        InspectorHistoryDatabase.Record record=InspectorHistorySnapshot.request(request,SESSION,firstDelivered.get(request.id),bound);
        pendingRequests.put(record.id,record);
        if(request.endedAtMs!=null){attempts.remove(request.id);firstDelivered.remove(request.id);}
        scheduleJournal();
    }
    private void captureEvents(java.util.List<DiagnosticEvent> events){
        for(DiagnosticEvent event:events){
            if(java.util.Arrays.asList("providerCallback","fixAccepted","sampleTimeRepeated","sampleOutOfOrder","networkCacheReplay").contains(event.stage))continue;
            InspectorHistoryDatabase.Record record=InspectorHistorySnapshot.event(event,SESSION);
            if(seenEvents.add(record.id))pendingEvents.put(record.id,record);
        }
        while(seenEvents.size()>128)seenEvents.remove(seenEvents.iterator().next());
        if(!pendingEvents.isEmpty()){scheduleJournal();}
    }
    private void scheduleJournal(){if(!journalScheduled){journalScheduled=true;main.postDelayed(flushJournal,100);}}
    private void flushJournal(){
        journalScheduled=false;
        if(closed||pendingRequests.isEmpty()&&pendingEvents.isEmpty())return;
        java.util.List<InspectorHistoryDatabase.Record> requests=new java.util.ArrayList<>(pendingRequests.values()),events=new java.util.ArrayList<>(pendingEvents.values());
        pendingRequests.clear();pendingEvents.clear();perform(db->db.saveRequests(requests,events,System.currentTimeMillis()));
    }
    @Override public void close() {
        if (closed) return;
        observer.close();requestObserver.close();eventObserver.close();main.removeCallbacks(flushJournal);flushJournal();closed = true;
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

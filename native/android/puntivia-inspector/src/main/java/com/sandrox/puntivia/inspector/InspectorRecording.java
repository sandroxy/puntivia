package com.sandrox.puntivia.inspector;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import java.io.File;
import java.util.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.*;

/** One recording can own several watches. No view, camera or activity is retained here. */
final class InspectorRecording {
    enum State { READY, RUNNING, PAUSED, BACKGROUND, FAILED, FULL, ENDED, INTERRUPTED }
    static final int LIMIT = 10_000;

    static final class Capture {
        final String id;
        String name;
        Kind lastEvent;
        long started, openedWall;
        int pauseCount;
        boolean backgroundAllowed;
        final List<long[]> backgroundSpans = new ArrayList<>();
        Long hiddenSince;
        private int lastBackgroundReceipts;

        // Count on demand once per closed interval, including any subsequently delivered observations.
        int lastBackgroundReceipts() {
            if (lastBackgroundReceipts < 0) {
                long[] span = backgroundSpans.get(backgroundSpans.size()-1);
                lastBackgroundReceipts = 0;
                for (InspectorTrackReports.Entry report : reports)
                    if (report.received >= span[0] && report.received < span[1]) lastBackgroundReceipts++;
            }
            return lastBackgroundReceipts;
        }

        // Visibility is evidence about a running span, never a pause or a section boundary.
        void visibility(boolean hidden, long wall) {
            index.event(hidden ? Kind.ENTER_BACKGROUND : Kind.RETURN_FOREGROUND,wall);
            if (hidden) hiddenSince = wall;
            else closeBackground(wall);
        }

        private void closeBackground(long wall) {
            if (hiddenSince != null && wall >= hiddenSince) {
                backgroundSpans.add(new long[]{hiddenSince, wall});
                lastBackgroundReceipts = -1;
            }
            hiddenSince = null;
        }

        boolean paused;
        Capture() { this(UUID.randomUUID().toString()); }
        private final InspectorRecordingIndex index;
        Capture(String id) { this.id = id; index = new InspectorRecordingIndex(id); }

        private boolean knownVisibility = true;
        InspectorBackgroundSnapshot distribution(InspectorRecordingArchive archive) throws java.io.IOException {
            archive.verify(index);
            return new InspectorBackgroundSnapshot(index,reports,knownVisibility);
        }

        InspectorTrack review(InspectorRecordingArchive archive, InspectorBackgroundSnapshot.Period part) throws java.io.IOException {
            archive.verify(index);
            return reader.slice(part.first,part.limit,index);
        }

        // The caller checks for a sealed summary before dispatching to the archive worker.
        InspectorTrack review(InspectorRecordingArchive archive) throws java.io.IOException {
            archive.verify(index);
            return reader.finish(index);
        }

        void restore(Event event) {
            if (event.kind == Kind.OPEN) {
                if (event.row == null || !event.row.fields.containsKey("continueInBackground")) knownVisibility = false;
                backgroundAllowed = event.row != null && "true".equals(event.row.fields.get("continueInBackground"));
                begin(0,event.wall,null);
            } else if (event.kind == Kind.ENTER_BACKGROUND || event.kind == Kind.RETURN_FOREGROUND)
                visibility(event.kind == Kind.ENTER_BACKGROUND,event.wall);
            else if (event.kind == Kind.REPORT) append(event.row,event.recovered);
            else mark(event.kind,event.wall,event.row);
            accumulated=event.active;
            frozen=event.wall;
            lastEvent=event.kind;
        }

        // A failed subscription may have no provider report at all.
        final List<Event> interruptions = new ArrayList<>();

        void mark(Kind kind, long wall, InspectorHistoryDatabase.Record issue) {
            closeBackground(wall);
            if (kind == Kind.FAILURE) interruptions.add(new Event(kind,wall,accumulated,issue,false));
            index.event(kind,wall);
            if (kind == Kind.END || kind == Kind.FULL) {
                if (paused && wall>frozen) pauses.add(new long[]{frozen,wall});
                paused=false;
            } else if (!paused) {
                if (kind != Kind.FAILURE) pauseCount++;
                paused=true;
            }
            frozen=wall;
            lastEvent=kind;
        }

        int sections() { return reader.sections(path); }

        final List<InspectorTrack.Vertex> path = new ArrayList<>();
        private final InspectorTrack.Reader reader = new InspectorTrack.Reader(LIMIT);
        final List<InspectorTrackReports.Entry> reports = reader.reports();
        final List<long[]> pauses = new ArrayList<>();
        int discarded, errors, since;
        long accumulated, opened, frozen;
        InspectorTrackReports.Entry latest;
        Long staleAfter;

        void begin(long now, long wall, Long timeout) {
            index.event(Kind.OPEN,wall);
            openedWall=wall;
            if (started == 0) started = wall;
            if (frozen != 0 && wall > frozen) {
                pauses.add(new long[]{frozen,wall});
            }
            paused = false;
            since = reports.size();
            latest = null;
            staleAfter = timeout;
            opened = now;
            reader.startSection();
        }

        void pause(long now, long wall) {
            accumulated += Math.max(0,now-opened);
            frozen = wall;
        }

        void append(InspectorHistoryDatabase.Record row, boolean recovered) {
            InspectorTrackReports.Entry entry = reader.append(row,path,recovered);
            index.report(row);
            if (lastBackgroundReceipts >= 0 && !backgroundSpans.isEmpty()) {
                long[] span = backgroundSpans.get(backgroundSpans.size()-1);
                if (entry.received >= span[0] && entry.received < span[1]) lastBackgroundReceipts++;
            }
            if ("accepted".equals(entry.category)) latest = entry;
            else if ("discarded".equals(entry.category)) discarded++;
            else errors++;
        }

        Double distance() { return path.isEmpty() ? null : path.get(path.size()-1).distance; }
        boolean fresh(long now) {
            return latest != null && (staleAfter == null || now - (latest.sampled == null ? latest.received : latest.sampled) < staleAfter);
        }
    }

    State state = State.READY;
    Capture capture = new Capture();
    LocationProblem error;
    Runnable changed, limitReached;
    private final Set<Runnable> observers = new LinkedHashSet<>();
    void observeStatus(Runnable observer) { observers.add(observer); }
    void removeStatusObserver(Runnable observer) { observers.remove(observer); }
    private void publishStatus() {
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }
    private Subscription observer, watch, deliveryLease;
    boolean deliveryReady;
    boolean backgroundFailure() {
        return state == State.FAILED && error != null && "background".equals(error.stage);
    }
    void selectBackground(boolean enabled) {
        if (state != State.READY && !backgroundFailure()) return;
        capture.backgroundAllowed = enabled;
        notifyStatus();
    }

    void visibility(boolean hidden) {
        if (!running()) return;
        if (!capture.backgroundAllowed) {
            if (hidden) stop(State.BACKGROUND);
            return;
        }
        if (hidden == (capture.hiddenSince != null)) return;
        long wall = System.currentTimeMillis();
        capture.visibility(hidden,wall);
        writer.submit(capture.id,new Event(hidden ? Kind.ENTER_BACKGROUND : Kind.RETURN_FOREGROUND,
                wall,elapsed(),null,false));
        if (!hidden) notifyStatus();
    }

    void accessLost(boolean permission) {
        if (running()) fail(generation, new LocationProblem(permission ? "servicesDisabled" : "permissionDenied",
                "recording", "Location access lost"));
    }
    private long generation;

    final boolean persistent;
    private final File file;
    private InspectorRecordingWriter writer;
    boolean loading, saving, nearLimit;
    private boolean loaded;
    private String pendingName;
    Exception storageError;

    InspectorRecording() { this(null); }
    InspectorRecording(File file) {
        this.file=file;
        persistent=file!=null;
    }

    // The library never replaces the active recorder's capture.
    private InspectorRecording libraryOwner;
    private Item archived;
    // Navigation context only. Never narrow the capture or its playback.
    InspectorCaptureLinks.Match sourceSection;
    final Set<Runnable> libraryReaders = new LinkedHashSet<>();

    InspectorRecording snapshot(Item item, Capture result) {
        InspectorRecording model = new InspectorRecording(file);
        model.libraryOwner=this;
        model.archived=item;
        model.loaded=true;
        model.capture=result;
        model.state=finalState(result);
        return model;
    }

    private static State finalState(Capture value) {
        return value.lastEvent==Kind.END ? State.ENDED : value.lastEvent==Kind.FULL ? State.FULL : State.INTERRUPTED;
    }

    boolean browsing() { return archived!=null; }

    // Unfinished work and unsaved data can be reopened. Reading an archive or
    // renaming an already sealed recording never creates an active task.
    boolean hasTask() { return !browsing() && pendingName==null && protectedID()!=null; }

    String protectedID() {
        return state!=State.READY && (!ended() || saving || storageError!=null) ? capture.id : null;
    }

    private InspectorRecordingWriter storage() {
        if (writer==null) writer=new InspectorRecordingWriter(file,this);
        return writer;
    }

    <T> void access(InspectorRecordingWriter.Work<T> work, InspectorRecordingWriter.Result<T> callback) {
        InspectorRecordingWriter source=storage();
        source.perform(work,(result,failure) -> {
            if (writer==source) callback.receive(result,failure);
        });
    }

    long libraryRevision;
    void libraryChanged() {
        libraryRevision++;
        for (Runnable reader : new ArrayList<>(libraryReaders)) reader.run();
    }

    // The result belongs to the retained summary, even if Android replaces its window mid-write.
    boolean deleted;
    Exception deletionError;

    void delete() {
        if (!browsing() || saving || deleted) return;
        deletionError=null;
        InspectorRecording owner=libraryOwner;
        String id=archived.id, protectedID=owner.protectedID();
        saving=true;
        notifyStatus();
        InspectorRecordingWriter store=owner.storage();
        owner.access(db -> store.delete(db,id,archived.entries,protectedID),(near,failure) -> {
            saving=false;
            deleted=failure==null;
            deletionError=failure;
            if (deleted) {
                owner.nearLimit=near;
                if (id.equals(owner.capture.id)) {
                    owner.newRecording();
                    owner.loaded=false;
                    owner.prepare();
                }
                owner.libraryChanged();
            }
            notifyStatus();
        });
    }

    boolean ended() { return state==State.ENDED || state==State.FULL || state==State.INTERRUPTED; }
    void prepare() {
        if (loaded || loading || browsing()) return;
        loading=true;
        storageError=null;
        storage().latest();
        notifyStatus();
    }

    void loaded(InspectorRecordingWriter source, Capture result, boolean near, Exception failure) {
        if (source!=writer) return;
        loading=false;
        loaded=failure==null;
        storageError=failure;
        nearLimit=near;
        if (result!=null) {
            capture=result;
            state=finalState(result);
        }
        notifyStatus();
    }

    void written(InspectorRecordingWriter source, String id, boolean near, boolean finished, Exception failure) {
        if (source!=writer || !capture.id.equals(id)) return;
        if (finished || failure!=null) saving=false;
        storageError=failure;
        nearLimit=near;
        if (finished && failure==null) {
            Capture sealed=capture;
            access(db -> db.index(sealed),(preview,issue) -> {
                if (issue!=null) android.util.Log.w("Puntivia","Could not index recording",issue);
            });
            libraryChanged();
        }
        if (failure!=null && !ended()) stop(State.ENDED);
        else notifyStatus();
    }

    void rename(String name) {
        if (!ended() || saving || (storageError!=null && pendingName==null) || name.trim().isEmpty()) return;
        pendingName=name.trim();
        saving=true;
        storageError=null;
        if (browsing()) {
            String title=pendingName;
            libraryOwner.access(db -> { db.rename(capture.id,title); return title; },
                    (value,failure) -> renamed(null,capture.id,title,failure));
        } else writer.rename(capture.id,pendingName);
        notifyStatus();
    }

    void renamed(InspectorRecordingWriter source,String id,String name,Exception failure) {
        if (source!=writer || !capture.id.equals(id)) return;
        if (failure==null) {
            capture.name=name;
            pendingName=null;
            InspectorRecording owner=browsing() ? libraryOwner : this;
            if (browsing() && owner.capture.id.equals(id)) {
                owner.capture.name=name;
                owner.notifyStatus();
            }
            owner.libraryChanged();
        }
        saving=false;
        storageError=failure;
        notifyStatus();
    }

    boolean renameFailed() { return pendingName!=null && storageError!=null; }

    void retryStorage() {
        if (!loaded) prepare();
        else if (pendingName!=null) rename(pendingName);
        else {
            saving=true;
            storageError=null;
            writer.retry(capture.id);
            notifyStatus();
        }
    }

    void newRecording() {
        if (browsing() || !ended() || saving || storageError!=null) return;
        capture=new Capture();
        state=State.READY;
        error=null;
        notifyStatus();
    }

    boolean running() { return state == State.RUNNING; }

    long elapsed() {
        return capture.accumulated + (running() ? Math.max(0,SystemClock.elapsedRealtime()-capture.opened) : 0);
    }

    void start(PuntiviaLocation runtime, InspectorRequestPolicy policy, InspectorBackgroundDelivery delivery) {
        if (!loaded || running() || ended() || saving || storageError!=null) return;
        long token = ++generation;
        state = State.RUNNING;
        error = null;
        capture.begin(SystemClock.elapsedRealtime(),System.currentTimeMillis(),policy.staleAfterMs);
        try {
            observer = runtime.observeProviderObservations((sample,configuration) -> {
                if (token != generation || watch == null || !sample.requestIDs.contains(watch.requestId())) return;
                try {
                    boolean waiting = capture.latest == null;
                    boolean recovered = recovered(runtime,sample);
                    InspectorHistoryDatabase.Record row=InspectorHistory.snapshot(sample,configuration,runtime.indoorState(),null);
                    capture.append(row,recovered);
                    writer.submit(capture.id,new Event(Kind.REPORT,row.receivedAtMs,elapsed(),row,recovered));
                    if (waiting && capture.latest != null) publishStatus();
                    if (capture.reports.size() >= LIMIT) stop(State.FULL);
                    else if (changed != null) changed.run();
                } catch (LocationProblem problem) { fail(token,problem); }
            });
            watch = runtime.watch(policy.firstFixTimeoutMs,new PuntiviaLocation.Listener() {
                // Only the observation stream carries the exact request membership and rejected callbacks.
                @Override public void onFix(LocationFix fix) {}
                @Override public void onError(LocationProblem problem) {
                    // Let an already queued terminal observation reach its own span first.
                    new Handler(Looper.getMainLooper()).post(() -> fail(token,problem));
                }
            });
            if (watch.requestId() == null)
                throw new LocationProblem("invalidRequest","recording","Missing watch identifier");
            openSpan(policy);
            if (capture.backgroundAllowed) {
                deliveryLease = delivery.join(problem -> {
                    if (generation != token || !running()) return;
                    if (problem != null) { fail(token,problem); return; }
                    deliveryReady = true;
                    notifyStatus();
                });
                delivery.activate(runtime);
            }
            notifyStatus();
        } catch (LocationProblem problem) {
            openSpan(policy);
            fail(token,problem);
        }
    }

    private void openSpan(InspectorRequestPolicy policy) {
        Map<String,String> fields = new LinkedHashMap<>();
        fields.put("session",InspectorHistory.SESSION);
        fields.put("continueInBackground",Boolean.toString(capture.backgroundAllowed));
        fields.put("firstFixTimeoutMs",String.valueOf(policy.firstFixTimeoutMs));
        if (policy.staleAfterMs!=null) fields.put("staleAfterMs",String.valueOf(policy.staleAfterMs));
        if (watch!=null && watch.requestId()!=null)
            fields.put("request",InspectorHistory.SESSION+":request:"+watch.requestId());
        ProviderConfiguration config=watch==null ? null : watch.configuration();
        Map<String,String> arguments=new LinkedHashMap<>(), actual=new LinkedHashMap<>();
        if (config!=null) {
            config.arguments.forEach((k,v)->arguments.put(k.name(),v));
            config.values.forEach((k,v)->actual.put(k.name(),v));
        }
        InspectorHistoryDatabase.Record opening=new InspectorHistoryDatabase.Record(capture.id,capture.openedWall,"open",
                fields,arguments,actual);
        writer.submit(capture.id,new Event(Kind.OPEN,capture.openedWall,capture.accumulated,opening,false));
    }

    // Like history, only a confirmed automatic restart produces a gap between attempts.
    private boolean recovered(PuntiviaLocation runtime, ProviderObservation sample) {
        if (capture.reports.size() <= capture.since) return false;
        InspectorTrackReports.Entry previous = capture.reports.get(capture.reports.size()-1);
        if (!String.valueOf(sample.attempt-1).equals(previous.attempt)) return false;
        for (DiagnosticEvent event : runtime.recentDiagnostics()) {
            if (event.attempt == sample.attempt-1 && "recoveryRestart".equals(event.stage)
                    && event.recordedAtMs >= previous.received && event.recordedAtMs <= sample.receivedAtMs) return true;
        }
        return false;
    }

    private void fail(long token, LocationProblem problem) {
        if (generation != token || !running()) return;
        error = problem;
        stop(State.FAILED);
    }

    void stop(State next) {
        if (ended() || state==State.READY || (!running() && next != State.ENDED)) return;
        long wall=System.currentTimeMillis();
        if (running()) capture.pause(SystemClock.elapsedRealtime(),wall);
        Kind kind = next==State.ENDED ? Kind.END : next==State.FULL ? Kind.FULL : next==State.FAILED ?
                Kind.FAILURE : next==State.BACKGROUND ? Kind.BACKGROUND : Kind.PAUSE;
        InspectorHistoryDatabase.Record problem=null;
        if (next==State.FAILED && error!=null) {
            Map<String,String> fields=new HashMap<>();
            fields.put("stage",error.stage);
            if (error.nativeCode!=null) fields.put("nativeCode",error.nativeCode.toString());
            problem=new InspectorHistoryDatabase.Record(capture.id,wall,error.code,fields,Collections.emptyMap(),Collections.emptyMap());
        }
        capture.mark(kind,wall,problem);
        saving=(kind==Kind.END || kind==Kind.FULL) && storageError==null;
        writer.submit(capture.id,new Event(kind,wall,capture.accumulated,problem,false));
        generation++;
        state = next;
        release();
        notifyStatus();
        if (next == State.FULL && limitReached != null) limitReached.run();
    }

    void clear() {
        generation++;
        release();
        if (writer!=null) writer.release(capture.id);
        writer=null;
        libraryChanged();
        loading=loaded=saving=nearLimit=false;
        pendingName=null;
        storageError=null;
        capture = new Capture();
        error = null;
        state = State.READY;
        notifyStatus();
    }

    private void release() {
        if (deliveryLease != null) deliveryLease.close();
        deliveryLease = null;
        deliveryReady = false;
        if (observer != null) observer.close();
        if (watch != null) watch.close();
        observer = watch = null;
    }

    private void notifyStatus() {
        publishStatus();
        if (changed != null) changed.run();
    }
}

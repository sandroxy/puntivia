package com.sandrox.puntivia.inspector;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import java.io.File;
import java.util.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.*;

/** One foreground recording can own several watches. No view, camera or activity is retained here. */
final class InspectorRecording {
    enum State { READY, RUNNING, PAUSED, BACKGROUND, FAILED, FULL, ENDED, INTERRUPTED }
    static final int LIMIT = 10_000;

    static final class Capture {
        final String id;
        String name;
        Kind lastEvent;
        long started, openedWall;
        int pauseCount;
        boolean paused;
        Capture() { this(UUID.randomUUID().toString()); }
        Capture(String id) { this.id = id; }

        void restore(Event event) {
            if (event.kind == Kind.OPEN) begin(0,event.wall,null);
            else if (event.kind == Kind.REPORT) append(event.row,event.recovered);
            else mark(event.kind,event.wall);
            accumulated=event.active;
            frozen=event.wall;
            lastEvent=event.kind;
        }

        void mark(Kind kind, long wall) {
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
    Runnable changed, statusChanged;
    private Subscription observer, watch;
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

    boolean ended() { return state==State.ENDED || state==State.FULL || state==State.INTERRUPTED; }
    void prepare() {
        if (loaded || loading) return;
        loading=true;
        storageError=null;
        if (writer==null) writer=new InspectorRecordingWriter(file,this);
        writer.latest();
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
            state=result.lastEvent==Kind.END ? State.ENDED : result.lastEvent==Kind.FULL ? State.FULL : State.INTERRUPTED;
        }
        notifyStatus();
    }

    void written(InspectorRecordingWriter source, String id, boolean near, boolean finished, Exception failure) {
        if (source!=writer || !capture.id.equals(id)) return;
        if (finished || failure!=null) saving=false;
        storageError=failure;
        nearLimit=near;
        if (failure!=null && !ended()) stop(State.ENDED);
        else notifyStatus();
    }

    void rename(String name) {
        if (!ended() || saving || (storageError!=null && pendingName==null) || name.trim().isEmpty()) return;
        pendingName=name.trim();
        saving=true;
        storageError=null;
        writer.rename(capture.id,pendingName);
        notifyStatus();
    }

    void renamed(InspectorRecordingWriter source,String id,String name,Exception failure) {
        if (source!=writer || !capture.id.equals(id)) return;
        if (failure==null) { capture.name=name; pendingName=null; }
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
        if (!ended() || saving || storageError!=null) return;
        capture=new Capture();
        state=State.READY;
        error=null;
        notifyStatus();
    }

    boolean running() { return state == State.RUNNING; }

    long elapsed() {
        return capture.accumulated + (running() ? Math.max(0,SystemClock.elapsedRealtime()-capture.opened) : 0);
    }

    void start(PuntiviaLocation runtime, InspectorRequestPolicy policy) {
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
                    if (waiting && capture.latest != null && statusChanged != null) statusChanged.run();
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
            notifyStatus();
        } catch (LocationProblem problem) {
            openSpan(policy);
            fail(token,problem);
        }
    }

    private void openSpan(InspectorRequestPolicy policy) {
        Map<String,String> fields = new LinkedHashMap<>();
        fields.put("session",InspectorHistory.SESSION);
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
        capture.mark(kind,wall);
        InspectorHistoryDatabase.Record problem=null;
        if (next==State.FAILED && error!=null) {
            Map<String,String> fields=new HashMap<>();
            fields.put("stage",error.stage);
            if (error.nativeCode!=null) fields.put("nativeCode",error.nativeCode.toString());
            problem=new InspectorHistoryDatabase.Record(capture.id,wall,error.code,fields,Collections.emptyMap(),Collections.emptyMap());
        }
        saving=(kind==Kind.END || kind==Kind.FULL) && storageError==null;
        writer.submit(capture.id,new Event(kind,wall,capture.accumulated,problem,false));
        generation++;
        state = next;
        release();
        notifyStatus();
    }

    void clear() {
        generation++;
        release();
        if (writer!=null) writer.release(capture.id);
        writer=null;
        loading=loaded=saving=nearLimit=false;
        pendingName=null;
        storageError=null;
        capture = new Capture();
        error = null;
        state = State.READY;
        notifyStatus();
    }

    private void release() {
        if (observer != null) observer.close();
        if (watch != null) watch.close();
        observer = watch = null;
    }

    private void notifyStatus() {
        if (statusChanged != null) statusChanged.run();
        if (changed != null) changed.run();
    }
}

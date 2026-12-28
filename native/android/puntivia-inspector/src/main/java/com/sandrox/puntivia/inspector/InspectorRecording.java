package com.sandrox.puntivia.inspector;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import java.util.*;

/** One foreground recording can own several watches. No view, camera or activity is retained here. */
final class InspectorRecording {
    enum State { READY, RUNNING, PAUSED, BACKGROUND, FAILED, FULL, ENDED }
    static final int LIMIT = 10_000;

    static final class Capture {
        final String id = UUID.randomUUID().toString();
        final List<InspectorTrack.Vertex> path = new ArrayList<>();
        private final InspectorTrack.Reader reader = new InspectorTrack.Reader(LIMIT);
        final List<InspectorTrackReports.Entry> reports = reader.reports();
        final List<long[]> pauses = new ArrayList<>();
        int discarded, errors, since;
        long accumulated, opened, frozen;
        InspectorTrackReports.Entry latest;
        Long staleAfter;

        void begin(long now, long wall, Long timeout) {
            if (frozen != 0 && wall > frozen) {
                pauses.removeIf(span -> span[1] < wall-60_000);
                pauses.add(new long[]{frozen,wall});
            }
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

    boolean running() { return state == State.RUNNING; }

    long elapsed() {
        return capture.accumulated + (running() ? Math.max(0,SystemClock.elapsedRealtime()-capture.opened) : 0);
    }

    void start(PuntiviaLocation runtime, InspectorRequestPolicy policy) {
        if (running()) return;
        if (state == State.ENDED || state == State.FULL) capture = new Capture();
        long token = ++generation;
        state = State.RUNNING;
        error = null;
        capture.begin(SystemClock.elapsedRealtime(),System.currentTimeMillis(),policy.staleAfterMs);
        observer = runtime.observeProviderObservations((sample,configuration) -> {
            if (token != generation || watch == null || !sample.requestIDs.contains(watch.requestId())) return;
            Map<String,String> fields = new LinkedHashMap<>();
            InspectorHistory.observationFields(fields,sample);
            fields.put("session",InspectorHistory.SESSION);
            if (sample.details != null && sample.details.speedMetersPerSecond != null)
                fields.put("speedMetersPerSecond",String.valueOf(sample.details.speedMetersPerSecond));
            try {
                boolean waiting = capture.latest == null;
                boolean recovered = recovered(runtime,sample);
                capture.append(new InspectorHistoryDatabase.Record(
                        InspectorHistory.SESSION + ":" + sample.attempt + ":" + sample.sequence,
                        sample.receivedAtMs,sample.outcome,fields,Collections.emptyMap(),Collections.emptyMap()),recovered);
                if (waiting && capture.latest != null && statusChanged != null) statusChanged.run();
                if (capture.reports.size() >= LIMIT) stop(State.FULL);
                else if (changed != null) changed.run();
            } catch (LocationProblem problem) { fail(token,problem); }
        });
        try {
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
            notifyStatus();
        } catch (LocationProblem problem) { fail(token,problem); }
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
        if (!running() && next != State.ENDED) return;
        if (running()) capture.pause(SystemClock.elapsedRealtime(),System.currentTimeMillis());
        generation++;
        state = next;
        release();
        notifyStatus();
    }

    void clear() {
        generation++;
        release();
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

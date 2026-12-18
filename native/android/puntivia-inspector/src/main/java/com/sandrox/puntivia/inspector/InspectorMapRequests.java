package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.function.Consumer;

/** Keeps the map's foreground watch independent of one-time camera moves. */
final class InspectorMapRequests {
    private enum Phase { IDLE, WATCHING, FAILED }
    interface Source {
        Subscription watch(Consumer<PuntiviaLocation.Freshness> freshness, PuntiviaLocation.Listener listener);
    }
    interface Listener {
        void onFix(LocationFix fix);
        void onError(LocationProblem problem);
        void onStale();
        void onState();
    }
    private final InspectorMapSamples samples = new InspectorMapSamples();
    private final Source source;
    private final Listener listener;
    private Subscription request;
    private long generation;
    private Phase phase = Phase.IDLE;
    private boolean initialFocus = true;
    private Long centerDeadline;

    InspectorMapRequests(PuntiviaLocation runtime, InspectorRequestPolicy policy, Listener listener) {
        this((freshness, reply) -> policy.staleAfterMs == null
                ? runtime.watch(policy.firstFixTimeoutMs, LocationRequestSnapshot.Origin.MAP, reply)
                : runtime.watch(policy.firstFixTimeoutMs, policy.staleAfterMs, LocationRequestSnapshot.Origin.MAP, freshness, reply),
                listener);
    }
    InspectorMapRequests(Source source, Listener listener) { this.source = source; this.listener = listener; }
    boolean running() { return phase == Phase.WATCHING; }
    boolean waitingForCenter() { return centerDeadline != null; }

    /** Returns true when the visible fix can be centered without waiting for a callback. */
    boolean recenter(boolean current, long nowMs, long timeoutMs) {
        initialFocus = false;
        if (running() && current) {
            centerDeadline = null;
            return true;
        }
        if (!waitingForCenter()) centerDeadline = nowMs + timeoutMs;
        if (phase == Phase.FAILED) phase = Phase.IDLE;
        resume();
        return false;
    }

    void clearSamples() { samples.clear(); }
    void resetCamera() { initialFocus = true; centerDeadline = null; }
    void cancelFocus() { initialFocus = false; centerDeadline = null; }
    boolean takeFocus(boolean fresh) {
        if (!fresh || (!initialFocus && !waitingForCenter())) return false;
        cancelFocus();
        return true;
    }
    // Only the camera wait expires. The watch retains its own timeout and recovery policy.
    boolean expireCenter(long nowMs) {
        if (centerDeadline == null || nowMs < centerDeadline) return false;
        centerDeadline = null;
        return true;
    }
    void resume() {
        if (phase != Phase.IDLE) return;
        final long token = ++generation;
        samples.beginWatch();
        phase = Phase.WATCHING;
        try {
            Subscription handle = source.watch(freshness -> {
                if (generation == token && running() && freshness == PuntiviaLocation.Freshness.STALE)
                    listener.onStale();
            }, new PuntiviaLocation.Listener() {
                public void onFix(LocationFix fix) {
                    if (generation == token && running() && samples.accept(token, fix)) listener.onFix(fix);
                }
                public void onError(LocationProblem problem) {
                    if (generation == token && running()) fail(problem);
                }
            });
            if (generation == token && running()) request = handle; else handle.close();
        } catch (LocationProblem problem) {
            if (generation == token && running()) fail(problem);
            return;
        }
        if (generation == token && running()) listener.onState();
    }
    private void fail(LocationProblem problem) {
        request = null;
        phase = Phase.FAILED;
        centerDeadline = null;
        listener.onError(problem);
        listener.onState();
    }
    void stop() {
        generation++;
        Subscription handle = request;
        request = null; phase = Phase.IDLE;
        centerDeadline = null;
        if (handle != null) handle.close();
        listener.onState();
    }
}

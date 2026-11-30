package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.function.Consumer;

/** Owns one foreground map request. Cancelled callbacks cannot restart acquisition or update the map. */
final class InspectorMapRequests {
    enum Phase { IDLE, WATCHING, REFRESHING, FAILED }
    interface Source {
        Subscription watch(Consumer<PuntiviaLocation.Freshness> freshness, PuntiviaLocation.Listener listener);
        Subscription locate(PuntiviaLocation.Listener listener);
    }
    interface Listener {
        void onFix(LocationFix fix, boolean refreshed);
        void onError(LocationProblem problem, boolean refreshed);
        void onStale();
        void onState();
    }
    private final Source source;
    private final Listener listener;
    private Subscription request;
    private long generation;
    private Phase phase = Phase.IDLE;

    InspectorMapRequests(PuntiviaLocation runtime, InspectorRequestPolicy policy, Listener listener) {
        this(new Source() {
            public Subscription watch(Consumer<PuntiviaLocation.Freshness> freshness, PuntiviaLocation.Listener reply) {
                return policy.staleAfterMs == null
                        ? runtime.watch(policy.firstFixTimeoutMs, LocationRequestSnapshot.Origin.MAP, reply)
                        : runtime.watch(policy.firstFixTimeoutMs, policy.staleAfterMs, LocationRequestSnapshot.Origin.MAP, freshness, reply);
            }
            public Subscription locate(PuntiviaLocation.Listener reply) {
                return runtime.locate(policy.firstFixTimeoutMs, LocationRequestSnapshot.Origin.MAP, reply);
            }
        }, listener);
    }
    InspectorMapRequests(Source source, Listener listener) { this.source = source; this.listener = listener; }
    Phase phase() { return phase; }
    boolean running() { return phase == Phase.WATCHING || phase == Phase.REFRESHING; }
    void resume() {
        if (phase != Phase.IDLE) return;
        final long token = ++generation;
        phase = Phase.WATCHING;
        try {
            Subscription handle = source.watch(freshness -> {
                if (generation == token && phase == Phase.WATCHING && freshness == PuntiviaLocation.Freshness.STALE)
                    listener.onStale();
            }, new PuntiviaLocation.Listener() {
                public void onFix(LocationFix fix) {
                    if (generation == token && phase == Phase.WATCHING) listener.onFix(fix, false);
                }
                public void onError(LocationProblem problem) {
                    if (generation != token || phase != Phase.WATCHING) return;
                    request = null; phase = Phase.FAILED;
                    listener.onError(problem, false); listener.onState();
                }
            });
            if (generation == token && phase == Phase.WATCHING) request = handle; else handle.close();
        } catch (LocationProblem problem) {
            phase = Phase.FAILED; listener.onError(problem, false);
        }
        listener.onState();
    }
    void refresh() {
        if (phase == Phase.REFRESHING) return;
        stop();
        final long token = generation;
        phase = Phase.REFRESHING;
        try {
            Subscription handle = source.locate(new PuntiviaLocation.Listener() {
                public void onFix(LocationFix fix) { finish(token, fix, null); }
                public void onError(LocationProblem problem) { finish(token, null, problem); }
            });
            if (generation == token && phase == Phase.REFRESHING) request = handle; else handle.close();
        } catch (LocationProblem problem) { finish(token, null, problem); }
        listener.onState();
    }
    private void finish(long token, LocationFix fix, LocationProblem problem) {
        if (generation != token || phase != Phase.REFRESHING) return;
        request = null; phase = Phase.IDLE;
        if (problem == null) listener.onFix(fix, true); else listener.onError(problem, true);
        if (generation == token && phase == Phase.IDLE) resume();
    }
    void stop() {
        generation++;
        Subscription handle = request;
        request = null; phase = Phase.IDLE;
        if (handle != null) handle.close();
        listener.onState();
    }
}

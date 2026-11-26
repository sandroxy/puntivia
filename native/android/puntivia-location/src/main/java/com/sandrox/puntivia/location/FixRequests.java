package com.sandrox.puntivia.location;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Main-thread collection. A listener may synchronously cancel itself or start another request. */
final class FixRequests {
    interface Listener {
        void fix(LocationFix fix);
        void failed(LocationProblem problem);
    }

    private static final class Request {
        final boolean once;
        final Listener listener;
        Runnable clearDeadline;
        LocationProblem lastRejection;

        void disarm() {
            if (clearDeadline == null) return;
            clearDeadline.run();
            clearDeadline = null;
        }

        Request(boolean once, Listener listener, Runnable clearDeadline) {
            this.once = once;
            this.listener = listener;
            this.clearDeadline = clearDeadline;
        }
    }

    private final Map<Long, Request> live = new LinkedHashMap<>();
    private final Runnable becameEmpty;

    FixRequests(Runnable becameEmpty) { this.becameEmpty = becameEmpty; }

    void add(long id, boolean once, Listener listener, Runnable clearDeadline) {
        live.put(id, new Request(once, listener, clearDeadline));
    }

    void cancel(long id) {
        Request request = live.remove(id);
        if (request == null) return;
        request.disarm();
        if (live.isEmpty()) becameEmpty.run();
    }

    private void fail(long id, LocationProblem error) {
        Request request = live.get(id);
        if (request == null) return;
        cancel(id);
        request.listener.failed(error);
    }

    void expire(long id) {
        Request request = live.get(id);
        if (request == null || request.clearDeadline == null) return;
        fail(id, request.lastRejection != null ? request.lastRejection
                : new LocationProblem("timeout", "firstFix", "First fix deadline expired"));
    }

    /** A rejected sample belongs only to requests that were waiting when it arrived. */
    void rejectSample(LocationProblem error, boolean endsActiveWatch) {
        for (long id : new ArrayList<>(live.keySet())) {
            Request request = live.get(id);
            if (request == null) continue;
            if (request.clearDeadline != null) request.lastRejection = error;
            else if (endsActiveWatch) fail(id, error);
        }
    }

    void failAll(LocationProblem error) {
        if (live.isEmpty()) return;
        ArrayList<Request> pending = new ArrayList<>(live.values());
        live.clear();
        for (Request request : pending) request.disarm();
        becameEmpty.run();
        for (Request request : pending) request.listener.failed(error);
    }

    void deliver(LocationFix fix) {
        for (long id : new ArrayList<>(live.keySet())) {
            Request request = live.get(id);
            if (request == null) continue;
            if (request.once) cancel(id);
            else {
                request.disarm();
                request.lastRejection = null;
            }
            request.listener.fix(fix);
        }
    }
}

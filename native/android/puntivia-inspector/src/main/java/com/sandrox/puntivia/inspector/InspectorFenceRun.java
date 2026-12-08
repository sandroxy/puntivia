package com.sandrox.puntivia.inspector;

import java.util.*;

/** A region's monitoring run, independent of its zero or more inside visits. */
final class InspectorFenceRun {
    final String id, session, region;
    Long requested, started, finished;
    long updated;
    String status = "preparing", reason;
    final List<String> events = new ArrayList<>();
    InspectorFenceRun(String session, String region, long received) {
        id = session + ":" + Objects.toString(region, ""); this.session = session; this.region = region; updated = received;
    }
    InspectorFenceRun(InspectorFenceRun r) {
        id = r.id; session = r.session; region = r.region; requested = r.requested; started = r.started;
        finished = r.finished; updated = r.updated; status = r.status; reason = r.reason; events.addAll(r.events);
    }
    Long duration() { return started != null && finished != null && finished >= started ? finished - started : null; }
    void consume(InspectorFenceProjection.Event e) {
        events.add(e.id); updated = e.received;
        switch (e.kind) {
            case "start": case "requested": if (requested == null) requested = e.received; break;
            case "registered": if (started == null) started = e.received; status = "running"; break;
            case "enter": case "exit": case "stay": case "initialInside": case "initialOutside": status = "running"; break;
            case "stop": finished = e.received; status = "stopped"; reason = e.evidence.get("reason"); break;
            case "failed": case "interrupted": status = e.kind; reason = e.evidence.getOrDefault("reason", e.kind.equals("failed") ? "providerFailure" : null); break;
        }
    }

    /** Replays receipt order; shared lifecycle events belong to each region in the batch. */
    static final class Projection {
        private final Map<String, InspectorFenceRun> runs = new LinkedHashMap<>();
        private final Map<String, List<InspectorFenceRun>> sessions = new HashMap<>();
        private final Map<String, List<InspectorFenceProjection.Event>> shared = new HashMap<>();
        private final Map<String, Long> live = new LinkedHashMap<>();
        private final Set<String> closed = new HashSet<>();
        List<InspectorFenceRun> records() {
            List<InspectorFenceRun> result = new ArrayList<>();
            for (InspectorFenceRun run : runs.values()) if (run.region != null || sessions.get(run.session).size() == 1) result.add(run);
            return result;
        }
        void consume(InspectorFenceProjection.Event e) {
            if (!closed.contains(e.session)) live.put(e.session, e.received);
            if (e.region == null && (e.kind.equals("stop") || e.kind.equals("failed")
                || Arrays.asList("hostClosed", "consentWithdrawn", "processEnded").contains(e.evidence.get("reason")))) {
                live.remove(e.session); closed.add(e.session);
            }
            if (e.region == null) {
                if (!sessions.containsKey(e.session)) add(e.session, e.region, e.received);
                for (InspectorFenceRun run : sessions.get(e.session)) run.consume(e);
                shared.computeIfAbsent(e.session, k -> new ArrayList<>()).add(e);
            } else {
                String key = e.session + ":" + e.region;
                if (!runs.containsKey(key)) {
                    if (!sessions.containsKey(e.session)) add(e.session, null, e.received);
                    InspectorFenceRun run = add(e.session, e.region, e.received);
                    for (InspectorFenceProjection.Event previous : shared.getOrDefault(e.session, Collections.emptyList())) {
                        if (!e.kind.equals("requested") || !previous.kind.equals("start")) run.consume(previous);
                    }
                }
                runs.get(key).consume(e);
            }
        }
        private InspectorFenceRun add(String session, String region, long received) {
            InspectorFenceRun run = new InspectorFenceRun(session, region, received); runs.put(run.id, run);
            sessions.computeIfAbsent(session, k -> new ArrayList<>()).add(run); return run;
        }
        List<InspectorFenceProjection.Event> restorationEvents() {
            List<InspectorFenceProjection.Event> result = new ArrayList<>();
            for (Map.Entry<String, Long> item : live.entrySet()) {
                InspectorFenceProjection.Event e = new InspectorFenceProjection.Event(item.getKey(), null, "interrupted", item.getValue());
                e.evidence.put("reason", "processEnded"); result.add(e);
            }
            return result;
        }
    }
}

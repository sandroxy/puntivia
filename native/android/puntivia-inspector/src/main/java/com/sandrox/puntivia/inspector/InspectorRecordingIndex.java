package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Kind;

/** One-based report numbers and journal ordinals diverge at every lifecycle event. */
final class InspectorRecordingIndex {
    static final class Resume {
        final Kind reason;
        final long elapsed;
        final int after;
        Resume(Kind reason, long elapsed, int after) {
            this.reason = reason;
            this.elapsed = elapsed;
            this.after = after;
        }
    }

    static final class Address {
        final int ordinal, settings;
        final Resume resume;
        Address(int ordinal, int settings, Resume resume) {
            this.ordinal = ordinal;
            this.settings = settings;
            this.resume = resume;
        }
    }

    static final class Edge {
        final Kind kind;
        final long time;
        final int after;
        Edge(Kind kind, long time, int after) { this.kind=kind; this.time=time; this.after=after; }
    }
    final List<Edge> edges = new ArrayList<>();
    InspectorPeriodKey period;
    int vertexBase;
    final String id;
    private final List<Address> rows = new ArrayList<>();
    private Map<String,String> arguments, actual;
    private int settings, events;
    private Resume resume;
    private Kind last;
    private long stopped;

    InspectorRecordingIndex(String id) { this.id=id; }

    void event(Kind kind,long wall) {
        events++;
        edges.add(new Edge(kind,wall,rows.size()));
        if (kind==Kind.ENTER_BACKGROUND || kind==Kind.RETURN_FOREGROUND) return;
        if (kind==Kind.OPEN) {
            resume = last==Kind.PAUSE || last==Kind.BACKGROUND || last==Kind.FAILURE
                    ? new Resume(last,wall-stopped,rows.size()) : null;
        } else stopped=wall;
        last=kind;
    }

    void report(Record row) {
        events++;
        // The first observation of each identical configuration run is self-contained.
        if (!row.arguments.equals(arguments) || !row.actual.equals(actual)) {
            settings=events;
            arguments=row.arguments;
            actual=row.actual;
        }
        rows.add(new Address(events,settings,resume));
    }

    // Local numbering must still resolve the original journal and any inherited configuration.
    InspectorRecordingIndex slice(int first, int limit, int verticesBefore) {
        InspectorRecordingIndex selected = new InspectorRecordingIndex(id);
        selected.events = events;
        selected.vertexBase = verticesBefore;
        for (Address address : rows.subList(first,limit))
            selected.rows.add(new Address(address.ordinal,address.settings,null));
        return selected;
    }

    int count() { return events; }
    Address address(int number) { return rows.get(number-1); }

    Resume boundary(int previous, int current) {
        Resume value=address(current).resume;
        return value!=null && previous<=value.after ? value : null;
    }
}

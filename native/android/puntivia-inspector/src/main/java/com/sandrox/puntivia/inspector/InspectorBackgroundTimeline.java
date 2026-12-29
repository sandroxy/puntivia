package com.sandrox.puntivia.inspector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Receipt time is captured before main-thread delivery. Visibility is resolved at receipt, not at delivery. */
final class InspectorBackgroundTimeline {
    static final long WINDOW_MS = 60_000;

    /** Alternating hidden / visible edges, starting in the foreground. Never infer lock or suspension. */
    static final class Visibility {
        long knownFrom;
        final ArrayList<Long> edges = new ArrayList<>();
        Visibility(long start) { knownFrom = start; }
        Visibility(JSONObject saved) throws JSONException {
            knownFrom = saved.getLong("from");
            JSONArray times = saved.getJSONArray("edges");
            for (int i = 0; i < times.length(); i++) {
                long time = times.getLong(i);
                if (time < last()) throw new JSONException("Unordered visibility changes");
                edges.add(time);
            }
        }
        JSONObject json() throws JSONException {
            return new JSONObject().put("from", knownFrom).put("edges", new JSONArray(edges));
        }
        long last() { return edges.isEmpty() ? knownFrom : edges.get(edges.size()-1); }
        void set(boolean hidden, long at) {
            if (at < last()) {
                // The wall clock was reset. Previous edges no longer identify this interval.
                edges.clear();
                knownFrom = at;
            }
            if (hidden == (edges.size() % 2 != 0)) return;
            edges.add(at);
            if (edges.size() > 512) {
                knownFrom = edges.get(1);
                edges.subList(0, 2).clear();
            }
        }
        boolean hidden(long receipt) {
            for (int i = edges.size()-1; i >= 0; --i)
                if (edges.get(i) <= receipt) return i % 2 == 0;
            return false;
        }
    }

    static final class Mark {
        final long time;
        final String category;
        Mark(long time, String category) { this.time = time; this.category = category; }
    }

    // Only the visible strip is buffered. History remains the sole owner of observation payloads.
    Iterable<Mark> recent() { return recent; }
    private final ArrayDeque<Mark> recent = new ArrayDeque<>();
    private long from;
    private long newest;
    InspectorBackgroundTimeline(long started) { from = newest = started; }

    void append(long receipt, String category) {
        newest = Math.max(receipt, newest);
        from = Math.max(from, newest - WINDOW_MS);
        if (receipt < from) return;
        recent.addLast(new Mark(receipt, category));
        while (recent.size() > 2048 || recent.getFirst().time < from) {
            from = Math.max(from, recent.removeFirst().time);
            if (recent.isEmpty()) break;
        }
    }

    static final class Band {
        final long start, end;
        final boolean entered, returned;

        Band(long start, long end, boolean entered, boolean returned) {
            this.start = start;
            this.end = end;
            this.entered = entered;
            this.returned = returned;
        }

        String duration() {
            if (!entered || !returned) return null;
            long tenths = (end - start + 50) / 100;
            return tenths == 0 ? "<0.1 s" : (tenths / 10) + "." + (tenths % 10) + " s";
        }
    }

    static final class Column {
        int accepted, discarded, errors;
        void add(Mark mark) {
            switch (mark.category) {
                case "accepted": accepted++; break;
                case "discarded": discarded++; break;
                default: errors++;
            }
        }
    }

    static final class Window {
        final long start, end;
        final List<Band> bands = new ArrayList<>();
        final Column[] columns;
        Mark latest;
        Window(long start, long end, int count) {
            this.start = start; this.end = end; columns = new Column[Math.max(2, count)];
        }
        float fraction(long time) {
            return (float)(time - start) / Math.max(1, end - start);
        }
    }

    Window window(Visibility visibility, long until, int count) {
        long first = Math.max(from, Math.max(visibility.knownFrom, until - WINDOW_MS));
        Window view = new Window(first, Math.max(first, until), count);
        for (int i = 0; i < visibility.edges.size(); i+=2) {
            long start = Math.max(first, visibility.edges.get(i));
            long end = i+1 < visibility.edges.size() ? Math.min(until, visibility.edges.get(i+1)) : until;
            if (end > start)
                view.bands.add(new Band(start, end, visibility.edges.get(i) >= first,
                    i + 1 < visibility.edges.size() && visibility.edges.get(i + 1) <= until));
        }
        for (Mark mark : recent) {
            if (mark.time < first || mark.time > until) continue;
            int index = Math.round(view.fraction(mark.time) * (view.columns.length-1));
            if (view.columns[index] == null) view.columns[index] = new Column();
            view.columns[index].add(mark);
            if (view.latest == null || mark.time >= view.latest.time) view.latest = mark;
        }
        return view;
    }
}

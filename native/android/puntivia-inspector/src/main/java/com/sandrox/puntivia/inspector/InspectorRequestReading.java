package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.*;
import org.json.JSONException;

/** One observation scope, two independent page cursors. Only the history home needs this projection. */
final class InspectorRequestReading {
    static final class Card {
        final Record request;
        final int retained, accepted, discarded;
        final Double arrival;
        final boolean samePosition;
        final String source;
        final Double accuracy;
        final InspectorHistoryActivity.Span timing;
        final InspectorRecordingPreview preview;

        Card(Record request, InspectorTrack.Reader reader, List<InspectorTrack.Vertex> path) {
            this.request = request;
            List<InspectorTrackReports.Entry> reports = reader.reports();
            retained = reports.size();
            long start = request.receivedAtMs;
            long end = request.fields.containsKey("endedAtMs") ? Long.parseLong(request.fields.get("endedAtMs")) : start;
            InspectorTrackReports.Entry latest = null;
            int used = 0, skipped = 0;
            long first = start, finalTime = end;
            for (InspectorTrackReports.Entry entry : reports) {
                start = Math.min(start, entry.received);
                end = Math.max(end, entry.received);
                if (entry.category.equals("accepted")) { used++; latest = entry; }
                if (entry.category.equals("discarded")) skipped++;
            }
            // Never estimate a position along an interval with an unknown or reversed end.
            arrival = reports.size()==1 && end==finalTime && start==first && finalTime>first
                    ? (reports.get(0).received-first)/(double)(finalTime-first) : null;
            discarded = skipped;
            accepted = used;
            accuracy = latest == null ? null : latest.accuracy;
            source = latest == null ? null : latest.source;
            samePosition = path.size() > 1 && path.size() == used && path.stream().allMatch(v ->
                    v.point.coordinateSystem == path.get(0).point.coordinateSystem
                    && v.point.latitude == path.get(0).point.latitude && v.point.longitude == path.get(0).point.longitude);
            timing = end>start ? new InspectorHistoryActivity.Span(start,end) : null;
            preview = new InspectorRecordingPreview(start,end,reports,path,Collections.emptyList());
        }
    }

    // Requests are updated in place. Freeze open requests and the directory, not all the payloads.
    private static final class Directory {
        final List<String> ordered = new ArrayList<>();
        final Set<String> outside = new HashSet<>();
        final Map<String,Record> open = new HashMap<>();
        final int revision;

        Directory(SQLiteDatabase db, InspectorHistoryFilter f, int revision, long now) throws JSONException {
            this.revision = revision;
            long lower = f.from == null ? Long.MIN_VALUE : f.from;
            String sql = "SELECT id,received,CASE WHEN category IN ('waiting','active') OR received<? THEN payload END"
                    + " FROM requests ORDER BY received DESC,id DESC";
            try (Cursor c = db.rawQuery(sql,new String[]{String.valueOf(lower)})) {
                while (c.moveToNext()) {
                    String id = c.getString(0);
                    long start = c.getLong(1);
                    ordered.add(id);
                    if (f.until != null && start >= f.until) outside.add(id);
                    if (!c.isNull(2)) {
                        Record r = Record.parse(c.getString(2));
                        String end = r.fields.get("endedAtMs");
                        if (end == null) open.put(id,r);
                        if (start < lower && (end != null ? Long.parseLong(end) < lower
                                : !InspectorHistory.SESSION.equals(r.fields.get("session")) || now < lower)) outside.add(id);
                    }
                }
            }
        }
    }

    final List<Record> rows = new ArrayList<>();
    final Map<String,Card> cards = new HashMap<>();
    final Map<String,Integer> matches = new HashMap<>();
    final Long from,until;
    final boolean narrowed;
    final int total, offset;
    final Record latest;
    private final Directory directory;
    private final long retention;
    Map<String,Record> openRequests() { return directory.open; }
    int revision() { return directory.revision; }

    InspectorRequestReading(SQLiteDatabase db, InspectorHistoryFilter f, String predicate, String[] bindings,
            long ceiling, int limit, int requested, int maxCount, long now, int revision, long retention,
            InspectorRequestReading previous, Record latest) throws JSONException {
        boolean segment=f.focus!=null && f.focus.source==null;
        from=segment ? Long.valueOf(Math.max(f.focus.from,f.from==null ? Long.MIN_VALUE : f.from)) : f.from;
        until=segment ? Long.valueOf(Math.min(f.focus.until,f.until==null ? Long.MAX_VALUE : f.until)) : f.until;
        this.latest = latest;
        this.retention = retention;
        directory = previous == null ? new Directory(db,f,revision,now) : previous.directory;
        boolean byReport = f.category != null || f.source != null || f.outcome != null || f.focus != null;
        narrowed = byReport || f.from != null || f.until != null;
        if (narrowed) {
            String sql = "SELECT request,COUNT(*) FROM observation_requests WHERE observation IN"
                    + " (SELECT id FROM observations WHERE "+predicate+" AND rowid<="+ceiling+") GROUP BY request";
            try (Cursor c = db.rawQuery(sql,bindings)) {
                while (c.moveToNext()) matches.put(c.getString(0),c.getInt(1));
            }
        }
        List<String> ids = new ArrayList<>();
        // A receipt is direct evidence of overlap even if the process never wrote an end time.
        for (String id : directory.ordered)
            if (matches.containsKey(id) || (!byReport && !directory.outside.contains(id))) ids.add(id);
        total = ids.size();
        offset = Math.min(requested,Math.max(0,total-1)/limit*limit);
        if (total == 0) return;
        List<String> slice = ids.subList(offset,Math.min(total,offset+limit));
        String slots = String.join(",",Collections.nCopies(slice.size(),"?"));
        try (Cursor c = db.rawQuery("SELECT id,payload FROM requests WHERE id IN ("+slots+") ORDER BY received DESC,id DESC",
                slice.toArray(new String[0]))) {
            while (c.moveToNext()) {
                Record active = directory.open.get(c.getString(0));
                rows.add(active == null ? Record.parse(c.getString(1)) : active);
            }
        }
        for (Record request : rows) {
            Card card = previous != null && previous.retention == retention ? previous.cards.get(request.id) : null;
            if (card == null) {
                InspectorTrack.Reader reader = new InspectorTrack.Reader(maxCount);
                List<InspectorTrack.Vertex> path = new ArrayList<>();
                // Always use the whole retained request. Joining only hits could draw invented shortcuts.
                try (Cursor reports = db.rawQuery("SELECT o.payload FROM observations o JOIN observation_requests r"
                        + " ON r.observation=o.id WHERE r.request=? AND o.rowid<=? ORDER BY o.rowid",
                        new String[]{request.id,Long.toString(ceiling)})) {
                    while (reports.moveToNext()) reader.append(Record.parse(reports.getString(0)),path,false);
                }
                card = new Card(request,reader,path);
            }
            cards.put(request.id,card);
        }
    }
}

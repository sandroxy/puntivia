package com.sandrox.puntivia.inspector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Kind;

/** A fixed view of the task and retained observations. No location payloads or live subscription. */
final class InspectorBackgroundSnapshot {
    enum Phase {
        FOREGROUND, BACKGROUND, UNKNOWN, PAUSE, AUTOMATIC_PAUSE, INTERRUPTION;
        boolean idle() { return this==PAUSE || this==AUTOMATIC_PAUSE || this==INTERRUPTION; }
    }

    static final class Receipt {
        final String id;
        final long time;
        final String category;

        Receipt(String id, long time, String category) {
            this.id = id;
            this.time = time;
            this.category = category;
        }
    }

    static final class Period {
        final long start, end;
        final Phase phase;
        final int first, limit;
        final int accepted, discarded, failed;
        final Long longest, firstWait, lastWait;

        Period(long start, long end, Phase phase, List<Receipt> rows, int first, int limit,
                boolean complete, boolean terminated) {
            this(start,end,phase,rows,first,limit,complete,terminated,Collections.emptySet());
        }

        Period(long start, long end, Phase phase, List<Receipt> rows, int first, int limit,
                boolean complete, boolean terminated, Set<Integer> breaks) {
            this.start = start;
            this.end = end;
            this.phase = phase;
            this.first = first;
            this.limit = limit;
            int used = 0, skipped = 0;
            Long gap = null;
            for (int i = first; i < limit; i++) {
                Receipt row = rows.get(i);
                if (row.category.equals("accepted")) used++;
                else if (row.category.equals("discarded")) skipped++;
                if (i > first && !breaks.contains(i)) gap = Math.max(gap == null ? 0L : gap, row.time - rows.get(i - 1).time);
            }
            accepted = used;
            discarded = skipped;
            failed = count() - used - skipped;
            longest = complete && count() > 1 ? gap : null;
            firstWait = complete && !breaks.contains(first) && count() > 0 ? rows.get(first).time - start : null;
            lastWait = complete && !breaks.contains(limit) && count() > 0 && !terminated ? end - rows.get(limit - 1).time : null;
        }

        int count() { return limit - first; }
        long duration() { return end - start; }
    }

    int backgroundIndex(Long time) {
        if (time != null && periods.size() > 1) {
            for (int i=0; i<periods.size(); i++) {
                Period p = periods.get(i);
                if (p.phase == Phase.BACKGROUND && p.start <= time && time < p.end) return i;
            }
        }
        return -1;
    }

    /** Binning affects only the plot. The interval metrics always count individual updates. */
    InspectorBackgroundTimeline.Column[] columns(Period part, int count) {
        InspectorBackgroundTimeline.Column[] bins = new InspectorBackgroundTimeline.Column[Math.max(2, count)];
        for (int i = 0; i < bins.length; i++) bins[i] = new InspectorBackgroundTimeline.Column();
        for (int i = part.first; i < part.limit; i++) {
            Receipt row = rows.get(i);
            double fraction = (double) (row.time - part.start) / Math.max(1, part.duration());
            int at = (int) Math.round(Math.max(0, Math.min(1, fraction)) * (bins.length - 1));
            bins[at].add(new InspectorBackgroundTimeline.Mark(row.time, row.category));
        }
        return bins;
    }

    final String id, state, problem;
    final int total, background;
    final long captured;
    final boolean interrupted, complete, ordered;
    final Long backgroundDuration;
    final List<Receipt> rows;
    final Period entire;
    final List<Period> periods;

    // Receipt time determines visibility. Subscription boundaries use original event order,
    // so two watches can safely stop and restart within the same millisecond.
    InspectorBackgroundSnapshot(InspectorRecordingIndex index, List<InspectorTrackReports.Entry> reports,
                                boolean knownVisibility) {
        id = index.id;
        state = "recording_summary";
        problem = null;
        total = reports.size();
        List<Receipt> receipts = new ArrayList<>(total);
        for (InspectorTrackReports.Entry report : reports)
            receipts.add(new Receipt(report.id,report.received,report.category));
        rows = Collections.unmodifiableList(receipts);
        List<InspectorRecordingIndex.Edge> edges = index.edges;
        long start = edges.get(0).time;
        InspectorRecordingIndex.Edge last = edges.get(edges.size()-1);
        captured = Math.max(last.time, rows.isEmpty() ? start : rows.get(total-1).time);
        interrupted = last.kind != Kind.END && last.kind != Kind.FULL;
        complete = true;
        boolean valid = edges.get(0).kind == Kind.OPEN;
        for (int i=1; i<total; i++) valid &= rows.get(i-1).time <= rows.get(i).time;
        List<Period> result = new ArrayList<>();
        Set<Integer> breaks = new HashSet<>();
        int first = 0, backgroundCount = 0;
        long duration = 0;
        for (int i=0; i<edges.size(); i++) {
            InspectorRecordingIndex.Edge edge = edges.get(i);
            Phase phase;
            switch (edge.kind) {
                case OPEN: case RETURN_FOREGROUND: phase = knownVisibility ? Phase.FOREGROUND : Phase.UNKNOWN; break;
                case ENTER_BACKGROUND: phase = Phase.BACKGROUND; break;
                case PAUSE: phase = Phase.PAUSE; break;
                case BACKGROUND: phase = Phase.AUTOMATIC_PAUSE; break;
                case FAILURE: phase = Phase.INTERRUPTION; break;
                default: continue;
            }
            if (phase.idle()) breaks.add(edge.after);
            InspectorRecordingIndex.Edge next = i+1<edges.size() ? edges.get(i+1) : null;
            long right = next == null ? captured : next.time;
            int limit = first;
            if (next != null && (next.kind == Kind.ENTER_BACKGROUND || next.kind == Kind.RETURN_FOREGROUND)) {
                while (limit < total && rows.get(limit).time < right) limit++;
            } else limit = next == null ? total : next.after;
            if (right < edge.time || limit < first || limit > total || phase.idle() && first != limit ||
                    limit > first && (rows.get(first).time < edge.time || rows.get(limit-1).time > right)) {
                valid = false;
                break;
            }
            if (right > edge.time || limit > first) {
                Period part = new Period(edge.time,right,phase,rows,first,limit,true,next==null);
                result.add(part);
                if (phase == Phase.BACKGROUND) { duration += part.duration(); backgroundCount += part.count(); }
            }
            first = limit;
        }
        ordered = valid && first == total;
        periods = ordered ? Collections.unmodifiableList(result) : Collections.emptyList();
        background = backgroundCount;
        backgroundDuration = ordered && knownVisibility && !interrupted ? duration : null;
        entire = new Period(start,Math.max(start,captured),Phase.UNKNOWN,rows,0,total,ordered,interrupted,breaks);
    }

    InspectorBackgroundSnapshot(InspectorBackgroundTask.Run run, long captured, List<Receipt> receipts) {
        this.captured = captured;
        rows = Collections.unmodifiableList(new ArrayList<>(receipts));
        state = run.state;
        problem = run.problem;
        id = run.id;
        total = run.total();
        background = run.background;
        interrupted = run.ended == null && !"background_running".equals(state) && !"background_preparing".equals(state);
        InspectorBackgroundTimeline.Visibility visibility = run.visibility;
        long start = run.started;
        long end = run.ended != null ? run.ended : interrupted ? start : captured;
        long previous = start;
        boolean valid = end >= start;
        int used = 0, skipped = 0;
        for (Receipt row : rows) {
            valid &= row.time >= previous;
            previous = row.time;
            if (row.category.equals("accepted")) used++;
            else if (row.category.equals("discarded")) skipped++;
        }
        if (interrupted) {
            if (run.lastReceived != null) end = Math.max(end, run.lastReceived);
            if (visibility != null) end = Math.max(end, visibility.last());
            end = Math.max(end, previous);
        }
        ordered = valid && previous <= end && (visibility == null ||
                (visibility.knownFrom >= start && visibility.last() <= end));
        // The summary and history are saved independently. Equal counts after a crash
        // do not prove that the final callbacks were persisted.
        complete = !interrupted && rows.size() == total && used == run.accepted && skipped == run.discarded;
        entire = new Period(start, Math.max(start, end), Phase.UNKNOWN, rows, 0, rows.size(),
                complete && ordered, interrupted);

        // A receipt on a transition belongs to the new phase. A receipt on the final
        // task boundary still belongs to this task, including a zero-length final phase.
        List<Period> result = new ArrayList<>();
        long duration = 0;
        if (ordered && visibility != null) {
            int first = 0;
            long left = start;
            for (int i = -1; i <= visibility.edges.size(); i++) {
                boolean last = i == visibility.edges.size();
                long right = i < 0 ? visibility.knownFrom : last ? end : visibility.edges.get(i);
                int limit = first;
                while (limit < rows.size() && (last || rows.get(limit).time < right)) limit++;
                Phase phase = i < 0 ? Phase.UNKNOWN : i % 2 == 0 ? Phase.FOREGROUND : Phase.BACKGROUND;
                if (right > left || limit > first) {
                    Period part = new Period(left, right, phase, rows, first, limit,
                            complete && phase != Phase.UNKNOWN, last && interrupted);
                    result.add(part);
                    if (phase == Phase.BACKGROUND) duration += part.duration();
                }
                first = limit;
                left = right;
            }
        }
        backgroundDuration = ordered && !interrupted && visibility != null && visibility.knownFrom == start
                ? duration : null;
        periods = Collections.unmodifiableList(result);
    }
}

package com.sandrox.puntivia.inspector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A fixed view of the task and retained observations. No location payloads or live subscription. */
final class InspectorBackgroundSnapshot {
    enum Phase { FOREGROUND, BACKGROUND, UNKNOWN }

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
            this.start = start;
            this.end = end;
            this.phase = phase;
            this.first = first;
            this.limit = limit;
            int used = 0, skipped = 0;
            long gap = 0;
            for (int i = first; i < limit; i++) {
                Receipt row = rows.get(i);
                if (row.category.equals("accepted")) used++;
                else if (row.category.equals("discarded")) skipped++;
                if (i > first) gap = Math.max(gap, row.time - rows.get(i - 1).time);
            }
            accepted = used;
            discarded = skipped;
            failed = count() - used - skipped;
            longest = complete && count() > 1 ? gap : null;
            firstWait = complete && count() > 0 ? rows.get(first).time - start : null;
            lastWait = complete && count() > 0 && !terminated ? end - rows.get(limit - 1).time : null;
        }

        int count() { return limit - first; }
        long duration() { return end - start; }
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
        complete = rows.size() == total && used == run.accepted && skipped == run.discarded;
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

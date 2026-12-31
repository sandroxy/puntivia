package com.sandrox.puntivia.inspector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.LongFunction;
import java.util.regex.Pattern;

/** The report order is fixed at open. Only a playable observation has a stop index. */
final class InspectorTrackReports {
    static final int PAGE_SIZE = 24;
    static final class Entry {
        private static final Pattern NETWORK_CLOCK = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}");
        final String id, source, outcome, category, code, networkTime, attempt, session;
        final long received;
        final Long sampled;
        final Double accuracy, speedMetersPerSecond;

        Entry(InspectorHistoryDatabase.Record row) {
            id = row.id;
            category = row.category();
            outcome = row.outcome;
            received = row.receivedAtMs;
            source = row.fields.get("source");
            code = row.fields.get("nativeCode");
            networkTime = row.fields.get("provider.networkTime");
            session = row.fields.get("session");
            attempt = row.fields.get("attempt");
            sampled = timestamp(row.fields.get("sampledAtMs"));
            accuracy = nonnegative(row.fields.get("accuracyMeters"));
            speedMetersPerSecond = nonnegative(row.fields.get("speedMetersPerSecond"));
        }

        // A malformed optional field on a rejected callback must not block the track.
        private static Long timestamp(String raw) {
            if (raw == null) return null;
            try {
                long ms = Long.parseLong(raw);
                return ms >= 0 ? ms : null;
            } catch (NumberFormatException invalid) { return null; }
        }

        private static Double nonnegative(String raw) {
            if (raw == null) return null;
            try {
                double value = Double.parseDouble(raw);
                return Double.isFinite(value) && value >= 0 ? value : null;
            } catch (NumberFormatException invalid) { return null; }
        }

        String networkDay() {
            return networkTime!=null && NETWORK_CLOCK.matcher(networkTime).matches() ? networkTime.substring(0,10) : null;
        }

        boolean groupsWith(Entry next) {
            return category.equals("discarded") && session != null && session.equals(next.session)
                    && attempt != null && attempt.equals(next.attempt) && outcome.equals(next.outcome)
                    && Objects.equals(source,next.source) && Objects.equals(code,next.code);
        }
    }

    /** Inclusive, one-based report numbers, not the SDK sequence or the visible stop index. */
    static final class Span {
        final int first, last;
        Span(int first, int last) { this.first = first; this.last = last; }
        int count() { return last-first+1; }
        Span page(int index) {
            int start = first+index*PAGE_SIZE;
            return new Span(start,Math.min(start+PAGE_SIZE-1,last));
        }
        boolean contains(int n) { return n>=first && n<=last; }
        List<Span> rows(InspectorTrackReports reports) { return rows(reports,null); }
        List<Span> rows(InspectorTrackReports reports, Span focus) {
            List<Span> rows = new ArrayList<>();
            for (int i=first;i<=last;) {
                int end=i;
                Entry start=reports.at(i);
                while (end<last && (focus==null || focus.contains(end)==focus.contains(end+1))
                        && (reports.recording==null || reports.recording.address(end+1).ordinal==reports.recording.address(end).ordinal+1)
                        && start.groupsWith(reports.at(end+1))) end++;
                if (end-i<2) end=i;
                rows.add(new Span(i,end));
                i=end+1;
            }
            return rows;
        }
    }

    /** Partition once around the focal span. Only the outer pages may be short. */
    static final class Pages {
        final Span range;
        final int count;
        private final int inset;

        Pages(Span range, Span focus) {
            this.range = range;
            int leading = focus==null ? 0 : (focus.first-range.first)%PAGE_SIZE;
            inset = leading==0 || range.count()<=PAGE_SIZE ? 0 : PAGE_SIZE-leading;
            count = (inset+range.count()+PAGE_SIZE-1)/PAGE_SIZE;
        }

        int index(int n) { return (n-range.first+inset)/PAGE_SIZE; }

        Span at(int page) {
            int start = range.first+page*PAGE_SIZE-inset;
            return new Span(Math.max(range.first,start),Math.min(start+PAGE_SIZE-1,range.last));
        }
    }

    static final class Interval {
        final Long sampled;
        final long received;
        Interval(Entry first,Entry last) {
            sampled = first.sampled == null || last.sampled == null ? null : last.sampled - first.sampled;
            received = last.received - first.received;
        }
    }

    static final class Counts {
        int accepted, discarded, failed;
    }
    final InspectorRecordingIndex recording;
    final Span all;
    private final List<Entry> entries;
    private final int[] stops;
    // Shared totals make each bin independent of the number of reports in a marked range.
    private final int[] used,skipped;

    InspectorTrackReports(List<Entry> values,List<InspectorTrack.Stop> points) {
        this(values,points,null);
    }

    InspectorTrackReports(List<Entry> values,List<InspectorTrack.Stop> points,InspectorRecordingIndex recording) {
        this.recording=recording;
        entries = new ArrayList<>(values);
        all = new Span(1,values.size());
        stops = new int[values.size()];
        Arrays.fill(stops,-1);
        used=new int[values.size()+1];
        skipped=new int[used.length];
        for(int i=0;i<entries.size();i++) {
            String category=entries.get(i).category;
            used[i+1]=used[i]+("accepted".equals(category) ? 1 : 0);
            skipped[i+1]=skipped[i]+("discarded".equals(category) ? 1 : 0);
        }
        for (int i=0;i<points.size();i++) stops[points.get(i).report-1] = i;
    }

    Entry at(int report) { return entries.get(report-1); }
    int stop(int report) { return stops[report-1]; }
    // Compare printed dates only. The provider network clock still has no assumed time zone.
    boolean spansDays(Span span,LongFunction<String> day) {
        String first = day.apply(at(span.first).received);
        for (int n=span.first;n<=span.last;n++) {
            Entry row = at(n);
            if (!day.apply(row.received).equals(first)) return true;
            String sampledDay = row.sampled==null ? row.networkDay() : day.apply(row.sampled);
            if (sampledDay!=null && !sampledDay.equals(first)) return true;
        }
        return false;
    }

    Counts counts(Span span) {
        Counts counts = new Counts();
        counts.accepted=used[span.last]-used[span.first-1];
        counts.discarded=skipped[span.last]-skipped[span.first-1];
        counts.failed=span.count()-counts.accepted-counts.discarded;
        return counts;
    }
}

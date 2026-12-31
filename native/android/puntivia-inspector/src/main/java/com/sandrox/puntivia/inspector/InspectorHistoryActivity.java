package com.sandrox.puntivia.inspector;

import java.text.SimpleDateFormat;
import java.util.*;

/** Retained evidence for the date picker. No coordinates, event payloads or per-drag database reads. */
final class InspectorHistoryActivity {
    static final long MINUTE = 60_000L;
    static final int BINS = 144;
    static final class Span {
        final long from, until;
        Span(long from, long until) {
            if (from >= until) throw new IllegalArgumentException("Empty time interval");
            this.from = from;
            this.until = until;
        }
        double fraction(long time) { return Math.max(0, Math.min(1, (time-from)/(double)(until-from))); }
        // A one-second chart bin should still have two independently reachable edges.
        Span context(Span selection) {
            long duration=selection.until-selection.from;
            long tick=0;
            for(int seconds:new int[]{2,5,10,15,30,60,120,300,600,900,1800,3600,7200,10800}) {
                tick=seconds*1000L;
                if (tick>=duration) break;
            }
            long width=tick*4;
            if (duration>tick || width>=until-from) return this;
            long middle=selection.from+duration/2;
            long start=Math.max(from,Math.min(until-width,Math.round(middle/(double)tick)*tick-width/2));
            return new Span(start,start+width);
        }
        long unit() { return until-from<15*MINUTE ? 1000 : MINUTE; }
        long snap() { return until-from>6*3_600_000 ? 5*MINUTE : unit(); }
        Span adjust(boolean left, long time, long unit) {
            long step = Math.min(unit, until-from);
            return left ? new Span(Math.min(until-step, time), until) : new Span(from, Math.max(from+step,time));
        }
        Span selectingDay(Span previous, Span selection, boolean extend) {
            if (extend) return new Span(Math.min(previous.from,from),Math.max(previous.until,until));
            // Only transfer clock times between days with the same unambiguous clock.
            if (from!=previous.from && previous.until-previous.from==86_400_000L && until-from==86_400_000L)
                return new Span(from+(selection.from-previous.from),until-(previous.until-selection.until));
            return this;
        }
        String clock(boolean start) {
            boolean seconds=from%MINUTE!=0 || until%MINUTE!=0;
            if(!start && midnight(until)==until) return seconds ? "24:00:00" : "24:00";
            return date(start ? from : until,seconds ? "HH:mm:ss" : "HH:mm");
        }
        String label() {
            String start = date(from, "MM/dd");
            String end = date(until-1, "MM/dd");
            boolean whole = midnight(from) == from && midnight(until) == until;
            if (whole) return start.equals(end) ? start : start + " – " + end;
            return start + " " + clock(true) + " – " + (start.equals(end) ? "" : end + " ")
                    + clock(false);
        }
    }

    static String date(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.ROOT).format(new Date(time));
    }

    private static long midnight(long time) {
        return InspectorHistoryFilter.Range.TODAY.start(time);
    }
    static final class Strip {
        final Span bounds;
        final boolean[] active = new boolean[BINS];
        final int[] counts = new int[BINS];
        int reports, requests;
        Strip(Span bounds) { this.bounds = bounds; }
        int bin(long time) { return Math.min(BINS-1, (int)(bounds.fraction(time)*BINS)); }
    }
    private static final class Run {
        final long start, last;
        Run(long start,long last) { this.start=start; this.last=last; }
    }
    static final class Count {
        int requests, reports;
    }
    private final List<Run> runs = new ArrayList<>();
    private final Map<String,Integer> indices = new HashMap<>();
    private final List<Long> times = new ArrayList<>();
    private final List<int[]> links = new ArrayList<>();
    final List<Strip> days = new ArrayList<>();
    final long captured, earliest;
    private final boolean byReport;

    InspectorHistoryActivity(long captured, long age, boolean byReport) {
        this.captured=captured;
        this.earliest=captured-age;
        this.byReport=byReport;
    }
    void request(InspectorHistoryDatabase.Record request) {
        long start=request.receivedAtMs;
        String end=request.fields.get("endedAtMs");
        long last=end != null ? Long.parseLong(end)
                : InspectorHistory.SESSION.equals(request.fields.get("session")) ? captured : start;
        indices.put(request.id,runs.size());
        runs.add(new Run(start,Math.max(start,last)));
    }
    void service(InspectorServiceRun run) {
        indices.put(run.key,runs.size());
        runs.add(run.timed() ? new Run(run.start,run.stop) : null);
    }
    void receipt(long time, String requests) {
        times.add(time);
        if (requests==null) { links.add(null); return; }
        String[] ids=requests.split("\n");
        int[] rows=new int[ids.length];
        for (int j=0;j<ids.length;j++) rows[j]=indices.getOrDefault(ids[j],-1);
        links.add(rows);
    }
    void finish() {
        Calendar day=Calendar.getInstance();
        day.setTimeInMillis(midnight(captured));
        day.add(Calendar.DAY_OF_MONTH,1);
        while (day.getTimeInMillis()>earliest) {
            long until=day.getTimeInMillis();
            day.add(Calendar.DAY_OF_MONTH,-1);
            days.add(strip(new Span(day.getTimeInMillis(),until)));
        }
        indices.clear();
    }
    private int lower(long value) {
        int lo=0, hi=times.size();
        while(lo<hi) {
            int m=(lo+hi)>>>1;
            if(times.get(m)<value) lo=m+1; else hi=m;
        }
        return lo;
    }
    Count count(Span span) { return inspect(span,null); }
    Strip strip(Span bounds) {
        Strip out=new Strip(bounds);
        Count count=inspect(bounds,out);
        out.requests=count.requests;
        out.reports=count.reports;
        return out;
    }
    private Count inspect(Span span, Strip out) {
        Count count=new Count();
        BitSet hits=new BitSet(runs.size());
        int start=lower(span.from), end=lower(span.until);
        count.reports=end-start;
        for(int i=start;i<end;i++) {
            if(out!=null) out.counts[out.bin(times.get(i))]++;
            int[] rows=links.get(i);
            if(rows!=null) for(int row:rows) if(row>=0) hits.set(row);
        }
        for(int i=0;i<runs.size();i++) {
            Run r=runs.get(i);
            if(r==null) {
                if(hits.get(i)) count.requests++;
                continue;
            }
            boolean intersects=r.start<span.until && r.last>=span.from;
            if(hits.get(i) || (!byReport && intersects)) {
                count.requests++;
                if(out!=null && intersects) Arrays.fill(out.active,out.bin(r.start),out.bin(r.last)+1,true);
            }
        }
        return count;
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import com.sandrox.puntivia.inspector.InspectorHistoryActivity.Span;
import java.util.*;
import java.util.function.Function;

/** One bounded snapshot. Membership is resolved before paging, independently of the receipt reader. */
final class InspectorEventJournal {
    enum Kind { ALL, FAILURE, SHARED, RETRY, STALE, INCOMPLETE, INDEPENDENT }

    static final class Filter {
        InspectorHistoryFilter.Range range=InspectorHistoryFilter.Range.ALL;
        Span dates;
        Kind kind=Kind.ALL;
        String search="";

        Filter copy() {
            Filter f=new Filter();
            f.range=range; f.dates=dates; f.kind=kind; f.search=search;
            return f;
        }
        boolean active() { return dates!=null || range!=InspectorHistoryFilter.Range.ALL || kind!=Kind.ALL || !search.isEmpty(); }
    }

    static final class Entry {
        final InspectorServiceRun run;
        final List<Record> events;
        Entry(InspectorServiceRun run) { this.run=run; events=run.events; }
        Entry(Record independent) { run=null; events=Collections.singletonList(independent); }
        Record last() { return events.get(events.size()-1); }
        long time() { return last().receivedAtMs; }
        boolean accepts(Kind kind) {
            switch(kind) {
                case INDEPENDENT: return run==null;
                case INCOMPLETE: return run!=null && !run.timed();
                case SHARED: return run!=null && run.requests.size()>1;
                default: return true;
            }
        }
    }
    static final class Match {
        final Entry entry;
        final List<Record> hits;
        final Record emphasis;
        Match(Entry entry,List<Record> hits) {
            this.entry=entry; this.hits=hits;
            Record recent=null;
            for(Record event:hits) {
                if(InspectorServiceRun.failed(event)) recent=event;
                else if((recent==null || !InspectorServiceRun.failed(recent)) && (retry(event) || stale(event))) recent=event;
            }
            emphasis=recent;
        }
    }
    static final class Result {
        final List<Match> groups=new ArrayList<>();
        final List<Record> events=new ArrayList<>();
        final Map<String,Integer> groupByEvent=new HashMap<>();
        int independent,failures;
    }

    final InspectorHistoryActivity activity;
    final List<Entry> entries=new ArrayList<>();
    final Set<Long> simultaneous=new HashSet<>();

    InspectorEventJournal(List<Record> events,List<Record> requests,long now,long age) {
        Map<String,List<Record>> logs=new LinkedHashMap<>(),members=new HashMap<>();
        activity=new InspectorHistoryActivity(now,age,false);
        List<Record> ordered=new ArrayList<>(events);
        ordered.sort(Comparator.comparingLong((Record e)->e.receivedAtMs).thenComparing(e->e.id));
        Long previous=null;
        for(Record event:ordered) {
            String key=InspectorServiceRun.eventKey(event);
            if(previous!=null && previous==event.receivedAtMs) simultaneous.add(previous);
            previous=event.receivedAtMs;
            if(key==null) entries.add(new Entry(event));
            else logs.computeIfAbsent(key,k->new ArrayList<>()).add(event);
        }
        for(Record request:requests) if(request.isRequest())
            for(String key:InspectorServiceRun.keys(request)) if(logs.containsKey(key))
                members.computeIfAbsent(key,k->new ArrayList<>()).add(request);
        for(Map.Entry<String,List<Record>> log:logs.entrySet()) {
            String key=log.getKey();
            InspectorServiceRun run=new InspectorServiceRun(key,null,members.getOrDefault(key,new ArrayList<>()),log.getValue());
            entries.add(new Entry(run));
            activity.service(run);
        }
        entries.sort(Comparator.comparingLong(Entry::time).thenComparing(e->e.last().id).reversed());
        for(Record e:ordered) activity.receipt(e.receivedAtMs,InspectorServiceRun.eventKey(e));
        activity.finish();
    }
    static boolean retry(Record e) {
        return "recoveryRestart".equals(e.outcome) || "recoveryRequest".equals(e.outcome) || "singleRetry".equals(e.outcome);
    }
    static boolean stale(Record e) { return "watchStale".equals(e.outcome) || "watchRecovered".equals(e.outcome); }

    Result select(Filter f,Function<Record,String> label) {
        Result result=new Result();
        Long from=f.dates!=null ? Long.valueOf(f.dates.from) : f.range.start(activity.captured);
        long until=f.dates!=null ? f.dates.until : Long.MAX_VALUE;
        String q=f.search.trim().toLowerCase(Locale.ROOT);
        boolean code=q.matches("[+-]?[0-9]+");
        boolean eventsOnly=!q.isEmpty() || f.kind==Kind.FAILURE || f.kind==Kind.RETRY || f.kind==Kind.STALE;
        for(Entry entry:entries) {
            if(!entry.accepts(f.kind)) continue;
            List<Record> hits=new ArrayList<>();
            for(Record e:entry.events) {
                if((from!=null && e.receivedAtMs<from) || e.receivedAtMs>=until) continue;
                if(f.kind==Kind.FAILURE && !InspectorServiceRun.failed(e) || f.kind==Kind.RETRY && !retry(e)
                        || f.kind==Kind.STALE && !stale(e)) continue;
                if(code ? !q.equals(e.fields.get("nativeCode")) : !q.isEmpty() &&
                        !e.outcome.toLowerCase(Locale.ROOT).contains(q) && !label.apply(e).toLowerCase(Locale.ROOT).contains(q)) continue;
                hits.add(e);
            }
            InspectorServiceRun run=entry.run;
            // A known service can span a silent window. Do not manufacture a matching event.
            if(hits.isEmpty() && (eventsOnly || run==null || !run.timed() || run.start>=until
                    || from!=null && run.stop<=from)) continue;
            if(run==null) result.independent++;
            for(Record e:hits) {
                result.groupByEvent.put(e.id,result.groups.size());
                if(InspectorServiceRun.failed(e)) result.failures++;
            }
            result.groups.add(new Match(entry,hits));
            result.events.addAll(hits);
        }
        result.events.sort(Comparator.comparingLong((Record e)->e.receivedAtMs).thenComparing(e->e.id).reversed());
        return result;
    }
}

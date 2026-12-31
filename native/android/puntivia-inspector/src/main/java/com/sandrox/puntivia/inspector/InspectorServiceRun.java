package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.*;

/** A provider attempt can serve several requests; its diagnostics do not identify the individual subscriber. */
final class InspectorServiceRun {
    final String key;
    final List<Record> requests, events;
    final Long start, stop;
    final int current;
    final int failures;

    // Only the immediately preceding attempt can explain a restart. The receipt times
    // bound the evidence even when several requests share an attempt.
    static String recoveryKey(Record before, Record after) {
        if(before==null) return null;
        String session=before.fields.get("session");
        Long run=number(before.fields.get("attempt")), next=number(after.fields.get("attempt"));
        return session!=null && session.equals(after.fields.get("session")) && run!=null && run>0
                && next!=null && next-1==run ? session+":"+run : null;
    }

    static boolean confirmsRecovery(String key,Record event,Record before,Record after) {
        return "recoveryRestart".equals(event.outcome) && key.equals(eventKey(event))
                && before.receivedAtMs<=event.receivedAtMs && event.receivedAtMs<=after.receivedAtMs;
    }

    static List<String> keys(Record request) {
        String session=request.fields.get("session"), raw=request.fields.get("attemptKeys");
        if(session==null || session.isEmpty() || raw==null) return Collections.emptyList();
        TreeMap<Long,String> ordered=new TreeMap<>();
        for(String key:raw.split("\n")) {
            if(!key.startsWith(session+":")) continue;
            Long n=number(key.substring(session.length()+1));
            if(n!=null && n>0 && key.equals(session+":"+n)) ordered.put(n,key);
        }
        return new ArrayList<>(ordered.values());
    }

    static Long number(String value) {
        if(value==null) return null;
        try { return Long.valueOf(value); }
        catch(NumberFormatException invalid) { return null; }
    }

    static String eventKey(Record event) {
        String key=event.fields.get("attemptKey");
        if(key==null) return null;
        int colon=key.indexOf(':');
        if(colon<=0) return null;
        String suffix=key.substring(colon+1), reported=event.fields.get("attempt");
        Long n=number(suffix);
        if(n==null || n<=0 || !suffix.equals(n.toString())) return null;
        return reported==null || reported.equals(suffix) ? key : null;
    }

    static List<InspectorServiceRun> group(Record selected,List<Record> peers,List<Record> events) {
        Map<String,List<Record>> members=new LinkedHashMap<>(), logs=new HashMap<>();
        for(String key:keys(selected)) {
            members.put(key,new ArrayList<>(Collections.singletonList(selected)));
            logs.put(key,new ArrayList<>());
        }
        for(Record peer:peers) {
            if(!peer.isRequest() || selected.id.equals(peer.id)) continue;
            for(String key:keys(peer)) {
                List<Record> list=members.get(key);
                if(list!=null) list.add(peer);
            }
        }
        for(Record event:events) {
            List<Record> list=logs.get(eventKey(event));
            if(list!=null) list.add(event);
        }
        List<InspectorServiceRun> result=new ArrayList<>();
        for(String key:members.keySet()) result.add(new InspectorServiceRun(key,selected,members.get(key),logs.get(key)));
        return result;
    }

    InspectorServiceRun(String key,Record selected,List<Record> members,List<Record> log) {
        this.key=key;
        members.sort(Comparator.comparingLong((Record r)->r.receivedAtMs).thenComparing(r->r.id));
        current=selected==null ? -1 : members.indexOf(selected);
        // The ID only breaks ties for display. It cannot establish causality within a millisecond.
        log.sort(Comparator.comparingLong((Record r)->r.receivedAtMs).thenComparing(r->r.id));
        requests=Collections.unmodifiableList(members);
        events=Collections.unmodifiableList(log);
        Long first=null,last=null;
        int starts=0,stops=0,errors=0;
        for(Record event:events) {
            if("initializing".equals(event.outcome)) { starts++; first=event.receivedAtMs; }
            if("providerStopped".equals(event.outcome)) { stops++; last=event.receivedAtMs; }
            if(failed(event)) errors++;
        }
        failures=errors;
        start=starts==1 ? first : null;
        stop=stops==1 ? last : null;
    }
    boolean simultaneous(int i) {
        long time=events.get(i).receivedAtMs;
        return (i>0 && events.get(i-1).receivedAtMs==time) || (i+1<events.size() && events.get(i+1).receivedAtMs==time);
    }
    static boolean failed(Record event) { return "true".equals(event.fields.get("failure")); }
    boolean timed() { return start!=null && stop!=null && stop>start; }

    // A request rebound to another attempt has no recorded per-attempt subscription boundaries.
    // Clipping its entire lifetime to each attempt would present an inference as a measurement.
    static final class Span {
        final float from,to;
        Span(float from,float to) { this.from=from;this.to=to; }
    }
    Span span(Record r) {
        if(!timed() || keys(r).size()!=1) return null;
        Long a=number(r.fields.get("startedAtMs")),b=number(r.fields.get("endedAtMs"));
        if(a==null || b==null || b<a || a>stop || b<start) return null;
        return new Span((Math.max(start,a)-start)/(float)(stop-start),(Math.min(stop,b)-start)/(float)(stop-start));
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.util.*;

/** One retained request, with receipt density and current selection on the same time scale. */
final class InspectorRequestEvidence {
    /** Request journal row numbers are independent of the observation ceiling. */
    static final class Link {
        final InspectorHistoryFilter filter;
        final Map<String,Record> open;
        final String anchor;

        Link(InspectorHistoryFilter scope, Map<String,Record> open, String anchor) {
            this.open=open;
            this.anchor=anchor;
            ObservationDistribution.Focus focus=scope.focus;
            Long from=scope.from, until=scope.until;
            InspectorHistoryFilter.Range range=scope.range;
            String source=scope.source;
            if(focus!=null && focus.source==null) {
                from=Math.max(from==null ? Long.MIN_VALUE : from,focus.from);
                until=Math.min(until==null ? Long.MAX_VALUE : until,focus.until);
                focus=null;
                range=null;
            }
            if(focus!=null && !focus.source.isEmpty() && source==null) {
                source=focus.source;
                focus=null;
            }
            filter=scope.requests ? new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false)
                    : new InspectorHistoryFilter(scope.category,source,scope.outcome,scope.task,null,
                            from,until,scope.ceiling,false,range,focus);
        }
        boolean narrowed() {
            return filter.category!=null || filter.source!=null || filter.outcome!=null || filter.focus!=null
                    || filter.from!=null || filter.until!=null || filter.task!=null;
        }
        InspectorHistoryFilter reports(String request, boolean matching) {
            return matching ? new InspectorHistoryFilter(filter.category,filter.source,filter.outcome,filter.task,
                    request,filter.from,filter.until,filter.ceiling,false,filter.range,filter.focus)
                    : new InspectorHistoryFilter(null,null,null,null,request,null,null,filter.ceiling,false);
        }
    }
    static final class Receipt {
        final long time;
        final String kind;
        final boolean match, anchor;
        Receipt(long time,String kind,boolean match,boolean anchor) {
            this.time=time;
            this.kind=kind;
            this.match=match;
            this.anchor=anchor;
        }
    }
    static final class Bin {
        int used, skipped, errors;
        void add(String kind) {
            if("accepted".equals(kind)) used++;
            else if("discarded".equals(kind)) skipped++;
            else errors++;
        }
        int count() { return used+skipped+errors; }
    }
    // Only a full request detail can launch playback. Retain its ordered identities, not raw payloads.
    final List<String> identities;
    final List<InspectorServiceRun> runs;
    final Record request;
    final Link link;
    final InspectorRequestReading.Card card;
    final Bin total=new Bin(), hits=new Bin();
    final Bin[] bins=new Bin[InspectorRecordingPreview.BINS], matches=new Bin[bins.length];
    final long start,end;
    final Double focus;
    final long anchorTime;
    final Long onlyTime;
    final String anchorKind;
    boolean hasDistribution() {
        return end>start && (total.count()>1 || (onlyTime!=null && start==request.receivedAtMs
                && Long.toString(end).equals(request.fields.get("endedAtMs"))));
    }

    double fraction(long time) {
        return end>start ? Math.min(1,Math.max(0,(time-start)/(double)(end-start))) : 0.5;
    }

    InspectorRequestEvidence(Record request, Link link, List<Receipt> receipts, InspectorRequestReading.Card card) {
        this(request,link,receipts,card,Collections.emptyList(),Collections.emptyList());
    }

    InspectorRequestEvidence(Record request, Link link, List<Receipt> receipts, InspectorRequestReading.Card card,
                             List<String> identities,List<InspectorServiceRun> runs) {
        this.runs=Collections.unmodifiableList(runs);
        this.identities=Collections.unmodifiableList(identities);
        this.request=request;
        this.link=link;
        this.card=card;
        long a=request.receivedAtMs;
        long b=request.fields.containsKey("endedAtMs") ? Long.parseLong(request.fields.get("endedAtMs")) : a;
        for(Receipt r:receipts) { a=Math.min(a,r.time); b=Math.max(b,r.time); }
        start=a;
        end=Math.max(b,a);
        for(int i=0;i<bins.length;i++) { bins[i]=new Bin(); matches[i]=new Bin(); }
        Double marker=null;
        String kind=null;
        long time=0;
        for(Receipt r:receipts) {
            double f=fraction(r.time);
            int i=Math.min(bins.length-1,(int)(bins.length*f));
            bins[i].add(r.kind);
            total.add(r.kind);
            if(r.match) {
                matches[i].add(r.kind);
                hits.add(r.kind);
            }
            if(r.anchor) { marker=f; time=r.time; kind=r.kind; }
        }
        focus=marker;
        anchorTime=time;
        anchorKind=kind;
        onlyTime=receipts.size()==1 ? receipts.get(0).time : null;
    }
}

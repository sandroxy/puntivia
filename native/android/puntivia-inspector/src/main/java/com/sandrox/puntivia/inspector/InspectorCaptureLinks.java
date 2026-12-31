package com.sandrox.puntivia.inspector;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;
import com.sandrox.puntivia.inspector.InspectorRecordingArchive.Kind;

/** Subscription boundaries follow journal order, independently of foreground changes and clock resets. */
final class InspectorCaptureLinks {
    static final class Part {
        final String request;
        final long start;
        final Long end;
        final int ordinal, limit, count;
        final boolean interruption;
        Part(String request,long start,Long end,int ordinal,int limit,int count,boolean interruption) {
            this.request=request; this.start=start; this.end=end; this.ordinal=ordinal;
            this.limit=limit; this.count=count; this.interruption=interruption;
        }
    }
    final Item item;
    final List<Part> parts;
    InspectorCaptureLinks(Item item,List<Part> parts) {
        this.item=item;
        this.parts=Collections.unmodifiableList(parts);
    }
    String name(InspectorHistoryText text) {
        return item.name==null ? text.date(item.started,true) : item.name;
    }

    String label(int index,InspectorViews ui) {
        return ui.s(R.string.pv_capture_part,index+1,parts.size());
    }

    String time(int index,InspectorHistoryText text) {
        Part part=parts.get(index);
        if(part.end==null) return text.date(part.start,true)+" · "+text.s(R.string.pv_capture_no_time);
        if(!text.date(part.start,false).equals(text.date(part.end,false)))
            return text.date(part.start,true)+" – "+text.date(part.end,true);
        return text.readingTime(part.start,true)+" – "+text.readingTime(part.end,true);
    }

    boolean drawable() {
        if(parts.size()<2 || item.updated<=item.started) return false;
        long last=item.started;
        for(Part part:parts) {
            if(part.end==null || part.start<last || part.end<part.start || part.end>item.updated) return false;
            last=part.end;
        }
        return true;
    }

    static final class Match {
        final InspectorCaptureLinks capture;
        final int index;
        // A request association alone is not proof of an archived receipt.
        final boolean retained;
        Match(InspectorCaptureLinks capture,int index,boolean retained) {
            this.capture=capture; this.index=index; this.retained=retained;
        }
    }

    /** Worker-only incremental metadata. Never charge the archive's storage quota for a reverse index. */
    static final class Index {
        int checked, edges;
        private final List<Part> closed=new ArrayList<>();
        private String request;
        private int open, before;
        private long start;

        void add(Kind kind,String key,int ordinal,long wall) throws IOException {
            if(ordinal<=checked || ordinal<=edges) throw new IOException("Invalid recording boundary");
            if(kind==Kind.OPEN) {
                if(open!=0) throw new IOException("Overlapping recording subscriptions");
                request=key; open=ordinal; start=wall; before=ordinal-1-edges;
            } else if(kind!=Kind.ENTER_BACKGROUND && kind!=Kind.RETURN_FOREGROUND && open!=0) {
                closed.add(new Part(request,start,wall,open,ordinal,ordinal-1-edges-before,kind==Kind.FAILURE));
                open=0;
            }
            edges++;
        }

        InspectorCaptureLinks snapshot(Item item) throws IOException {
            List<Part> parts=new ArrayList<>(closed);
            if(open!=0) parts.add(new Part(request,start,null,open,checked+1,checked-edges-before,false));
            if(parts.isEmpty() || checked!=item.entries) throw new IOException("Missing recording boundary");
            for(Part p:parts) if(p.count<0) throw new IOException("Invalid report count");
            return new InspectorCaptureLinks(item,parts);
        }
    }
}

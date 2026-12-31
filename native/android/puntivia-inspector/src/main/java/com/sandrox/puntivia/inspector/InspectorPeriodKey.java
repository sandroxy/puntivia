package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A sealed interval has two wall times and a half-open range of receipt offsets, even when empty. */
final class InspectorPeriodKey {
    final boolean background;
    final long start,end;
    final int first,limit;

    private InspectorPeriodKey(boolean background,long start,long end,int first,int limit) {
        this.background=background;
        this.start=start;
        this.end=end;
        this.first=first;
        this.limit=limit;
    }

    static InspectorPeriodKey of(Period part) {
        return part.phase==Phase.FOREGROUND || part.phase==Phase.BACKGROUND ?
                new InspectorPeriodKey(part.phase==Phase.BACKGROUND,part.start,part.end,part.first,part.limit) : null;
    }

    // Qualify the unique reading key without changing the meaning of existing full-record rows.
    String key() { return (background ? "b/" : "f/")+start+"/"+end+"/"+first+"/"+limit; }

    static InspectorPeriodKey parse(String key) {
        String[] fields=key.split("/",-1);
        if(fields.length!=5 || !fields[0].equals("b") && !fields[0].equals("f"))
            throw new IllegalArgumentException("Invalid recording phase");
        InspectorPeriodKey value=new InspectorPeriodKey(fields[0].equals("b"),Long.parseLong(fields[1]),
                Long.parseLong(fields[2]),Integer.parseInt(fields[3]),Integer.parseInt(fields[4]));
        if(value.start>value.end || value.first<0 || value.first>value.limit)
            throw new IllegalArgumentException("Invalid recording interval");
        return value;
    }

    @Override public boolean equals(Object other) {
        if(!(other instanceof InspectorPeriodKey)) return false;
        InspectorPeriodKey p=(InspectorPeriodKey)other;
        return start==p.start && end==p.end && first==p.first && limit==p.limit && background==p.background;
    }

    @Override public int hashCode() { return java.util.Objects.hash(background,start,end,first,limit); }

    String caption(InspectorViews u,InspectorHistoryText clock) {
        return u.s(background ? pv_review_phase_back : pv_review_phase_front)+"  ·  "+rangeText(clock);
    }

    String rangeText(InspectorHistoryText clock) {
        boolean cross=!clock.date(start,false).equals(clock.date(end,false)), precise=end-start<1000;
        return cross ? clock.date(start,true)+" –\n"+clock.date(end,true) :
                clock.readingTime(start,precise)+" – "+clock.readingTime(end,precise);
    }
}

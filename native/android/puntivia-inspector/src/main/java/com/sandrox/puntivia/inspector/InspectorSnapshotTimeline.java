package com.sandrox.puntivia.inspector;

import java.util.List;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;
import static com.sandrox.puntivia.inspector.InspectorRequestEvidence.Bin;
import static com.sandrox.puntivia.inspector.InspectorRequestEvidence.Receipt;

/** Unlike directory thumbnails, every copy on a comparison page uses the same bin boundaries. */
final class InspectorSnapshotTimeline {
    final Item item;
    final Long last;
    final long start,end;
    final long[] times=new long[80];
    final Bin[] bins=new Bin[times.length];

    InspectorSnapshotTimeline(Item item,List<Receipt> reports,long start,long end) {
        this.item=item;
        this.start=start;
        this.end=end;
        last=reports.isEmpty() ? null : reports.get(reports.size()-1).time;
        for(Receipt report:reports) {
            int i=Math.min(times.length-1,(int)(times.length*fraction(report.time,start,end)));
            if(bins[i]==null) bins[i]=new Bin();
            bins[i].add(report.kind);
            times[i]=report.time;
        }
    }

    static double fraction(long time,long from,long until) {
        return until>from ? ((double)time-from)/((double)until-from) : 0.5;
    }
}

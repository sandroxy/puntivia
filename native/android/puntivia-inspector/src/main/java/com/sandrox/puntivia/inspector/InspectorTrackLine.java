package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.location.TrackSimplifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;

/** All coordinates and spans refer to replay indices, including both ends of a shortcut. */
final class InspectorTrackLine {
    static final class Source {
        final boolean processed;
        final List<int[]> groups=new ArrayList<>();
        final int[] rank;
        final double[] times;
        final int count,sections;
        final boolean adjustable;

        Source(InspectorTrackProcessing data,boolean processed) {
            this.processed=processed;
            InspectorTrack track=data.track;
            rank=new int[track.measured];
            Arrays.fill(rank,-1);
            times=new double[rank.length];
            int[] run=new int[rank.length];
            int size=0,n=0;
            for (int i=0;i<rank.length;i++) {
                times[i]=(double)track.stops.get(i).progressMs/track.playback.durationMs;
                if (processed && data.effects[i].removed()) continue;
                // Clock barriers used for rule evaluation need not be breaks in the displayed line.
                int prior=processed ? data.from[i] : data.before[i]==null ? -1 : i-1;
                if (prior<0 && size>0) {
                    groups.add(Arrays.copyOf(run,size));
                    size=0;
                } else if (prior>=0 && (size==0 || run[size-1]!=prior)) {
                    throw new IllegalStateException("Noncontiguous replay indices");
                }
                run[size++]=i;
                rank[i]=n++;
            }
            if (size>0) groups.add(Arrays.copyOf(run,size));
            count=n;
            int runs=0;
            boolean canReduce=false;
            for (int[] group : groups) {
                if (group.length>1) runs++;
                if (group.length>2) canReduce=true;
            }
            sections=runs;
            adjustable=canReduce;
        }
    }

    static final class Span {
        final int start,end,skipped;
        Span(int start,int end,int skipped) {
            this.start=start; this.end=end; this.skipped=skipped;
        }
    }

    final Source source;
    final List<int[]> groups;
    final boolean[] kept;
    final Span[] spans;
    final List<Integer> shortcuts;
    final double tolerance;
    final int count;

    InspectorTrackLine(Source source) { this(source,0,source.groups); }
    private InspectorTrackLine(Source source,double tolerance,List<int[]> lines) {
        this.source=source;
        this.tolerance=tolerance;
        groups=lines;
        shortcuts=new ArrayList<>();
        spans=new Span[source.rank.length];
        kept=new boolean[spans.length];
        int n=0;
        for (int[] line : lines) {
            int a=-1;
            for (int i : line) {
                kept[i]=true;
                n++;
                if (a>=0) {
                    Span span=new Span(a,i,source.rank[i]-source.rank[a]-1);
                    if (spans[a]==null) spans[a]=span;
                    for (int k=a+1;k<=i;k++) if (source.rank[k]>=0) spans[k]=span;
                    if (span.skipped>0) shortcuts.add(i);
                }
                a=i;
            }
        }
        count=n;
    }

    private InspectorTrackLine(InspectorTrackLine shape,double tolerance) {
        this.tolerance=tolerance;
        source=shape.source;
        groups=shape.groups;
        kept=shape.kept;
        spans=shape.spans;
        shortcuts=shape.shortcuts;
        count=shape.count;
    }

    int nextChange(int i) {
        if (shortcuts.isEmpty()) return -1;
        int end=spans[i]==null ? i : spans[i].end;
        for (int item : shortcuts) if (item>end) return item;
        return shortcuts.get(0);
    }

    /** Owned by one serial worker. No Activity, View or map references. */
    static final class Engine {
        private final Source source;
        private final List<InspectorTrack.Stop> stops;
        private InspectorTrackLine last;
        private final List<TrackSimplifier> lines=new ArrayList<>();

        Engine(Source source,InspectorTrack track) {
            this.source=source;
            stops=track.stops;
            lines.addAll(java.util.Collections.nCopies(source.groups.size(),null));
        }

        InspectorTrackLine render(double tolerance) {
            if (tolerance==0) return last=new InspectorTrackLine(source);
            boolean unchanged=last!=null;
            List<int[]> vertices=new ArrayList<>();
            for (int k=0;k<source.groups.size();k++) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                int[] group=source.groups.get(k);
                if (group.length<=2) { vertices.add(group); continue; }
                if (lines.get(k)==null) {
                    List<GeoPoint> coordinates=new ArrayList<>(group.length);
                    for (int i : group) coordinates.add(stops.get(i).coordinate);
                    lines.set(k,new TrackSimplifier(coordinates));
                }
                List<Integer> indices=lines.get(k).indices(tolerance);
                int[] line=new int[indices.size()];
                for (int i=0;i<line.length;i++) line[i]=group[indices.get(i)];
                vertices.add(line);
                if (unchanged && !Arrays.equals(last.groups.get(k),line)) unchanged=false;
            }
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            // Between split thresholds the geometry is identical. Keep it by identity so the
            // overlay and timeline can skip both path construction and transition restarts.
            last=unchanged ? new InspectorTrackLine(last,tolerance) : new InspectorTrackLine(source,tolerance,vertices);
            return last;
        }
    }
}

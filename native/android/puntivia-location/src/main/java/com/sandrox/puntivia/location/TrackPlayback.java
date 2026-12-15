package com.sandrox.puntivia.location;

import java.util.ArrayList;
import java.util.List;

/** Random access on the measured timeline. Never injects positions or starts a timer. */
public final class TrackPlayback {
    public static final class Frame {
        public final int segmentIndex, fromIndex, toIndex;
        public final long progressMs, sampledAtMs;
        public final GeoPoint coordinate;
        public final boolean interpolated;

        private Frame(TrackAnalysis analysis, Edge edge, long progress) {
            segmentIndex = edge.segment;
            fromIndex = edge.from;
            toIndex = edge.to;
            progressMs = progress;
            TrackAnalysis.Sample from = analysis.samples.get(fromIndex), to = analysis.samples.get(toIndex);
            long elapsed = progress - edge.start;
            sampledAtMs = from.sampledAtMs + elapsed;
            interpolated = elapsed > 0 && sampledAtMs < to.sampledAtMs;
            if (interpolated) {
                GreatCircleArc arc = new GreatCircleArc(from.coordinate, to.coordinate);
                coordinate = arc.point(arc.length * ((double) elapsed / (to.sampledAtMs - from.sampledAtMs)));
            } else coordinate = elapsed == 0 ? from.coordinate : to.coordinate;
        }
    }
    private static final class Edge {
        final int segment, from, to;
        final long start;
        Edge(int segment, int from, int to, long start) {
            this.segment = segment; this.from = from; this.to = to; this.start = start;
        }
    }
    private final TrackAnalysis analysis;
    private final List<Edge> edges = new ArrayList<>();
    public final long durationMs;

    public TrackPlayback(TrackAnalysis analysis) {
        if (analysis.durationMs == null) throw problem("missingTimedEdge");
        this.analysis = analysis;
        long time = 0;
        for (int segment = 0; segment < analysis.segments.size(); segment++) {
            List<Integer> group = analysis.segments.get(segment);
            for (int i = 1; i < group.size(); i++) {
                int from = group.get(i - 1), to = group.get(i);
                edges.add(new Edge(segment, from, to, time));
                time += analysis.samples.get(to).sampledAtMs - analysis.samples.get(from).sampledAtMs;
            }
        }
        durationMs = time;
    }

    private static LocationProblem problem(String code) { return new LocationProblem(code, "playback", code); }

    /** A shared boundary belongs to the next measured segment. The last frame is inclusive. */
    public Frame frameAt(long progressMs) {
        if (progressMs < 0 || progressMs > durationMs) throw problem("invalidProgress");
        int low = 0, high = edges.size() - 1;
        while (low < high) {
            int mid = low + (high - low + 1) / 2;
            if (edges.get(mid).start <= progressMs) low = mid;
            else high = mid - 1;
        }
        return new Frame(analysis, edges.get(low), progressMs);
    }

    /** Supply elapsed host time since the last seek or rate change, excluding pauses. */
    public Frame advance(long fromMs, long elapsedMs, double rate) {
        if (fromMs < 0 || fromMs > durationMs || elapsedMs < 0) throw problem("invalidProgress");
        if (!Double.isFinite(rate) || rate <= 0) throw problem("invalidRate");
        long delta = rate == 1 ? elapsedMs : (long) (elapsedMs * rate);
        return frameAt(fromMs + Math.min(durationMs - fromMs, delta));
    }
}

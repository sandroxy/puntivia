package com.sandrox.puntivia.inspector;

import com.baidu.location.BDLocation;
import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

/** Edges in playback order. Select existing edges, never join the survivors of a filter. */
final class InspectorTrackProfile {
    enum Filter { ALL, CHANGED, SAME }

    // Subdivide changed labels only. A GNSS label can itself come from a network
    // result, so only the original result codes establish a satellite/network transition.
    enum Change { SATELLITE_NETWORK, NETWORK_SUBTYPE, NETWORK_DETAIL, LABEL_ONLY }

    static final class Pair {
        final int end;
        final long progressMs;
        final double meters;
        // Null when either label is absent or unknown. A label change does not establish a provider switch.
        final Filter comparison;
        final Change change;
        final boolean sameLabelAcrossResults;

        Pair(int end, InspectorTrack.Stop a, InspectorTrack.Stop b) {
            this.end = end;
            progressMs = b.progressMs;
            meters = a.coordinate.distanceTo(b.coordinate);
            Source left = label(a.source), right = label(b.source);
            comparison = left == Source.UNKNOWN || right == Source.UNKNOWN ? null
                    : left == right ? Filter.SAME : Filter.CHANGED;
            change = comparison == Filter.CHANGED ? describe(a,b,left,right) : null;
            sameLabelAcrossResults = comparison == Filter.SAME && a.nativeCode != null && b.nativeCode != null
                    && !a.nativeCode.equals(b.nativeCode);
        }

        private static final String SATELLITE = Integer.toString(BDLocation.TypeGpsLocation);
        private static final String NETWORK = Integer.toString(BDLocation.TypeNetWorkLocation);

        private static Change describe(InspectorTrack.Stop a, InspectorTrack.Stop b, Source left, Source right) {
            boolean aNet = NETWORK.equals(a.nativeCode), bNet = NETWORK.equals(b.nativeCode);
            if ((aNet && SATELLITE.equals(b.nativeCode)) || (bNet && SATELLITE.equals(a.nativeCode)))
                return Change.SATELLITE_NETWORK;
            if (aNet && bNet)
                return left == Source.NETWORK || right == Source.NETWORK
                        ? Change.NETWORK_DETAIL : Change.NETWORK_SUBTYPE;
            return Change.LABEL_ONLY;
        }

        private static Source label(String raw) {
            if (raw == null) return Source.UNKNOWN;
            try { return Source.valueOf(raw.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException unknownLabel) { return Source.UNKNOWN; }
        }
    }

    static final class Series {
        final List<Pair> pairs;
        final double meters;
        final int peak, zeros;
        private Series(List<Pair> values) {
            pairs = Collections.unmodifiableList(values);
            double sum = 0;
            int maximum = -1, repeated = 0;
            for (int i=0; i<values.size(); i++) {
                Pair edge = values.get(i);
                sum += edge.meters;
                if (edge.meters == 0) repeated++;
                if (maximum < 0 || edge.meters > values.get(maximum).meters) maximum = i;
            }
            meters = sum;
            peak = maximum;
            zeros = repeated;
        }

        double maximum() { return peak < 0 ? 0 : pairs.get(peak).meters; }

        // Prefer the pair leading to this fix. At a section start inspect the outgoing pair.
        int near(int stop, List<InspectorTrack.Stop> stops) {
            if (pairs.isEmpty()) return -1;
            int lo=0, hi=pairs.size();
            while (lo < hi) {
                int mid = (lo+hi)/2;
                if (pairs.get(mid).end < stop) lo = mid+1; else hi = mid;
            }
            if (lo == pairs.size()) return lo-1;
            int end = pairs.get(lo).end;
            if (lo == 0 || end == stop || end == stop+1) return lo;
            long now = stops.get(stop).progressMs;
            return now-pairs.get(lo-1).progressMs <= pairs.get(lo).progressMs-now ? lo-1 : lo;
        }

        /** One maximum per display column. All underlying readings remain individually addressable. */
        int[] columns(int width, long durationMs) {
            int[] bins = new int[width+1];
            java.util.Arrays.fill(bins,-1);
            for (int k=0; k<pairs.size(); k++) {
                Pair p = pairs.get(k);
                int x = (int)Math.round((double)p.progressMs / durationMs * width);
                if (bins[x] < 0 || p.meters > pairs.get(bins[x]).meters) bins[x] = k;
            }
            return bins;
        }
    }

    static final class Total {
        int count;
        double meters;
    }

    final Series all, changed, same;
    private final EnumMap<Change,Total> changes = new EnumMap<>(Change.class);
    Total total(Change kind) { return changes.get(kind); }

    InspectorTrackProfile(List<InspectorTrack.Stop> stops) {
        List<Pair> edges = new ArrayList<>(), switches = new ArrayList<>(), stable = new ArrayList<>();
        for (int i=1; i<stops.size(); i++) {
            InspectorTrack.Stop a = stops.get(i-1), b = stops.get(i);
            if (a.section != b.section) continue;
            Pair p = new Pair(i,a,b);
            edges.add(p);
            if (p.comparison == Filter.CHANGED) {
                switches.add(p);
                Total total = changes.computeIfAbsent(p.change, key -> new Total());
                total.count++;
                total.meters += p.meters;
            }
            if (p.comparison == Filter.SAME) stable.add(p);
        }
        all = new Series(edges);
        changed = new Series(switches);
        same = new Series(stable);
    }

    Series series(Filter filter) {
        switch (filter) {
            case ALL: return all;
            case CHANGED: return changed;
            case SAME: return same;
            default: throw new AssertionError(filter);
        }
    }
}

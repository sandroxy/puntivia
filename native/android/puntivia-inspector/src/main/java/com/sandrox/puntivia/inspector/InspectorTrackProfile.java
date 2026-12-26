package com.sandrox.puntivia.inspector;

import com.baidu.location.BDLocation;
import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;

import static com.sandrox.puntivia.inspector.InspectorTrackSources.label;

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
    }

    static final class Series {
        final List<Pair> pairs;
        final double meters;
        final int peak, zeros;
        Series(List<Pair> values) {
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

    enum Metric { SPACING, ACCURACY, INTERVALS, SPEED, SOURCES }

    /** Keep both identities across a metric change. A section's first fix owns its outgoing pair. */
    static final class Focus {
        final InspectorTrack track;
        Metric metric = Metric.SPACING;
        private Filter filter = Filter.ALL;
        private int point, pairIndex = -1;
        InspectorTrackSpeeds.Mode speed;
        boolean isolated;
        InspectorTrackSources.Group source() { return track.profile.sources.group(point); }
        int adjacent(int step) {
            int index = selection();
            if (index < 0) return -1;
            if (metric == Metric.SOURCES && isolated) return track.profile.sources.adjacent(point,step);
            int next = index+step;
            return next >= 0 && next < count() ? next : -1;
        }
        boolean singlePoint() {
            return metric == Metric.SOURCES || metric == Metric.ACCURACY || metric == Metric.SPEED && speed == InspectorTrackSpeeds.Mode.REPORTED;
        }
        InspectorTrackIntervals.Clock clock;
        Focus(InspectorTrack track) {
            this.track = track;
            InspectorTrackSpeeds speeds = track.profile.speeds;
            speed = speeds.reported.count == 0 && speeds.between.count > 0
                    ? InspectorTrackSpeeds.Mode.BETWEEN : InspectorTrackSpeeds.Mode.REPORTED;
            clock = track.receiptTimeline ? InspectorTrackIntervals.Clock.RECEIVED : InspectorTrackIntervals.Clock.SAMPLED;
        }
        Filter filter() { return filter; }
        int point() { return point; }
        Series series() { return track.profile.series(filter); }
        Pair pair() { return pairIndex < 0 ? null : series().pairs.get(pairIndex); }
        // Time comparisons always cover the original pairs, even when the distance filter is empty.
        int intervalIndex() {
            if (filter == Filter.ALL) return pairIndex;
            return track.profile.all.near(pair() == null ? point : pair().end,track.stops);
        }
        Pair intervalPair() {
            int index = intervalIndex();
            return index < 0 ? null : track.profile.all.pairs.get(index);
        }
        Pair displayedPair() { return metric == Metric.INTERVALS || metric == Metric.SPEED ? intervalPair() : pair(); }
        int selection() {
            if (singlePoint()) return point;
            return metric == Metric.SPACING ? pairIndex : intervalIndex();
        }
        int count() {
            if (singlePoint()) return track.measured;
            return metric == Metric.SPACING ? series().pairs.size() : track.profile.all.pairs.size();
        }

        void compare(Filter group,int anchor) {
            metric = Metric.SPACING;
            isolated = false;
            filter = group;
            pairIndex = series().near(anchor,track.stops);
            point = pairIndex < 0 ? anchor : pair().end;
        }

        // Viewing the outgoing edge at a section start must not change the inspected fix.
        void showSpacing(int end) {
            metric = Metric.SPACING;
            isolated = false;
            filter = Filter.ALL;
            if (end >= 0) point = end;
            pairIndex = series().near(point,track.stops);
        }

        void select(int index) {
            if (metric == Metric.SPACING) {
                pairIndex = index;
                point = pair().end;
            } else {
                point = singlePoint() ? index : track.profile.all.pairs.get(index).end;
                // A previous source filter must never redirect a new point to a distant edge.
                Series all = track.profile.all;
                int incoming = all.near(point,track.stops);
                if (filter != Filter.ALL && incoming >= 0 && all.pairs.get(incoming).comparison != filter)
                    filter = Filter.ALL;
                pairIndex = filter == Filter.ALL ? incoming : series().near(point,track.stops);
            }
        }
    }

    /** One value per replay stop, including coincident fixes. Missing radii are not zero. */
    static final class Accuracy {
        final int count, largest;
        final Double minimum, median, maximum;

        Accuracy(List<InspectorTrack.Stop> stops) {
            double[] values = new double[stops.size()];
            int n = 0, peak = -1;
            for (int k=0;k<stops.size();k++) {
                Double radius = stops.get(k).accuracy;
                if (radius == null) continue;
                values[n++] = radius;
                if (peak < 0 || radius > stops.get(peak).accuracy) peak = k;
            }
            count = n;
            largest = peak;
            java.util.Arrays.sort(values,0,n);
            minimum = n == 0 ? null : values[0];
            maximum = n == 0 ? null : values[n-1];
            median = n == 0 ? null : values[(n-1)/2] + (values[n/2]-values[(n-1)/2])/2;
        }

        // A column can be empty, occupied only by missing fixes, or show the widest radius.
        static int[] columns(List<InspectorTrack.Stop> stops,int width,long duration) {
            int[] result = new int[width+1];
            java.util.Arrays.fill(result,-1);
            for (int i=0;i<stops.size();i++) {
                InspectorTrack.Stop stop = stops.get(i);
                int x = (int)Math.round((double)stop.progressMs/duration*width);
                int previous = result[x];
                if (previous < 0 || (stop.accuracy != null && (stops.get(previous).accuracy == null
                        || stop.accuracy > stops.get(previous).accuracy))) result[x] = i;
            }
            return result;
        }
    }

    final InspectorTrackSources sources;
    final InspectorTrackSpeeds speeds;
    final InspectorTrackIntervals intervals;
    final Accuracy accuracy;
    final Series all, changed, same;
    private final EnumMap<Change,Total> changes = new EnumMap<>(Change.class);
    Total total(Change kind) { return changes.get(kind); }

    InspectorTrackProfile(List<InspectorTrack.Stop> stops, InspectorTrackReports reports) {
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
        sources = new InspectorTrackSources(stops,edges);
        accuracy = new Accuracy(stops);
        all = new Series(edges);
        intervals = new InspectorTrackIntervals(edges,stops,reports);
        speeds = new InspectorTrackSpeeds(edges,stops,reports,intervals);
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

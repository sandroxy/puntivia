package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorTrackProfile.Pair;
import com.sandrox.puntivia.location.LocationDetails.Source;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Index the original observations. A label is neither a time span nor a provider diagnosis. */
final class InspectorTrackSources {
    static Source label(String raw) {
        if (raw == null) return Source.UNKNOWN;
        try { return Source.valueOf(raw.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException unknownLabel) { return Source.UNKNOWN; }
    }

    static final class Group {
        final Source label;
        final List<Integer> points;
        final InspectorTrackProfile.Accuracy accuracy;
        final InspectorTrackProfile.Series sequence;
        final Map<String,Integer> resultTypes;

        Group(Source label,List<Integer> points,List<InspectorTrack.Stop> stops,List<Pair> pairs) {
            this.label = label;
            this.points = Collections.unmodifiableList(points);
            List<InspectorTrack.Stop> samples = new ArrayList<>(points.size());
            Map<String,Integer> types = new LinkedHashMap<>();
            for (int index : points) {
                InspectorTrack.Stop stop = stops.get(index);
                samples.add(stop);
                String code = stop.nativeCode;
                types.merge(code == null || code.isEmpty() ? null : code,1,Integer::sum);
            }
            accuracy = new InspectorTrackProfile.Accuracy(samples);
            resultTypes = Collections.unmodifiableMap(types);
            sequence = new InspectorTrackProfile.Series(pairs);
        }

        /** Prefer the nearest observation in recording order, including at equal timestamps. */
        int nearest(int point) {
            int found = Collections.binarySearch(points,point);
            if (found >= 0) return point;
            int i = -found-1;
            if (i == 0) return points.get(0);
            if (i == points.size() || point-points.get(i-1) <= points.get(i)-point) return points.get(i-1);
            return points.get(i);
        }
    }

    final List<Group> groups;
    private final int[] rows, ranks;
    Group group(int point) { return groups.get(rows[point]); }
    int row(int point) { return rows[point]; }
    int adjacent(int point,int step) {
        List<Integer> list = group(point).points;
        int next = ranks[point]+step;
        return next >= 0 && next < list.size() ? list.get(next) : -1;
    }

    InspectorTrackSources(List<InspectorTrack.Stop> stops,List<Pair> edges) {
        EnumMap<Source,List<Integer>> points = new EnumMap<>(Source.class);
        EnumMap<Source,List<Pair>> same = new EnumMap<>(Source.class);
        for (int i=0;i<stops.size();i++)
            points.computeIfAbsent(label(stops.get(i).source),key -> new ArrayList<>()).add(i);
        for (Pair p : edges) if (p.comparison == InspectorTrackProfile.Filter.SAME)
            same.computeIfAbsent(label(stops.get(p.end).source),key -> new ArrayList<>()).add(p);
        rows = new int[stops.size()];
        ranks = new int[stops.size()];
        List<Group> groups = new ArrayList<>();
        for (Source key : new Source[]{Source.GNSS,Source.WIFI,Source.CELLULAR,Source.NETWORK,
                Source.SYSTEM,Source.OFFLINE,Source.CACHE,Source.UNKNOWN}) {
            List<Integer> list = points.get(key);
            if (list == null) continue;
            for (int k=0;k<list.size();k++) {
                rows[list.get(k)] = groups.size();
                ranks[list.get(k)] = k;
            }
            groups.add(new Group(key,list,stops,same.getOrDefault(key,Collections.emptyList())));
        }
        this.groups = Collections.unmodifiableList(groups);
    }
}

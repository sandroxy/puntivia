package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** A read-only slice of a single request in delivery order, independent of list pagination. */
final class InspectorTrack {
    final TrackPlayback playback;
    final boolean receiptTimeline;
    final int retained, measured, sections;
    final Double distanceMeters;
    /** The last sample of one section and the first of the next can share a playback time. */
    static final class Stop {
        final GeoPoint coordinate;
        final long timeMs, progressMs;
        final int section;
        final Double accuracy;
        final String source;
        Stop(TrackAnalysis.Sample sample, long progress, int section, String source) {
            coordinate = sample.coordinate;
            timeMs = sample.sampledAtMs;
            progressMs = progress;
            this.section = section;
            accuracy = sample.accuracyMeters;
            this.source = source;
        }
    }
    final List<Stop> stops;

    /** A display range, never a deletion, a noise threshold or evidence that the device was stationary. */
    static final class Repeat {
        final int first, last;
        Repeat(int first,int last) { this.first = first; this.last = last; }
    }
    private final Repeat[] repeats;
    final boolean singlePlace;

    private static boolean same(GeoPoint a, GeoPoint b) {
        return a.coordinateSystem == b.coordinateSystem && a.latitude == b.latitude && a.longitude == b.longitude;
    }
    Repeat repeatedAt(int index, boolean between) {
        Repeat r = repeats[index];
        return r != null && (!between || index < r.last) ? r : null;
    }


    int lastStop(long ms) {
        int lo = 0, hi = stops.size();
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (stops.get(mid).progressMs <= ms) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    private InspectorTrack(TrackAnalysis analysis, int retained, List<String> sources, boolean receiptTimeline) {
        this.receiptTimeline = receiptTimeline;
        this.retained = retained;
        distanceMeters = analysis.distanceMeters;
        playback = analysis.durationMs == null ? null : new TrackPlayback(analysis);
        List<Stop> measuredStops = new ArrayList<>();
        long elapsed = 0;
        int count = 0;
        for (List<Integer> group : analysis.segments) {
            if (group.size() < 2) continue;
            Long previous = null;
            for (int index : group) {
                TrackAnalysis.Sample sample = analysis.samples.get(index);
                if (previous != null) elapsed += sample.sampledAtMs - previous;
                measuredStops.add(new Stop(sample, elapsed, count, sources.get(index)));
                previous = sample.sampledAtMs;
            }
            count++;
        }
        sections = count;
        stops = java.util.Collections.unmodifiableList(measuredStops);
        measured = stops.size();
        repeats = new Repeat[measured];
        boolean one = measured > 0;
        for (int a = 0; a < measured;) {
            Stop start = stops.get(a);
            one &= same(stops.get(0).coordinate,start.coordinate);
            int b = a+1;
            while (b < measured && stops.get(b).section == start.section
                    && same(start.coordinate,stops.get(b).coordinate)) b++;
            if (b-a > 1) java.util.Arrays.fill(repeats,a,b,new Repeat(a,b-1));
            a = b;
        }
        singlePlace = one;
    }

    static final class Reader {
        private final int capacity;
        private TrackRecorder recorder;
        private boolean receiptTimeline = true;
        private final List<String> sources = new ArrayList<>();
        private int retained, sequence;
        private String session, attempt, building, floor;
        private long lastTime;

        Reader(int capacity) {
            this.capacity = capacity;
            recorder = new TrackRecorder(new TrackAnalysis.Policy(null,null,null),capacity);
        }

        void accept(InspectorHistoryDatabase.Record row) {
            retained++;
            Map<String,String> f = row.fields;
            if (!"fixAccepted".equals(row.outcome) || !f.containsKey("session") || !f.containsKey("attempt")
                    || !f.containsKey("sequence") || (!receiptTimeline && !f.containsKey("sampledAtMs")) || !f.containsKey("latitude")
                    || !f.containsKey("longitude") || !f.containsKey("coordinateSystem")) {
                session = null;
                return;
            }
            int next = Integer.parseInt(f.get("sequence"));
            // Never splice receipt times into a provider timeline, even for a missing prefix.
            if (receiptTimeline && f.containsKey("sampledAtMs")) {
                receiptTimeline = false;
                if (!sources.isEmpty()) {
                    recorder = new TrackRecorder(new TrackAnalysis.Policy(null,null,null),capacity);
                    sources.clear();
                    session = null;
                }
            }
            long time = receiptTimeline ? row.receivedAtMs : Long.parseLong(f.get("sampledAtMs"));
            boolean continuous = f.get("session").equals(session) && f.get("attempt").equals(attempt)
                && next == (long)sequence + 1 && time > lastTime
                && Objects.equals(building, f.get("buildingID")) && Objects.equals(floor, f.get("floor"));
            CoordinateSystem system = null;
            for (CoordinateSystem value : CoordinateSystem.values())
                if (value.identifier.equals(f.get("coordinateSystem"))) system = value;
            if (system == null) throw new LocationProblem("invalidSample","track","Unknown coordinate system");
            GeoPoint point = new GeoPoint(Double.parseDouble(f.get("latitude")),Double.parseDouble(f.get("longitude")),system);
            Double accuracy = f.get("accuracyMeters") == null ? null : Double.valueOf(f.get("accuracyMeters"));
            recorder.append(new TrackAnalysis.Sample(point, time, accuracy, !continuous));
            sources.add(f.get("source"));
            sequence = next;
            lastTime = time;
            session = f.get("session");
            attempt = f.get("attempt");
            building = f.get("buildingID");
            floor = f.get("floor");
        }
        InspectorTrack finish() { return new InspectorTrack(recorder.finish(), retained, sources, receiptTimeline); }
    }
}

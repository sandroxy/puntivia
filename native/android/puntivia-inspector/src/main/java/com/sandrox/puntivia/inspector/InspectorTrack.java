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
        Stop(GeoPoint point, long time, long progress, int section, Fix fix) {
            coordinate = point;
            timeMs = time;
            progressMs = progress;
            this.section = section;
            accuracy = fix.accuracy;
            source = fix.source;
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

    private InspectorTrack(TrackAnalysis analysis, int retained, List<Fix> fixes, List<Integer> heads, boolean receiptTimeline) {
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
                // Several observations can share one instant without adding a zero-duration edge.
                int limit = index + 1 < heads.size() ? heads.get(index + 1) : fixes.size();
                for (int k = heads.get(index); k < limit; k++) {
                    Fix fix = fixes.get(k);
                    measuredStops.add(new Stop(sample.coordinate, sample.sampledAtMs, elapsed, count, fix));
                }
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

    // Buffer only playback fields. The last retained fix can change the clock for the entire request.
    private static final class Fix {
        final GeoPoint point;
        final Long sampled;
        final long received;
        final String source, building, floor;
        final Double accuracy;
        final boolean continues;

        Fix(Map<String,String> f, long received, boolean continues) {
            CoordinateSystem system = null;
            for (CoordinateSystem value : CoordinateSystem.values())
                if (value.identifier.equals(f.get("coordinateSystem"))) system = value;
            if (system == null) throw new LocationProblem("invalidSample","track","Unknown coordinate system");
            point = new GeoPoint(Double.parseDouble(f.get("latitude")), Double.parseDouble(f.get("longitude")), system);
            sampled = f.containsKey("sampledAtMs") ? Long.valueOf(f.get("sampledAtMs")) : null;
            if (sampled != null && sampled < 0) throw new LocationProblem("invalidSample","track","Invalid sampling time");
            this.received = received;
            this.continues = continues;
            source = f.get("source");
            building = f.get("buildingID");
            floor = f.get("floor");
            accuracy = f.containsKey("accuracyMeters") ? Double.valueOf(f.get("accuracyMeters")) : null;
        }
    }

    static final class Reader {
        private final int capacity;
        private final List<Fix> fixes = new ArrayList<>();
        private boolean receiptTimeline;
        private int retained, sequence;
        private String session, attempt;
        private boolean connected;

        Reader(int capacity) {
            if (capacity <= 0) throw new LocationProblem("invalidCapacity","track","Invalid track capacity");
            this.capacity = capacity;
        }

        void accept(InspectorHistoryDatabase.Record row) {
            retained++;
            Map<String,String> f = row.fields;
            if (!f.containsKey("session") || !f.containsKey("attempt") || !f.containsKey("sequence")) {
                connected = false;
                return;
            }
            int next = Integer.parseInt(f.get("sequence"));
            connected &= f.get("session").equals(session) && f.get("attempt").equals(attempt)
                    && next == (long) sequence + 1;
            session = f.get("session");
            attempt = f.get("attempt");
            sequence = next;
            // These callbacks account for a sequence number but never replace a live fix.
            switch (row.outcome) {
                case "networkCacheReplay": case "sampleTimeRepeated": case "sampleOutOfOrder": return;
                case "fixAccepted": break;
                default: connected = false; return;
            }
            if (!f.containsKey("latitude") || !f.containsKey("longitude") || !f.containsKey("coordinateSystem")) {
                connected = false;
                return;
            }
            if (fixes.size() >= capacity) throw new LocationProblem("capacityReached","track","Track capacity reached");
            Fix fix = new Fix(f, row.receivedAtMs, connected);
            fixes.add(fix);
            if (fix.sampled == null) receiptTimeline = true;
            connected = true;
        }

        InspectorTrack finish() {
            TrackRecorder recorder = new TrackRecorder(new TrackAnalysis.Policy(null,null,null), capacity);
            List<Integer> heads = new ArrayList<>();
            Fix previous = null;
            long last = -1;
            Long knownSample = null;
            for (int i = 0; i < fixes.size(); i++) {
                Fix fix = fixes.get(i);
                long time = receiptTimeline ? fix.received : fix.sampled;
                boolean joins = previous != null && fix.continues && Objects.equals(previous.building, fix.building)
                        && Objects.equals(previous.floor, fix.floor);
                boolean coincident = joins && time == last && same(fix.point, previous.point);
                // A receipt timeline must not conceal a known reversal of provider time.
                if (joins && knownSample != null && fix.sampled != null
                        && (fix.sampled < knownSample || (!coincident && fix.sampled.equals(knownSample)))) joins = false;
                if (!joins || time < last || (time == last && !coincident)) knownSample = null;
                if (fix.sampled != null) knownSample = fix.sampled;
                previous = fix;
                if (joins && coincident) continue;
                recorder.append(new TrackAnalysis.Sample(fix.point, time, fix.accuracy, !joins || time <= last));
                heads.add(i);
                last = time;
            }
            return new InspectorTrack(recorder.finish(), retained, fixes, heads, receiptTimeline || fixes.isEmpty());
        }
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Objects;

/** A read-only slice of one request or active recording in delivery order, independent of list pagination. */
final class InspectorTrack {
    final TrackPlayback playback;
    final InspectorRecordingIndex recording;
    final boolean receiptTimeline;
    enum Link { CONTINUOUS, GAP, SEPARATE }
    final int retained, measured, sections;
    final InspectorTrackReports reports;
    final Double distanceMeters;
    /** The last sample of one section and the first of the next can share a playback time. */
    static final class Stop {
        final GeoPoint coordinate;
        final long timeMs, progressMs;
        final int section, report, vertex;
        final boolean gapBefore;
        final Double accuracy;
        final String source, nativeCode;
        Stop(GeoPoint point, long time, long progress, int section, Fix fix, int vertex, boolean gapBefore) {
            this.vertex = vertex;
            this.gapBefore = gapBefore;
            coordinate = point;
            timeMs = time;
            progressMs = progress;
            this.section = section;
            accuracy = fix.accuracy;
            source = fix.source;
            nativeCode = fix.nativeCode;
            report = fix.report;
        }
    }
    final List<Stop> stops;
    /** Indices of the first stop after each cut, including hard breaks. */
    final int[] cuts;
    final boolean hasGaps;

    /** A display range, never a deletion, a noise threshold or evidence that the device was stationary. */
    static final class Repeat {
        final int first, last;
        Repeat(int first,int last) { this.first = first; this.last = last; }
    }
    private final Repeat[] repeats;
    final boolean singlePlace;
    final InspectorTrackProfile profile;

    private static boolean same(GeoPoint a, GeoPoint b) {
        return a.coordinateSystem == b.coordinateSystem && a.latitude == b.latitude && a.longitude == b.longitude;
    }
    Repeat repeatedAt(int index, boolean between) {
        Repeat r = repeats[index];
        return r != null && (!between || index < r.last) ? r : null;
    }


    boolean displacesAcrossGap(int index) {
        Stop stop = stops.get(index);
        return stop.gapBefore && !same(stops.get(index-1).coordinate,stop.coordinate);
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

    private InspectorTrack(TrackAnalysis analysis, List<InspectorTrackReports.Entry> entries, List<Fix> fixes, List<Integer> heads,
                           Set<Integer> gaps, boolean receiptTimeline, InspectorRecordingIndex recording) {
        this.recording=recording;
        this.receiptTimeline = receiptTimeline;
        retained = entries.size();
        distanceMeters = analysis.distanceMeters;
        playback = analysis.durationMs == null ? null : new TrackPlayback(analysis);
        List<Stop> measuredStops = new ArrayList<>();
        long elapsed = 0;
        int count = 0, previousIndex = -1;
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
                    // A non-playable singleton between segments rules out a direct connector.
                    boolean gap = previousIndex >= 0 && index == previousIndex + 1
                            && k == heads.get(index) && gaps.contains(index);
                    measuredStops.add(new Stop(sample.coordinate, sample.sampledAtMs, elapsed, count, fix, k + (recording==null ? 0 : recording.vertexBase), gap));
                }
                previousIndex = index;
                previous = sample.sampledAtMs;
            }
            count++;
        }
        sections = count;
        stops = java.util.Collections.unmodifiableList(measuredStops);
        measured = stops.size();
        reports = new InspectorTrackReports(entries,stops,recording);
        cuts = new int[Math.max(0, sections - 1)];
        boolean anyGap = false;
        for (int i = 1; i < measured; i++) {
            Stop stop = stops.get(i);
            if (stop.section != stops.get(i-1).section) cuts[stop.section-1] = i;
            anyGap |= stop.gapBefore;
        }
        hasGaps = anyGap;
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
        profile = new InspectorTrackProfile(stops,reports);
    }

    // Keep playback inputs separate from reports that never become stops. The last retained fix can change the clock for the entire request.
    private static final class Fix {
        final GeoPoint point;
        final Long sampled;
        final long received;
        final int report;
        final String source, nativeCode, building, floor;
        final Double accuracy;
        final Link link;

        Fix(Fix fix, int first) {
            report = fix.report - first;
            point = fix.point;
            sampled = fix.sampled;
            received = fix.received;
            link = fix.link;
            source = fix.source;
            nativeCode = fix.nativeCode;
            building = fix.building;
            floor = fix.floor;
            accuracy = fix.accuracy;
        }

        Fix(Map<String,String> f, long received, Link link, int report) {
            this.report = report;
            CoordinateSystem system = null;
            for (CoordinateSystem value : CoordinateSystem.values())
                if (value.identifier.equals(f.get("coordinateSystem"))) system = value;
            if (system == null) throw new LocationProblem("invalidSample","track","Unknown coordinate system");
            point = new GeoPoint(Double.parseDouble(f.get("latitude")), Double.parseDouble(f.get("longitude")), system);
            sampled = f.containsKey("sampledAtMs") ? Long.valueOf(f.get("sampledAtMs")) : null;
            if (sampled != null && sampled < 0) throw new LocationProblem("invalidSample","track","Invalid sampling time");
            this.received = received;
            this.link = link;
            source = f.get("source");
            nativeCode = f.get("nativeCode");
            building = f.get("buildingID");
            floor = f.get("floor");
            accuracy = f.containsKey("accuracyMeters") ? Double.valueOf(f.get("accuracyMeters")) : null;
        }
    }

    static final class Vertex {
        final GeoPoint point;
        final Link link;
        private final Long knownSample;
        final Double distance;
        Vertex(GeoPoint point, Link link, Long knownSample, Double distance) {
            this.point = point;
            this.link = link;
            this.knownSample = knownSample;
            this.distance = distance;
        }
    }

    static final class Reader {
        private final int capacity;
        private final List<Fix> fixes = new ArrayList<>();
        private boolean receiptTimeline;
        private final List<InspectorTrackReports.Entry> entries = new ArrayList<>();
        private int sequence;
        private String session, attempt;
        private Link pending = Link.SEPARATE;

        Reader(int capacity) {
            if (capacity <= 0) throw new LocationProblem("invalidCapacity","track","Invalid track capacity");
            this.capacity = capacity;
        }

        void accept(InspectorHistoryDatabase.Record row) { accept(row, false); }

        private void markGap() {
            if (pending == Link.CONTINUOUS) pending = Link.GAP;
        }

        void accept(InspectorHistoryDatabase.Record row, boolean recovered) {
            entries.add(new InspectorTrackReports.Entry(row));
            Map<String,String> f = row.fields;
            if (!f.containsKey("session") || !f.containsKey("attempt") || !f.containsKey("sequence")) {
                pending = Link.SEPARATE;
                return;
            }
            int next = Integer.parseInt(f.get("sequence"));
            if (!f.get("session").equals(session) || next <= 0) pending = Link.SEPARATE;
            else if (!f.get("attempt").equals(attempt)) {
                if (recovered) markGap();
                else pending = Link.SEPARATE;
            } else if (next <= sequence) pending = Link.SEPARATE;
            else if (next > (long)sequence + 1) markGap();
            session = f.get("session");
            attempt = f.get("attempt");
            sequence = next;
            // Replays account for a callback. No later outcome can undo a hard boundary.
            switch (row.outcome) {
                case "networkCacheReplay": case "sampleTimeRepeated": case "sampleOutOfOrder": return;
                case "providerUnavailable": markGap(); return;
                case "fixAccepted": break;
                default: pending = Link.SEPARATE; return;
            }
            if (!f.containsKey("latitude") || !f.containsKey("longitude")) { markGap(); return; }
            if (!f.containsKey("coordinateSystem")) { pending = Link.SEPARATE; return; }
            if (fixes.size() >= capacity) throw new LocationProblem("capacityReached","track","Track capacity reached");
            Fix fix = new Fix(f, row.receivedAtMs, pending, entries.size());
            fixes.add(fix);
            if (fix.sampled == null) receiptTimeline = true;
            pending = Link.CONTINUOUS;
        }

        private long time(Fix fix) { return receiptTimeline ? fix.received : fix.sampled; }

        private boolean sameLevel(Fix a, Fix b) {
            return Objects.equals(a.building, b.building) && Objects.equals(a.floor, b.floor);
        }

        // A single missing label, bracketed by matching observations, need not split a floor.
        private boolean missingLabel(int i) {
            if (i < 1 || i + 1 >= fixes.size()) return false;
            Fix a = fixes.get(i-1), b = fixes.get(i), c = fixes.get(i+1);
            return b.link == Link.CONTINUOUS && c.link == Link.CONTINUOUS
                    && time(a) < time(b) && time(b) < time(c) && sameLevel(a,c)
                    && (b.building == null || b.building.equals(a.building))
                    && (b.floor == null || b.floor.equals(a.floor));
        }

        private Link linkAt(int i, Long knownSample) {
            Fix fix = fixes.get(i);
            if (i == 0) return Link.SEPARATE;
            Fix previous = fixes.get(i-1);
            long last = time(previous), time = time(fix);
            if (time < last || (!sameLevel(previous, fix) && !missingLabel(i - 1) && !missingLabel(i)))
                return Link.SEPARATE;
            boolean coincident = fix.link == Link.CONTINUOUS && time == last && same(fix.point, previous.point);
            if (time == last && !coincident) return Link.SEPARATE;
            // A receipt timeline must not conceal a known reversal of provider time.
            if (knownSample != null && fix.sampled != null
                    && (fix.sampled < knownSample || (!coincident && fix.sampled.equals(knownSample)))) return Link.SEPARATE;
            return fix.link;
        }

        private Long watermark(Fix fix, Link link, Long prior) {
            return fix.sampled != null || link != Link.CONTINUOUS ? fix.sampled : prior;
        }

        List<InspectorTrackReports.Entry> reports() { return java.util.Collections.unmodifiableList(entries); }

        void startSection() { pending = Link.SEPARATE; }

        // Only a bracketed floor label can change the previous edge. Switching clocks
        // is the sole case requiring a rebuild, and can happen only once.
        InspectorTrackReports.Entry append(InspectorHistoryDatabase.Record row, List<Vertex> path, boolean recovered) {
            boolean received = receiptTimeline;
            accept(row,recovered);
            if (path.size() < fixes.size()) {
                if (received != receiptTimeline) path.clear();
                else if (!path.isEmpty()) path.remove(path.size()-1);
                while (path.size() < fixes.size()) {
                    int i = path.size();
                    Fix fix = fixes.get(i);
                    Vertex prior = i == 0 ? null : path.get(i-1);
                    Long known = prior == null ? null : prior.knownSample;
                    Link link = linkAt(i,known);
                    Double distance = prior == null ? null : prior.distance;
                    if (link == Link.CONTINUOUS && time(fix) > time(fixes.get(i-1)))
                        distance = (distance == null ? 0 : distance) + prior.point.distanceTo(fix.point);
                    path.add(new Vertex(fix.point, link, watermark(fix,link,known), distance));
                }
            }
            return entries.get(entries.size()-1);
        }

        // Playback coalesces coincident timestamps. A later fix at the same position
        // still defines a real interval, and contributes a section with zero distance.
        int sections(List<Vertex> path) {
            int count = 0;
            boolean counted = false;
            for (int i=1;i<path.size();i++) {
                if (path.get(i).link!=Link.CONTINUOUS) counted=false;
                else if (!counted && time(fixes.get(i))>time(fixes.get(i-1))) {
                    counted=true;
                    count++;
                }
            }
            return count;
        }

        // Re-evaluate continuity without outside neighbours. The map still owns the full vertex array.
        InspectorTrack slice(InspectorBackgroundSnapshot.Period part, InspectorRecordingIndex recording) {
            int first=part.first,limit=part.limit;
            Reader selected = new Reader(capacity);
            selected.entries.addAll(entries.subList(first,limit));
            int base = 0;
            for (Fix fix : fixes) {
                if (fix.report <= first) { base++; continue; }
                if (fix.report > limit) break;
                if (fix.sampled == null) selected.receiptTimeline = true;
                selected.fixes.add(new Fix(fix,first));
            }
            InspectorRecordingIndex scope=recording.slice(first,limit,base);
            scope.period=InspectorPeriodKey.of(part);
            return selected.finish(scope);
        }

        InspectorTrack finish() { return finish(null); }

        InspectorTrack finish(InspectorRecordingIndex recording) {
            TrackRecorder recorder = new TrackRecorder(new TrackAnalysis.Policy(null,null,null), capacity);
            List<Integer> heads = new ArrayList<>();
            Set<Integer> gaps = new java.util.HashSet<>();
            Long knownSample = null;
            for (int i = 0; i < fixes.size(); i++) {
                Fix fix = fixes.get(i);
                long time = time(fix);
                Link link = linkAt(i,knownSample);
                knownSample = watermark(fix,link,knownSample);
                if (link == Link.CONTINUOUS && time == time(fixes.get(i-1))) continue;
                if (link == Link.GAP) gaps.add(heads.size());
                recorder.append(new TrackAnalysis.Sample(fix.point, time, fix.accuracy, link != Link.CONTINUOUS));
                heads.add(i);
            }
            return new InspectorTrack(recorder.finish(), entries, fixes, heads, gaps, receiptTimeline || fixes.isEmpty(), recording);
        }
    }
}

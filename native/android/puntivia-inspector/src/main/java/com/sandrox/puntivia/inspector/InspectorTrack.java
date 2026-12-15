package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.Map;
import java.util.Objects;

/** A read-only slice of a single request in delivery order, independent of list pagination. */
final class InspectorTrack {
    final TrackPlayback playback;
    final int retained, measured, sections;
    final Double distanceMeters;
    private InspectorTrack(TrackAnalysis analysis, int retained) {
        this.retained = retained;
        distanceMeters = analysis.distanceMeters;
        playback = analysis.durationMs == null ? null : new TrackPlayback(analysis);
        int edges = 0, count = 0;
        for (java.util.List<Integer> group : analysis.segments) {
            if (group.size() > 1) { edges += group.size() - 1; count++; }
        }
        sections = count;
        measured = edges + count;
    }

    static final class Reader {
        private final TrackRecorder recorder;
        private int retained, sequence;
        private String session, attempt, building, floor;
        private long lastTime;

        Reader(int capacity) { recorder = new TrackRecorder(new TrackAnalysis.Policy(null,null,null),capacity); }

        void accept(InspectorHistoryDatabase.Record row) {
            retained++;
            Map<String,String> f = row.fields;
            if (!"fixAccepted".equals(row.outcome) || !f.containsKey("session") || !f.containsKey("attempt")
                    || !f.containsKey("sequence") || !f.containsKey("sampledAtMs") || !f.containsKey("latitude")
                    || !f.containsKey("longitude") || !f.containsKey("coordinateSystem")) {
                session = null;
                return;
            }
            int next = Integer.parseInt(f.get("sequence"));
            long time = Long.parseLong(f.get("sampledAtMs"));
            boolean continuous = f.get("session").equals(session) && f.get("attempt").equals(attempt)
                && next == (long)sequence + 1 && time > lastTime
                && Objects.equals(building, f.get("buildingID")) && Objects.equals(floor, f.get("floor"));
            CoordinateSystem system = null;
            for (CoordinateSystem value : CoordinateSystem.values())
                if (value.identifier.equals(f.get("coordinateSystem"))) system = value;
            if (system == null) throw new LocationProblem("invalidSample","track","Unknown coordinate system");
            GeoPoint point = new GeoPoint(Double.parseDouble(f.get("latitude")),Double.parseDouble(f.get("longitude")),system);
            recorder.append(new TrackAnalysis.Sample(point, time, null, !continuous));
            sequence = next;
            lastTime = time;
            session = f.get("session");
            attempt = f.get("attempt");
            building = f.get("buildingID");
            floor = f.get("floor");
        }
        InspectorTrack finish() { return new InspectorTrack(recorder.finish(),retained); }
    }
}

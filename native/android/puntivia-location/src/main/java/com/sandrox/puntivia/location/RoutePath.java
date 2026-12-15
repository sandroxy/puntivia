package com.sandrox.puntivia.location;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Local geometry of one continuous, directed polyline. No road network or location permission is used. */
public final class RoutePath {
    // Below this distance, rotation and coordinate round trips can change an exact match.
    private static final double ROUND_OFF_METERS = 1e-7;

    private static final class Leg {
        final int index;
        final double start;
        final GreatCircleArc arc;
        Leg(int index, double start, GreatCircleArc arc) {
            this.index = index;
            this.start = start;
            this.arc = arc;
        }
    }

    public static final class Match {
        /** Zero-based start vertex in the input. At a shared vertex the incoming leg wins. */
        public final int segmentIndex;
        public final GeoPoint coordinate;
        public final double progressMeters, remainingMeters, offsetMeters;

        private Match(Leg leg, double along, double total, GeoPoint sample) {
            segmentIndex = leg.index;
            coordinate = leg.arc.point(along);
            progressMeters = leg.start + along;
            remainingMeters = Math.max(0, total - progressMeters);
            double distance = sample.distanceTo(coordinate);
            offsetMeters = distance < ROUND_OFF_METERS ? 0 : distance;
        }
    }

    public static final class Section {
        public final RoutePath path;
        /** Maps a match's segmentIndex to the original zero-based step index. */
        public final List<Integer> stepIndices;
        private Section(List<GeoPoint> points, List<Integer> indices) {
            path = new RoutePath(points);
            stepIndices = Collections.unmodifiableList(new ArrayList<>(indices));
        }
    }

    /** Supply one entry per route step, including empty steps. Never pass rendered connectors. */
    public static List<Section> sections(List<? extends List<GeoPoint>> steps) {
        List<Section> result = new ArrayList<>();
        List<GeoPoint> vertices = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        CoordinateSystem system = null;
        int index = 0;
        for (List<GeoPoint> step : steps) {
            GeoPoint last = vertices.isEmpty() ? null : vertices.get(vertices.size() - 1);
            List<GeoPoint> distinct = new ArrayList<>();
            for (GeoPoint point : step) {
                if (system != null && system != point.coordinateSystem) throw mismatch();
                system = point.coordinateSystem;
                if (distinct.isEmpty() || new GreatCircleArc(distinct.get(distinct.size() - 1), point).length > 0)
                    distinct.add(point);
            }
            if (last != null && (distinct.size() < 2 || last.latitude != distinct.get(0).latitude
                    || last.longitude != distinct.get(0).longitude)) {
                result.add(new Section(vertices, indices));
                vertices.clear();
                indices.clear();
            }
            if (distinct.size() >= 2) {
                if (vertices.isEmpty()) vertices.add(distinct.get(0));
                for (int i = 1; i < distinct.size(); i++) {
                    vertices.add(distinct.get(i));
                    indices.add(index);
                }
            }
            index++;
        }
        if (!vertices.isEmpty()) result.add(new Section(vertices, indices));
        return Collections.unmodifiableList(result);
    }

    public final CoordinateSystem coordinateSystem;
    public final double lengthMeters;
    private final List<Leg> legs = new ArrayList<>();

    public RoutePath(List<GeoPoint> vertices) {
        GeoPoint previous = null;
        double length = 0;
        int index = 0;
        for (GeoPoint next : vertices) {
            Objects.requireNonNull(next);
            if (previous != null) {
                if (previous.coordinateSystem != next.coordinateSystem) throw mismatch();
                GreatCircleArc arc = new GreatCircleArc(previous, next);
                if (arc.length > 0) {
                    legs.add(new Leg(index - 1, length, arc));
                    length += arc.length;
                }
            }
            previous = next;
            index++;
        }
        if (legs.isEmpty()) throw new LocationProblem("invalidPath", "routePath", "Supply two or more distinct vertices");
        coordinateSystem = previous.coordinateSystem;
        lengthMeters = length;
    }

    private static LocationProblem mismatch() {
        return new LocationProblem("coordinateSystemMismatch", "routePath", "Use one coordinate system");
    }

    /** Great-circle interpolation by distance, with no extrapolation beyond the route. */
    public GeoPoint pointAt(double progressMeters) {
        if (!Double.isFinite(progressMeters) || progressMeters < 0 || progressMeters > lengthMeters)
            throw new LocationProblem("invalidProgress", "routePath", "Progress lies outside this route");
        int low = 0, high = legs.size() - 1;
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (legs.get(mid).start <= progressMeters) low = mid;
            else high = mid - 1;
        }
        Leg leg = legs.get(low);
        return leg.arc.point(progressMeters == lengthMeters ? leg.arc.length : progressMeters - leg.start);
    }

    /** Minimum distance to the finite path, including its ends, without choosing an along-route position. */
    public double offsetMeters(GeoPoint sample) {
        if (sample.coordinateSystem != coordinateSystem) throw mismatch();
        GreatCircleArc.Vector vector = GreatCircleArc.Vector.of(sample);
        double minimum = Double.POSITIVE_INFINITY;
        for (Leg leg : legs) {
            minimum = Math.min(minimum, leg.arc.offset(sample, vector));
            if (minimum < ROUND_OFF_METERS) return 0;
        }
        return minimum;
    }

    /**
     * Local distance minima in travel order, within the corridor and within ambiguityMeters of the
     * smallest offset. Repeated visits remain distinct. Empty means outside, never a forced snap.
     */
    public List<Match> matches(GeoPoint sample, double maxOffsetMeters, double ambiguityMeters) {
        if (sample.coordinateSystem != coordinateSystem) throw mismatch();
        validateTolerances(maxOffsetMeters, ambiguityMeters);
        GreatCircleArc.Vector target = GreatCircleArc.Vector.of(sample);
        List<Match> candidates = new ArrayList<>();
        double nearest = maxOffsetMeters;
        double along = legs.get(0).arc.along(target);
        for (int i = 0; i < legs.size(); i++) {
            Leg leg = legs.get(i);
            double next = i + 1 < legs.size() ? legs.get(i + 1).arc.along(target) : 0;
            // An endpoint is a minimum only when neither incident segment leads closer.
            if (Double.isFinite(along) && (i == 0 || along > 0) && (along < leg.arc.length || next == 0)) {
                Match candidate = new Match(leg, along, lengthMeters, sample);
                if (candidate.offsetMeters <= maxOffsetMeters && candidate.offsetMeters <= nearest + ambiguityMeters + ROUND_OFF_METERS) {
                    nearest = Math.min(nearest, candidate.offsetMeters);
                    candidates.add(candidate);
                }
            }
            along = next;
        }
        double limit = nearest + ambiguityMeters + ROUND_OFF_METERS;
        candidates.removeIf(match -> match.offsetMeters > limit);
        return Collections.unmodifiableList(candidates);
    }

    static void validateTolerances(double maxOffsetMeters, double ambiguityMeters) {
        if (!Double.isFinite(maxOffsetMeters) || maxOffsetMeters < 0 || maxOffsetMeters >= Math.PI * GreatCircleArc.RADIUS / 2 ||
                !Double.isFinite(ambiguityMeters) || ambiguityMeters < 0)
            throw new LocationProblem("invalidTolerance", "routePath", "Use nonnegative distances and a corridor below a quarter circumference");
    }
}

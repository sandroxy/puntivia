package com.sandrox.puntivia.location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable analysis of caller-owned samples in acquisition order. Does not start or change a watch. */
public final class TrackAnalysis {
    public static final class Sample {
        public final GeoPoint coordinate;
        public final Long sampledAtMs;
        public final Double accuracyMeters;
        /** The first sample after resuming or changing the acquisition session. */
        public final boolean startsSegment;

        public Sample(LocationFix fix, boolean startsSegment) {
            this(fix.coordinate, fix.sampledAtMs, fix.horizontalAccuracyMeters, startsSegment);
        }

        public Sample(GeoPoint coordinate, Long sampledAtMs, Double accuracyMeters, boolean startsSegment) {
            this.coordinate = Objects.requireNonNull(coordinate);
            if ((sampledAtMs != null && sampledAtMs < 0) ||
                    (accuracyMeters != null && (!Double.isFinite(accuracyMeters) || accuracyMeters < 0)))
                throw new LocationProblem("invalidSample", "track", "Use nonnegative Unix milliseconds and finite accuracy in metres");
            this.sampledAtMs = sampledAtMs;
            this.accuracyMeters = accuracyMeters;
            this.startsSegment = startsSegment;
        }
    }

    /** Null disables the corresponding test. Thresholds are never inferred from the travel mode. */
    public static final class Policy {
        public final Long maxGapMs;
        public final Double maxAccuracyMeters, maxSpeedMetersPerSecond;

        public Policy(Long maxGapMs, Double maxAccuracyMeters, Double maxSpeedMetersPerSecond) {
            if ((maxGapMs != null && maxGapMs <= 0) ||
                    (maxAccuracyMeters != null && (!Double.isFinite(maxAccuracyMeters) || maxAccuracyMeters < 0)) ||
                    (maxSpeedMetersPerSecond != null && (!Double.isFinite(maxSpeedMetersPerSecond) || maxSpeedMetersPerSecond <= 0)))
                throw new LocationProblem("invalidPolicy", "track", "Use positive gap and speed and nonnegative accuracy");
            this.maxGapMs = maxGapMs;
            this.maxAccuracyMeters = maxAccuracyMeters;
            this.maxSpeedMetersPerSecond = maxSpeedMetersPerSecond;
        }

        boolean gap(Sample a, Sample b) {
            return maxGapMs != null && b.sampledAtMs - a.sampledAtMs > maxGapMs;
        }
        boolean fast(Sample a, Sample b) {
            return maxSpeedMetersPerSecond != null &&
                    a.coordinate.distanceTo(b.coordinate) / ((b.sampledAtMs - a.sampledAtMs) / 1000.0) > maxSpeedMetersPerSecond;
        }
        Decision excluded(Sample sample) {
            if (maxAccuracyMeters == null) return null;
            if (sample.accuracyMeters == null) return Decision.ACCURACY_UNKNOWN;
            return sample.accuracyMeters > maxAccuracyMeters ? Decision.POOR_ACCURACY : null;
        }
        // Suppress an isolated excursion only if the replacement edge passes every continuity test.
        boolean spike(Sample a, Sample b, Sample c) {
            return !c.startsSegment && c.sampledAtMs != null && c.sampledAtMs > b.sampledAtMs &&
                    excluded(c) == null && !gap(a, c) && fast(b, c) && !fast(a, c);
        }
    }

    public enum Decision {
        START, CONTINUE, GAP, SPEED_BREAK, UNTIMED,
        REPEATED_TIME, OUT_OF_ORDER, ACCURACY_UNKNOWN, POOR_ACCURACY, ISOLATED_SPIKE
    }

    public final List<Sample> samples;
    /** One decision per input, including excluded samples. */
    public final List<Decision> decisions;
    /** Original zero-based sample indices, never connected across a break. */
    public final List<List<Integer>> segments;
    /** Both totals are absent without a timed edge. A stationary edge measures zero metres. */
    public final Double distanceMeters;
    public final Long durationMs;

    public TrackAnalysis(List<Sample> input) { this(input, new Policy(null, null, null)); }

    public TrackAnalysis(List<Sample> input, Policy policy) {
        this(record(input, policy));
    }

    private static TrackRecorder record(List<Sample> samples, Policy policy) {
        TrackRecorder recorder = new TrackRecorder(policy, Math.max(1, samples.size()));
        for (Sample sample : samples) recorder.append(sample);
        return recorder;
    }

    TrackAnalysis(TrackRecorder recorder) {
        samples = Collections.unmodifiableList(new ArrayList<>(recorder.samples));
        decisions = Collections.unmodifiableList(new ArrayList<>(recorder.decisions));
        List<List<Integer>> groups = new ArrayList<>();
        List<Integer> current = null;
        for (int index = 0; index < decisions.size(); index++) {
            switch (decisions.get(index)) {
                case START: case GAP: case SPEED_BREAK: case UNTIMED:
                    current = new ArrayList<>();
                    groups.add(Collections.unmodifiableList(current));
                    break;
                case CONTINUE: break;
                default: continue;
            }
            current.add(index);
        }
        segments = Collections.unmodifiableList(groups);
        durationMs = recorder.durationMs();
        distanceMeters = recorder.distanceMeters();
    }

    /** Order-aware Douglas–Peucker per segment. Zero disables simplification. Totals never use the display path. */
    public List<List<Integer>> simplified(double toleranceMeters) {
        if (!Double.isFinite(toleranceMeters) || toleranceMeters < 0)
            throw new LocationProblem("invalidTolerance", "track", "Use a finite nonnegative tolerance");
        if (toleranceMeters == 0) return segments;
        List<List<Integer>> output = new ArrayList<>();
        for (List<Integer> group : segments) {
            if (group.size() < 3) { output.add(group); continue; }
            boolean[] keep = new boolean[group.size()];
            int last = group.size() - 1;
            keep[0] = keep[last] = true;
            ArrayDeque<int[]> ranges = new ArrayDeque<>();
            ranges.push(new int[]{0, last});
            while (!ranges.isEmpty()) {
                int[] range = ranges.pop();
                int left = range[0], right = range[1];
                int split = splitIndex(group, left, right, toleranceMeters);
                if (split < 0) continue;
                keep[split] = true;
                if (left+1 < split) ranges.push(new int[]{left, split});
                if (split+1 < right) ranges.push(new int[]{split, right});
            }
            List<Integer> simplified = new ArrayList<>();
            for (int k = 0; k <= last; k++) if (keep[k]) simplified.add(group.get(k));
            output.add(Collections.unmodifiableList(simplified));
        }
        return Collections.unmodifiableList(output);
    }

    private int splitIndex(List<Integer> group, int left, int right, double tolerance) {
        GreatCircleArc arc;
        try {
            arc = new GreatCircleArc(samples.get(group.get(left)).coordinate, samples.get(group.get(right)).coordinate);
        } catch (LocationProblem problem) {
            if (!"ambiguousArc".equals(problem.code)) throw problem;
            // Opposite ends have no unique shortcut. Retain a real intermediate observation.
            return left + (right - left) / 2;
        }
        double furthest = 0, largest = tolerance;
        int split = -1;
        for (int k = left + 1; k < right; k++) {
            GeoPoint sample = samples.get(group.get(k)).coordinate;
            double station = arc.along(GreatCircleArc.Vector.of(sample));
            // A replacement line must pass the observations in order, even on the same street.
            if (Double.isFinite(station)) furthest = Math.max(furthest, station);
            double error = sample.distanceTo(arc.point(furthest));
            if (error > largest) {
                split = k;
                largest = error;
            }
        }
        return split;
    }
}

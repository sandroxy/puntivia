package com.sandrox.puntivia.location;

import java.util.List;
import java.util.Objects;

/** Tracks projected progress on one continuous section. Never assumes forward travel or road identity. */
public final class RouteProgress {
    public enum Evidence { UNIQUE, CONTINUOUS, AMBIGUOUS, UNREACHABLE, OUTSIDE, UNTIMED, REPEATED_TIME, OUT_OF_ORDER }
    public static final class Update {
        public final Evidence evidence;
        public final List<RoutePath.Match> candidates;
        /** Present only for a single plausible projection. All geometric alternatives survive. */
        public final RoutePath.Match selected;
        private Update(Evidence reason, List<RoutePath.Match> candidates, RoutePath.Match selected) {
            this.evidence = reason;
            this.candidates = candidates;
            this.selected = selected;
        }
    }
    private final RoutePath path;
    private final double offset, ambiguity, speed;
    private final long gap;
    private Long latest, anchorTime;
    private double progress;

    public RouteProgress(RoutePath path, double maxOffsetMeters, double ambiguityMeters,
                         double maxSpeedMetersPerSecond, long maxGapMs) {
        RoutePath.validateTolerances(maxOffsetMeters, ambiguityMeters);
        if (!Double.isFinite(maxSpeedMetersPerSecond) || maxSpeedMetersPerSecond <= 0 || maxGapMs <= 0)
            throw new LocationProblem("invalidPolicy", "routeProgress", "Speed and gap must be positive");
        this.path = Objects.requireNonNull(path);
        offset = maxOffsetMeters;
        ambiguity = ambiguityMeters;
        speed = maxSpeedMetersPerSecond;
        gap = maxGapMs;
    }

    /** The speed bound applies to projected distance. An ambiguous fix cannot move the anchor. */
    public Update observe(TrackAnalysis.Sample sample) {
        List<RoutePath.Match> all = path.matches(sample.coordinate, offset, ambiguity);
        if (sample.startsSegment) latest = anchorTime = null;
        Long time = sample.sampledAtMs;
        if (time == null) {
            anchorTime = null;
            return new Update(Evidence.UNTIMED, all, null);
        }
        if (latest != null && time <= latest)
            return new Update(time.equals(latest) ? Evidence.REPEATED_TIME : Evidence.OUT_OF_ORDER, all, null);
        latest = time;
        if (all.isEmpty()) {
            anchorTime = null;
            return new Update(Evidence.OUTSIDE, all, null);
        }
        if (anchorTime != null && time - anchorTime > gap) anchorTime = null;
        double reach = anchorTime == null ? Double.POSITIVE_INFINITY : speed * ((time - anchorTime) / 1000.0);
        RoutePath.Match match = null;
        for (RoutePath.Match candidate : all) {
            if (Math.abs(candidate.progressMeters - progress) > reach) continue;
            if (match != null) return new Update(Evidence.AMBIGUOUS, all, null);
            match = candidate;
        }
        if (match == null) return new Update(Evidence.UNREACHABLE, all, null);
        Evidence reason = anchorTime == null ? Evidence.UNIQUE : Evidence.CONTINUOUS;
        anchorTime = time;
        progress = match.progressMeters;
        return new Update(reason, all, match);
    }
}

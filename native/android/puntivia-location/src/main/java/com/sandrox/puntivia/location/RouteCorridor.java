package com.sandrox.puntivia.location;

import java.util.Objects;

/**
 * Observes distance to a host-supplied path. Feed one ordered stream on a single thread.
 * The corridor is local geometry, not a provider fence, road assignment or proof of deviation.
 */
public final class RouteCorridor {
    public enum Margin { COORDINATE_ONLY, REPORTED_ACCURACY }
    public enum Side { INSIDE, OUTSIDE }
    public enum Crossing { ENTERED, EXITED }
    public enum Evidence { INSIDE, OUTSIDE, UNRESOLVED, ACCURACY_UNKNOWN, UNTIMED, REPEATED_TIME, OUT_OF_ORDER }

    public static final class Update {
        /** The current observation. A previous side can survive an unresolved observation. */
        public final Evidence evidence;
        public final Double offsetMeters;
        public final Side lastConfirmed;
        public final Long lastConfirmedAtMs;
        /** Null on the first firm observation, after breaks and while the side is unchanged. */
        public final Crossing crossing;
        public final boolean exceededGap;

        private Update(Evidence evidence, Double offset, Side side, Long time, Crossing crossing, boolean gap) {
            this.evidence = evidence;
            offsetMeters = offset;
            lastConfirmed = side;
            lastConfirmedAtMs = time;
            this.crossing = crossing;
            exceededGap = gap;
        }
    }

    private final RoutePath path;
    private final Margin margin;
    private final double enterMeters, exitMeters;
    private final Long maxGapMs;
    private Long latest, confirmedAt;
    private Side side;

    /** Both distances are measured from the path. The optional gap runs from the last firm observation. */
    public RouteCorridor(RoutePath path, double enterMeters, double exitMeters, Margin margin, Long maxGapMs) {
        if (!Double.isFinite(enterMeters) || !Double.isFinite(exitMeters) || enterMeters < 0 ||
                enterMeters > exitMeters || (maxGapMs != null && maxGapMs <= 0))
            throw new LocationProblem("invalidPolicy", "routeCorridor", "Expected 0 <= enter <= exit and an optional positive gap");
        this.path = Objects.requireNonNull(path);
        this.margin = Objects.requireNonNull(margin);
        this.enterMeters = enterMeters;
        this.exitMeters = exitMeters;
        this.maxGapMs = maxGapMs;
    }

    public void reset() {
        latest = confirmedAt = null;
        side = null;
    }

    /** Repeated and stale timestamps never advance the stream or refresh a confirmation. */
    public Update observe(TrackAnalysis.Sample sample) {
        if (sample.coordinate.coordinateSystem != path.coordinateSystem)
            throw new LocationProblem("coordinateSystemMismatch", "routeCorridor", "Use the path coordinate system");
        if (sample.startsSegment) reset();
        Long time = sample.sampledAtMs;
        if (time == null) {
            confirmedAt = null;
            side = null;
            return new Update(Evidence.UNTIMED, null, null, null, null, false);
        }
        if (latest != null && time <= latest)
            return new Update(time.equals(latest) ? Evidence.REPEATED_TIME : Evidence.OUT_OF_ORDER,
                    null, side, confirmedAt, null, false);
        double offset = path.offsetMeters(sample.coordinate);
        latest = time;
        boolean gap = maxGapMs != null && confirmedAt != null && time - confirmedAt > maxGapMs;
        if (gap) {
            confirmedAt = null;
            side = null;
        }
        if (margin == Margin.REPORTED_ACCURACY && sample.accuracyMeters == null)
            return new Update(Evidence.ACCURACY_UNKNOWN, offset, side, confirmedAt, null, gap);
        double allowance = margin == Margin.REPORTED_ACCURACY ? sample.accuracyMeters : 0;
        Side current;
        if (offset + allowance <= enterMeters) current = Side.INSIDE;
        else if (offset - allowance > exitMeters) current = Side.OUTSIDE;
        else return new Update(Evidence.UNRESOLVED, offset, side, confirmedAt, null, gap);

        Crossing crossing = null;
        if (side != null && side != current)
            crossing = current == Side.INSIDE ? Crossing.ENTERED : Crossing.EXITED;
        side = current;
        confirmedAt = time;
        return new Update(current == Side.INSIDE ? Evidence.INSIDE : Evidence.OUTSIDE,
                offset, current, time, crossing, gap);
    }
}

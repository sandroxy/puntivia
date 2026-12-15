package com.sandrox.puntivia.location;

import com.sandrox.puntivia.location.TrackAnalysis.Decision;
import com.sandrox.puntivia.location.TrackAnalysis.Policy;
import com.sandrox.puntivia.location.TrackAnalysis.Sample;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Single-owner, in-memory recording. The host supplies fixes and owns the location subscription. */
public final class TrackRecorder {
    public enum State { RECORDING, PAUSED, FINISHED }
    public static final class Update {
        public final int index;
        public final Decision decision;
        /** A speed break can be reclassified only by its immediate successor. */
        public final Integer isolatedSpikeIndex;
        public final Double edgeSpeedMetersPerSecond;
        Update(int index, Decision decision, Integer spike, Double speed) {
            this.index = index;
            this.decision = decision;
            isolatedSpikeIndex = spike;
            edgeSpeedMetersPerSecond = speed;
        }
    }

    final List<Sample> samples = new ArrayList<>();
    final List<Decision> decisions = new ArrayList<>();
    private final Policy policy;
    private final int capacity;
    private State state = State.RECORDING;
    private Sample previous, beforeJump;
    private Long watermark;
    private long duration;
    private double distance;
    private boolean resumed;

    /** No samples are evicted. At capacity, finish and start a new segment explicitly. */
    public TrackRecorder(Policy policy, int capacity) {
        if (capacity <= 0) throw problem("invalidCapacity");
        this.policy = Objects.requireNonNull(policy);
        this.capacity = capacity;
    }
    private static LocationProblem problem(String code) { return new LocationProblem(code, "track", code); }
    public State state() { return state; }
    public int sampleCount() { return samples.size(); }
    public Long durationMs() { return duration == 0 ? null : duration; }
    public Double distanceMeters() { return duration == 0 ? null : distance; }
    /** Includes stationary intervals. Never infers motion from an accuracy threshold. */
    public Double averageSpeedMetersPerSecond() { return duration == 0 ? null : distance / (duration / 1000.0); }

    public void pause() {
        if (state != State.RECORDING) throw problem("invalidState");
        state = State.PAUSED;
    }
    public void resume() {
        if (state != State.PAUSED) throw problem("invalidState");
        state = State.RECORDING;
        resumed = true;
    }
    public TrackAnalysis finish() {
        state = State.FINISHED;
        return snapshot();
    }
    public TrackAnalysis snapshot() { return new TrackAnalysis(this); }
    public Update append(LocationFix fix) { return append(new Sample(fix, false)); }

    /** Amortized constant work. Failed appends leave the entire stream unchanged. */
    public Update append(Sample input) {
        if (state != State.RECORDING) throw problem("invalidState");
        int index = samples.size();
        if (index >= capacity) throw problem("capacityReached");
        if (index > 0 && input.coordinate.coordinateSystem != samples.get(0).coordinate.coordinateSystem)
            throw problem("coordinateSystemMismatch");
        Sample sample = resumed && !input.startsSegment ?
                new Sample(input.coordinate, input.sampledAtMs, input.accuracyMeters, true) : input;
        Sample anchor = sample.startsSegment ? null : previous;
        Long last = sample.startsSegment ? null : watermark;
        Long time = sample.sampledAtMs;
        boolean spike = beforeJump != null && policy.spike(beforeJump, previous, sample);
        if (spike) anchor = beforeJump;
        Decision next = policy.excluded(sample);
        Double speed = null;
        if (time != null && last != null && time <= last) {
            next = time.equals(last) ? Decision.REPEATED_TIME : Decision.OUT_OF_ORDER;
        } else if (next == null) {
            if (time == null) next = Decision.UNTIMED;
            else if (anchor == null) next = Decision.START;
            else if (policy.gap(anchor, sample)) next = Decision.GAP;
            else if (policy.fast(anchor, sample)) next = Decision.SPEED_BREAK;
            else {
                long delta = time - anchor.sampledAtMs;
                if (delta > Long.MAX_VALUE - duration) throw problem("durationOverflow");
                double edge = anchor.coordinate.distanceTo(sample.coordinate);
                distance += edge;
                duration += delta;
                speed = edge / (delta / 1000.0);
                next = Decision.CONTINUE;
            }
        }
        if (spike) decisions.set(index - 1, Decision.ISOLATED_SPIKE);
        beforeJump = next == Decision.SPEED_BREAK ? anchor : null;
        if (next != Decision.REPEATED_TIME && next != Decision.OUT_OF_ORDER) {
            watermark = time == null ? last : time;
            previous = next == Decision.ACCURACY_UNKNOWN || next == Decision.POOR_ACCURACY || time == null ? null : sample;
        }
        resumed = false;
        samples.add(sample);
        decisions.add(next);
        return new Update(index, next, spike ? index - 1 : null, speed);
    }
}

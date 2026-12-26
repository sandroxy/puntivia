package com.sandrox.puntivia.location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * Display indices for one continuous line, without timestamps or filtering.
 * Keep one instance per segment and use it serially off the UI thread. A cancelled
 * query never publishes a partial result. Completed splits can be reused.
 */
public final class TrackSimplifier {
    private final List<GeoPoint> points;
    private final Range root;
    private final GreatCircleArc.Vector[] vectors;
    private final double[] stations, chords;
    // An interrupted evaluation can resume before a new tolerance is applied.
    private Range scanning;
    private int cursor;
    private double progress, longest;

    public TrackSimplifier(List<GeoPoint> coordinates) {
        points = new ArrayList<>(coordinates);
        for (GeoPoint p : points) {
            if (Objects.requireNonNull(p).coordinateSystem != points.get(0).coordinateSystem)
                throw new LocationProblem("coordinateSystemMismatch", "track", "Use one coordinate system per line");
        }
        root = new Range(0, points.size()-1);
        vectors = new GreatCircleArc.Vector[points.size()];
        stations = new double[points.size()];
        chords = new double[points.size()];
    }

    /** Original indices in order. Zero keeps everything. Interruption throws CancellationException. */
    public List<Integer> indices(double toleranceMeters) {
        return indices(toleranceMeters, true);
    }

    List<Integer> indices(double tolerance, boolean cancellable) {
        if (!Double.isFinite(tolerance) || tolerance < 0)
            throw new LocationProblem("invalidTolerance", "track", "Use a finite nonnegative tolerance");
        List<Integer> result = new ArrayList<>();
        if (cancellable && Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (tolerance == 0 || points.size() < 3) {
            for (int i = 0; i < points.size(); i++) result.add(i);
        } else {
            result.add(0);
            ArrayDeque<Range> ranges = new ArrayDeque<>();
            ranges.push(root);
            while (!ranges.isEmpty()) {
                if (cancellable && Thread.currentThread().isInterrupted()) throw new CancellationException();
                Range range = ranges.pop();
                if (range.error < 0) evaluate(range,cancellable);
                if (range.error > tolerance) {
                    ranges.push(range.right);
                    ranges.push(range.left);
                } else result.add(range.end);
            }
        }
        return Collections.unmodifiableList(result);
    }

    // The largest deviation and the first index attaining it do not depend on the
    // chosen tolerance. Cache only visited splits, never a complete output per slider tick.
    private static final class Range {
        final int start, end;
        double error;
        Range left, right;
        Range(int start, int end) {
            this.start = start;
            this.end = end;
            error = end-start < 2 ? 0 : -1;
        }
        void resolve(int index, double max) {
            if (index >= 0) {
                left = new Range(start,index);
                right = new Range(index,end);
            }
            error = max;
        }
    }

    private GreatCircleArc.Vector vector(int i) {
        if (vectors[i]==null) vectors[i]=GreatCircleArc.Vector.of(points.get(i));
        return vectors[i];
    }

    private void evaluate(Range range, boolean cancellable) {
        GreatCircleArc arc;
        try {
            arc = new GreatCircleArc(points.get(range.start),points.get(range.end));
        } catch (LocationProblem problem) {
            if (!"ambiguousArc".equals(problem.code)) throw problem;
            range.resolve(range.start+(range.end-range.start)/2,Double.POSITIVE_INFINITY);
            return;
        }
        if (scanning!=range) {
            scanning=range;
            cursor=range.start+1;
            progress=longest=0;
        }
        GreatCircleArc.Vector end=vector(range.end);
        for (; cursor<range.end; cursor++) {
            if (cancellable && (cursor&127)==0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
            GeoPoint a=points.get(cursor-1), b=points.get(cursor);
            if (cursor>range.start+1 && a.latitude==b.latitude && a.longitude==b.longitude) {
                // The first equal observation has already competed for the split.
                chords[cursor]=-1;
                continue;
            }
            GreatCircleArc.Vector here=vector(cursor);
            double station=arc.along(here);
            if (Double.isFinite(station)) progress=Math.max(progress,station);
            stations[cursor]=progress;
            chords[cursor]=arc.squaredChord(here,progress,end);
            longest=Math.max(longest,chords[cursor]);
        }
        // Chords only shortlist candidates. Recheck the winner and numerical ties
        // in observation order using the same distance operation as the public contract.
        // Widen by a micrometre of chord length to cover unit-vector rounding.
        double bound=Math.max(0,Math.sqrt(longest)-1e-6/GreatCircleArc.RADIUS);
        double largest=0;
        int split=-1;
        for (int i=range.start+1; i<range.end; i++) {
            if (cancellable && (i&127)==0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (chords[i]<bound*bound) continue;
            double error=points.get(i).distanceTo(arc.point(stations[i]));
            if (error>largest) { split=i; largest=error; }
        }
        range.resolve(split,largest);
        scanning=null;
    }
}

package com.sandrox.puntivia.inspector;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntToLongFunction;

import static com.sandrox.puntivia.inspector.R.string.*;

/** One SDK reading per replay observation and one independent estimate per original, unbroken edge. */
final class InspectorTrackSpeeds {
    enum Mode {
        REPORTED, BETWEEN;
        Mode other() { return this == REPORTED ? BETWEEN : REPORTED; }
        int title() { return this == REPORTED ? pv_track_reported_speed : pv_track_between_speed; }
        int caption() { return this == REPORTED ? pv_track_speed_reported : pv_track_speed_between; }
    }

    static String format(double value) {
        if (value == 0) return "0 m/s";
        if (value < .01) return "<0.01 m/s";
        return String.format(Locale.ROOT,value >= 100000 ? "%.3g m/s" : "%.2f m/s",value);
    }

    static final class Readings {
        final Double[] values;
        final int count, zeros, peak;
        final Double median;
        Double maximum() { return peak < 0 ? null : values[peak]; }

        Readings(Double[] readings) {
            values = readings;
            double[] valid = new double[values.length];
            int n = 0, zeroCount = 0, highest = -1;
            for (int k=0; k<values.length; k++) {
                Double value = values[k];
                if (value == null) continue;
                valid[n++] = value;
                if (value == 0) zeroCount++;
                if (highest < 0 || value > values[highest]) highest = k;
            }
            count = n;
            zeros = zeroCount;
            peak = highest;
            Arrays.sort(valid,0,n);
            median = n == 0 ? null : valid[(n-1)/2] + (valid[n/2]-valid[(n-1)/2])/2;
        }

        /** Keep a real maximum in each occupied column. Missing readings never conceal a measured zero. */
        int[] columns(int width,long duration,IntToLongFunction time) {
            int[] bins = new int[width+1];
            Arrays.fill(bins,-1);
            for (int k=0;k<values.length;k++) {
                int x = (int)Math.round((double)time.applyAsLong(k)/duration*width);
                int old = bins[x];
                if (old >= 0 && (values[k] == null || values[old] != null && values[k] <= values[old])) continue;
                bins[x] = k;
            }
            return bins;
        }
    }

    final Readings reported, between;
    final double meters, seconds, ceiling;
    Double average() { return seconds > 0 ? meters/seconds : null; }
    Readings get(Mode mode) { return mode == Mode.REPORTED ? reported : between; }

    InspectorTrackSpeeds(List<InspectorTrackProfile.Pair> pairs,List<InspectorTrack.Stop> stops,
                         InspectorTrackReports reports,InspectorTrackIntervals intervals) {
        Double[] raw = new Double[stops.size()], estimates = new Double[pairs.size()];
        for (int i=0;i<stops.size();i++) raw[i] = reports.at(stops.get(i).report).speedMetersPerSecond;
        double distance = 0, duration = 0;
        // Replay may run on receipt time. Only the two saved sample clocks may time this edge.
        for (int k=0;k<pairs.size();k++) {
            Long ms = intervals.sampled.values[k];
            if (ms == null || ms <= 0) continue;
            double elapsed = ms/1000.0;
            double length = pairs.get(k).meters;
            estimates[k] = length/elapsed;
            distance += length;
            duration += elapsed;
        }
        reported = new Readings(raw);
        between = new Readings(estimates);
        ceiling = Math.max(reported.peak < 0 ? 0 : reported.maximum(),between.peak < 0 ? 0 : between.maximum());
        meters = distance;
        seconds = duration;
    }
}

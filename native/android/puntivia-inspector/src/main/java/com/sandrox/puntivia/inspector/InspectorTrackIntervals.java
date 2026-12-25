package com.sandrox.puntivia.inspector;

import java.util.Arrays;
import java.util.List;
import static com.sandrox.puntivia.inspector.InspectorTrackProfile.Pair;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Both clocks use the same original pair indices. Replay progress only controls horizontal placement. */
final class InspectorTrackIntervals {
    enum Clock {
        SAMPLED, RECEIVED;
        Clock other() { return this == SAMPLED ? RECEIVED : SAMPLED; }
        int caption() { return this == SAMPLED ? pv_track_sample_clock : pv_track_receipt_clock; }
        int title() { return this == SAMPLED ? pv_track_sample_delta : pv_track_receipt_delta; }
    }

    static final class Readings {
        final Long[] values;
        final int count, reversed, longest;
        final Long medianMs;
        Long maximum() { return longest < 0 ? null : values[longest]; }

        Readings(Long[] readings) {
            values = readings;
            long[] valid = new long[values.length];
            int n = 0, backwards = 0, peak = -1;
            for (int k=0; k<values.length; k++) {
                Long value = values[k];
                if (value == null) continue;
                if (value < 0) { backwards++; continue; }
                valid[n++] = value;
                if (peak < 0 || value > values[peak]) peak = k;
            }
            count = n;
            reversed = backwards;
            longest = peak;
            Arrays.sort(valid,0,n);
            // Keep the same millisecond precision as the report sheet, rounding ties up.
            medianMs = n == 0 ? null : valid[n/2] - (valid[n/2]-valid[(n-1)/2])/2;
        }

        /** A valid reading outranks a reversal, which in turn outranks an absent clock. */
        int[] columns(List<Pair> pairs,int width,long duration) {
            int[] bins = new int[width+1];
            Arrays.fill(bins,-1);
            for (int k=0; k<pairs.size(); k++) {
                int x = (int)Math.round((double)pairs.get(k).progressMs/duration*width);
                int old = bins[x];
                if (old >= 0 && (values[k] == null || (values[old] != null
                        && (values[k] < 0 || values[k] <= values[old])))) continue;
                bins[x] = k;
            }
            return bins;
        }
    }

    final Readings sampled, received;
    final long ceilingMs;
    Readings get(Clock clock) { return clock == Clock.SAMPLED ? sampled : received; }

    InspectorTrackIntervals(List<Pair> pairs,List<InspectorTrack.Stop> stops,InspectorTrackReports reports) {
        Long[] samples = new Long[pairs.size()], receipts = new Long[pairs.size()];
        for (int k=0; k<pairs.size(); k++) {
            int end = pairs.get(k).end;
            InspectorTrackReports.Interval value = new InspectorTrackReports.Interval(
                    reports.at(stops.get(end-1).report),reports.at(stops.get(end).report));
            samples[k] = value.sampled;
            receipts[k] = value.received;
        }
        sampled = new Readings(samples);
        received = new Readings(receipts);
        Long a = sampled.maximum(), b = received.maximum();
        ceilingMs = Math.max(1,Math.max(a == null ? 0 : a,b == null ? 0 : b));
    }
}

package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.TrackAnalysis;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Read-only comparison. Indices and the horizontal clock always belong to replay. */
final class InspectorTrackProcessing {
    enum Layer { ORIGINAL, OVERLAY, RESULT }
    enum Rule {
        GAP("trackGapLimit",pv_track_limit_gap,"s",pv_track_invalid_gap),
        ACCURACY("trackAccuracyLimit",pv_track_limit_accuracy,"m",pv_track_invalid_accuracy),
        SPEED("trackSpeedLimit",pv_track_limit_speed,"m/s",pv_track_invalid_speed);

        final String id, unit;
        final int title, error;
        Rule(String id,int title,String unit,int error) {
            this.id=id; this.title=title; this.unit=unit; this.error=error;
        }
        boolean accepts(String text) {
            String value = text.trim();
            if (value.isEmpty()) return true;
            if (!value.matches("[0-9]+(\\.[0-9]*)?|\\.[0-9]+")) return false;
            if (this == GAP) return milliseconds(value)!=null;
            double number = Double.parseDouble(value);
            return Double.isFinite(number) && (number>0 || (this == ACCURACY && value.matches("[0.]+")));
        }

        static Long milliseconds(String value) {
            if (value.isEmpty()) return null;
            String[] parts = value.split("\\.",-1);
            String digits = parts.length==1 ? "" : parts[1];
            if (digits.length()>3) return null;
            try {
                long ms = Long.parseLong(parts[0]+digits+"000".substring(digits.length()));
                return ms>0 ? ms : null;
            } catch (NumberFormatException overflow) { return null; }
        }
    }

    static final class Rules {
        final String gap, accuracy, speed;
        Rules(String gap,String accuracy,String speed) {
            this.gap=gap.trim(); this.accuracy=accuracy.trim(); this.speed=speed.trim();
        }
        String text(Rule rule) { return rule==Rule.GAP ? gap : rule==Rule.SPEED ? speed : accuracy; }
        int count() { return (gap.isEmpty()?0:1)+(accuracy.isEmpty()?0:1)+(speed.isEmpty()?0:1); }
        boolean usesClock() { return !gap.isEmpty() || !speed.isEmpty(); }
        TrackAnalysis.Policy policy() {
            for (Rule rule : Rule.values()) if (!rule.accepts(text(rule))) throw invalidPolicy();
            return new TrackAnalysis.Policy(Rule.milliseconds(gap),accuracy.isEmpty()?null:Double.valueOf(accuracy),
                    speed.isEmpty()?null:Double.valueOf(speed));
        }
    }

    enum Effect {
        KEPT(pv_track_kept), GAP(pv_track_gap_cut), SPEED_BREAK(pv_track_speed_cut),
        ACCURACY_UNKNOWN(pv_track_accuracy_unknown), POOR_ACCURACY(pv_track_accuracy_cut), SPIKE(pv_track_spike);
        final int title;
        Effect(int title) { this.title=title; }
        boolean removed() { return this==SPIKE || this==ACCURACY_UNKNOWN || this==POOR_ACCURACY; }
        boolean cut() { return this==GAP || this==SPEED_BREAK; }
    }

    final InspectorTrack track;
    final Rules rules;
    final Effect[] effects;
    final List<Integer> changes;
    final int retained, sections, singles, timedEdges;
    final Double meters;
    final Long durationMs;
    final int[] from;
    final Double[] before, after;
    final double ceiling;

    private static LocationProblem invalidPolicy() {
        return new LocationProblem("invalidPolicy","track","Check the limits and sample clocks");
    }
    InspectorTrackProcessing(InspectorTrack track) { this(track,new Rules("","","")); }
    InspectorTrackProcessing(InspectorTrack track,Rules rules) {
        if (track.playback==null || track.playback.durationMs<=0 || track.distanceMeters==null)
            throw new LocationProblem("invalidSample","track","A comparison needs a playable interval");
        this.track = track;
        this.rules = rules;
        TrackAnalysis.Policy policy = rules.policy();
        int n = track.measured, timed = 0;
        List<TrackAnalysis.Sample> samples = new ArrayList<>(n);
        List<InspectorTrack.Stop> stops = track.stops;
        // Missing clocks and same-instant observations delimit timed tests. Keep these
        // observations at their own indices instead of timing them by receipt.
        for (int i=0; i<n; i++) {
            InspectorTrack.Stop p = stops.get(i);
            Long time = track.reports.at(p.report).sampled;
            boolean checked = i>0 && stops.get(i-1).section==p.section && interval(track,i-1,i)!=null;
            if (checked) timed++;
            samples.add(new TrackAnalysis.Sample(p.coordinate,time,p.accuracy,!checked));
        }
        if (rules.usesClock() && timed==0) throw invalidPolicy();
        timedEdges = timed;
        TrackAnalysis analysis = new TrackAnalysis(samples,policy);
        effects = new Effect[n];
        for (int i=0;i<n;i++) {
            switch (analysis.decisions.get(i)) {
                case GAP: effects[i]=Effect.GAP; break;
                case SPEED_BREAK: effects[i]=Effect.SPEED_BREAK; break;
                case ACCURACY_UNKNOWN: effects[i]=Effect.ACCURACY_UNKNOWN; break;
                case POOR_ACCURACY: effects[i]=Effect.POOR_ACCURACY; break;
                case ISOLATED_SPIKE: effects[i]=Effect.SPIKE; break;
                case START: case CONTINUE: case UNTIMED: effects[i]=Effect.KEPT; break;
                default: throw new LocationProblem("invalidSample","track","Unexpected replay time order");
            }
        }
        List<Integer> edits = new ArrayList<>();
        from = new int[n];
        Arrays.fill(from,-1);
        before = new Double[n]; after = new Double[n];
        for (InspectorTrackProfile.Pair p : track.profile.all.pairs) before[p.end]=p.meters;
        int points=0,runs=0,alone=0;
        long elapsed=0;
        double distance=0, maximum=track.profile.all.maximum();
        for (int i=0;i<n;i++) {
            Effect effect = effects[i];
            if (effect!=Effect.KEPT) edits.add(i);
            if (effect.removed()) continue;
            points++;
            // Only a confirmed isolated excursion permits a replacement edge.
            int a = i>0 && effects[i-1]==Effect.SPIKE ? i-2 : i-1;
            if (a<0 || effect.cut() || effects[a].removed() || stops.get(a).section!=stops.get(i).section) {
                alone++;
                continue;
            }
            if (from[a]<0) { runs++; alone--; }
            from[i]=a;
            double d = a==i-1 ? before[i] : stops.get(a).coordinate.distanceTo(stops.get(i).coordinate);
            after[i]=d;
            maximum=Math.max(maximum,d);
            distance+=d;
            elapsed+=stops.get(i).progressMs-stops.get(a).progressMs;
        }
        retained=points; sections=runs; singles=alone;
        changes=Collections.unmodifiableList(edits);
        meters=runs>0 ? distance : null;
        durationMs=runs>0 ? elapsed : null;
        ceiling=maximum;
    }

    static Long interval(InspectorTrack track,int a,int b) {
        Long start=track.reports.at(track.stops.get(a).report).sampled;
        Long end=track.reports.at(track.stops.get(b).report).sampled;
        return start!=null && end!=null && end>start ? end-start : null;
    }
    boolean unchecked(int i) {
        return rules.usesClock() && before[i]!=null && interval(track,i-1,i)==null;
    }
    // Include unused callbacks between the fixes that support this decision.
    InspectorTrackReports.Span scope(int i) {
        int start;
        if (from[i]>=0) start=from[i];
        else if (before[i]!=null && (!effects[i].removed() || effects[i]==Effect.SPIKE || unchecked(i))) start=i-1;
        else start=i;
        int end=effects[i]==Effect.SPIKE ? i+1 : i;
        return new InspectorTrackReports.Span(track.stops.get(start).report,track.stops.get(end).report);
    }

    int nextChange(int point) {
        if (changes.isEmpty()) return -1;
        int at=Collections.binarySearch(changes,point);
        int next=at<0 ? -1-at : at+1;
        return changes.get(next%changes.size());
    }
    int nearest(double fraction) {
        long time=Math.round(track.playback.durationMs*Math.min(1,Math.max(0,fraction)));
        int i=track.lastStop(time);
        if (i+1<track.measured && time-track.stops.get(i).progressMs>track.stops.get(i+1).progressMs-time) return i+1;
        return i;
    }
}

package com.sandrox.puntivia.inspector;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import static com.sandrox.puntivia.inspector.InspectorTrackProcessing.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A recipe and a small record of its observed effect. No geometry or processed track is archived. */
final class InspectorTrial {
    enum Base { RULES, RAW, PROCESSED }
    enum Decision {
        KEPT(pv_track_kept), GAP(pv_track_gap_cut), SPEED_BREAK(pv_track_speed_cut),
        ACCURACY_UNKNOWN(pv_track_accuracy_unknown), POOR_ACCURACY(pv_track_accuracy_cut),
        SPIKE(pv_track_spike), JOIN(pv_trial_joined), UNCHECKED(pv_trial_unchecked), OUTSIDE(pv_track_line_outside),
        ISOLATED(pv_track_line_isolated), VERTEX(pv_track_line_kept), OMITTED(pv_track_line_skipped);
        final int title;
        Decision(int title) { this.title=title; }
    }

    final Base base;
    final Rules rules;
    final double tolerance;
    final int report;
    final String identity;
    final Decision decision;
    final int original, baseline, result, skipped;
    // Receipt references within just the selected edge. For rules these describe the two
    // neighbours in the same original segment; bits are indexed by their position in samples.
    final int[] samples;
    final int retained, links;

    private InspectorTrial(Base base,Rules rules,double tolerance,int report,String identity,Decision decision,
                           int original,int baseline,int result,int skipped,int[] samples,int retained,int links) {
        this.base=base;
        this.rules=rules;
        this.tolerance=tolerance;
        this.report=report;
        this.identity=identity;
        this.decision=decision;
        this.original=original;
        this.baseline=baseline;
        this.result=result;
        this.skipped=skipped;
        this.samples=samples;
        this.retained=retained;
        this.links=links;
    }

    static InspectorReviewMark mark(InspectorTrackProcessing data,InspectorTrackLine line,int i) {
        if(line==null && data.rules.count()==0) return null;
        InspectorTrack track=data.track;
        List<InspectorTrack.Stop> stops=track.stops;
        int selected=stops.get(i).report;
        InspectorTrackReports.Span span;
        Decision decision;
        int count,after,skipped=0,retained=0,links=0;
        ArrayList<Integer> refs=new ArrayList<>();
        Base base;
        if(line==null) {
            base=Base.RULES;
            span=data.scope(i);
            decision=data.from[i]>=0 && data.from[i]<i-1 ? Decision.JOIN :
                    data.effects[i]==Effect.KEPT && data.unchecked(i) ? Decision.UNCHECKED :
                            Decision.valueOf(data.effects[i].name());
            count=track.measured;
            after=data.retained;
            int first=decision==Decision.JOIN ? data.from[i] : Math.max(0,i-1);
            int last=decision==Decision.JOIN ? i : Math.min(stops.size()-1,i+1);
            int previous=-1;
            for(int j=first;j<=last;j++) {
                if(stops.get(j).section!=stops.get(i).section) continue;
                if(!data.effects[j].removed()) {
                    retained|=1<<refs.size();
                    if(previous>=0 && data.from[j]==previous) links|=1<<refs.size();
                    previous=j;
                }
                refs.add(stops.get(j).report);
            }
        } else {
            base=line.source.processed ? Base.PROCESSED : Base.RAW;
            count=line.source.count;
            after=line.count;
            InspectorTrackLine.Span edge=line.spans[i];
            decision=line.source.rank[i]<0 ? Decision.OUTSIDE : !line.kept[i] ? Decision.OMITTED :
                    edge==null ? Decision.ISOLATED : Decision.VERTEX;
            int a=edge==null ? i : edge.start,b=edge==null ? i : edge.end;
            span=new InspectorTrackReports.Span(stops.get(a).report,stops.get(b).report);
            if(edge!=null) skipped=edge.skipped;
            // Keep bounded local references, always including both ends and the selected fix.
            int stride=1+skipped/96;
            for(int j=a;j<=b;j++) {
                if(j==a || j==i || j==b || (line.source.rank[j]>=0 &&
                        (line.source.rank[j]-line.source.rank[a])%stride==0)) refs.add(stops.get(j).report);
            }
        }
        int[] points=new int[refs.size()];
        for(int j=0;j<points.length;j++) points[j]=refs.get(j);
        InspectorTrial trial=new InspectorTrial(base,base==Base.RAW ? new Rules("","","") : data.rules,
                line==null ? 0 : line.tolerance,selected,track.reports.at(selected).id,decision,track.measured,
                count,after,skipped,points,retained,links);
        return InspectorReviewMark.trial(track,span,trial);
    }

    String caption(InspectorViews u,int point) {
        StringBuilder description=new StringBuilder(u.s(pv_review_point)).append(" ").append(point+1);
        if(base!=InspectorTrial.Base.RULES)
            description.append("  ·  ").append(u.s(base==InspectorTrial.Base.RAW ? pv_track_line_raw : pv_track_line_result))
                    .append("  ·  ").append(InspectorLineTolerance.decimal(tolerance)).append(" m");
        for(InspectorTrackProcessing.Rule rule:InspectorTrackProcessing.Rule.values()) {
            String value=rules.text(rule);
            if(!value.isEmpty()) description.append("  ·  ").append(u.s(rule.title)).append(" ").append(value).append(" ").append(rule.unit);
        }
        return description.toString();
    }

    String key() {
        return base+":"+report+":"+Rule.milliseconds(rules.gap)+":"+number(rules.accuracy)+":"+
                number(rules.speed)+":"+Double.toString(tolerance);
    }

    private static String number(String value) { return value.isEmpty() ? "" : Double.valueOf(value).toString(); }

    boolean valid(InspectorTrack track,int first,int last) {
        if(report<first || report>last || !identity.equals(track.reports.at(report).id) ||
                original!=track.measured || samples.length==0 || samples.length>99) return false;
        int previous=-1,section=-1;
        for(int n:samples) {
            if(n<=previous || n>track.reports.all.last || n<1) return false;
            int stop=track.reports.stop(n);
            if(stop<0 || (previous>=0 && track.stops.get(stop).section!=section)) return false;
            section=track.stops.get(stop).section;
            previous=n;
        }
        return Arrays.binarySearch(samples,report)>=0 && (base==Base.RULES ? samples.length<=3 :
                samples[0]==first && previous==last);
    }

    static final class Calculation {
        final InspectorTrackProcessing data;
        final InspectorTrackLine line;
        final InspectorReviewMark current;
        Calculation(InspectorTrackProcessing data,InspectorTrackLine line,int index) {
            this.data=data;
            this.line=line;
            current=mark(data,line,index);
        }
    }

    /** Only called on an explicit request, off the UI thread. */
    Calculation calculate(InspectorTrack track) {
        InspectorTrackProcessing data=new InspectorTrackProcessing(track,rules);
        InspectorTrackLine line=null;
        if(base!=Base.RULES) {
            InspectorTrackLine.Source source=new InspectorTrackLine.Source(data,base==Base.PROCESSED);
            if(source.sections==0) throw new IllegalStateException("No continuous segment in the selected baseline");
            line=new InspectorTrackLine.Engine(source,track).render(tolerance);
        }
        return new Calculation(data,line,track.reports.stop(report));
    }

    boolean sameResult(InspectorTrial other) {
        return decision==other.decision && original==other.original && baseline==other.baseline &&
                result==other.result && skipped==other.skipped && retained==other.retained &&
                links==other.links && Arrays.equals(samples,other.samples);
    }

    String encode() {
        try {
            JSONArray refs=new JSONArray();
            for(int n:samples) refs.put(n);
            return new JSONObject().put("base",base).put("gap",rules.gap).put("accuracy",rules.accuracy)
                    .put("speed",rules.speed).put("tolerance",tolerance).put("report",report).put("identity",identity)
                    .put("decision",decision).put("original",original).put("baseline",baseline).put("result",result)
                    .put("skipped",skipped).put("samples",refs).put("retained",retained).put("links",links).toString();
        } catch(JSONException e) { throw new IllegalArgumentException(e); }
    }

    static InspectorTrial decode(String json) throws IOException {
        try {
            JSONObject obj=new JSONObject(json);
            JSONArray refs=obj.getJSONArray("samples");
            if(refs.length()==0 || refs.length()>99) throw new IOException("Invalid trial sample count");
            int[] samples=new int[refs.length()];
            for(int i=0;i<samples.length;i++) samples[i]=refs.getInt(i);
            Rules rules=new Rules(obj.getString("gap"),obj.getString("accuracy"),obj.getString("speed"));
            rules.policy();
            InspectorTrial trial=new InspectorTrial(Base.valueOf(obj.getString("base")),rules,obj.getDouble("tolerance"),
                    obj.getInt("report"),obj.getString("identity"),Decision.valueOf(obj.getString("decision")),
                    obj.getInt("original"),obj.getInt("baseline"),obj.getInt("result"),obj.getInt("skipped"),
                    samples,obj.getInt("retained"),obj.getInt("links"));
            if(trial.tolerance<0 || !Double.isFinite(trial.tolerance) || (trial.base==Base.RAW)!=(rules.count()==0))
                throw new IOException("Invalid trial conditions");
            return trial;
        } catch(JSONException | IllegalArgumentException e) { throw new IOException("Invalid trial",e); }
    }
}

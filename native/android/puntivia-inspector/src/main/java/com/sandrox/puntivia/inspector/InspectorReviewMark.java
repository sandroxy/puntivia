package com.sandrox.puntivia.inspector;

import java.util.UUID;

import static com.sandrox.puntivia.inspector.InspectorTrackProfile.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Receipt identity and ordinal must both agree, even across stops that share a playback time. */
final class InspectorReviewMark {
    enum Reading {
        PERIOD(pv_review_interval), REPLAY(pv_track_replay), SPACING(pv_track_pair), CHANGED(pv_track_pair), SAME(pv_track_pair),
        ACCURACY(pv_track_accuracy_info), SAMPLED(pv_track_sample_delta), RECEIVED(pv_track_receipt_delta),
        REPORTED(pv_track_reported_speed), BETWEEN(pv_track_between_speed), SOURCES(pv_track_sources),
        ISOLATED(pv_track_sources), RULES(pv_track_rule_view), LINE(pv_track_line);
        final int title;
        Reading(int title) { this.title=title; }

        String caption(InspectorViews u) {
            String metric=u.s(title);
            switch(this) {
                case CHANGED: return metric+" · "+u.s(pv_track_changed);
                case SAME: return metric+" · "+u.s(pv_track_unchanged);
                case ISOLATED: return metric+" · "+u.s(pv_track_source_only);
                default: return metric;
            }
        }
    }

    static final class Target {
        final String id;
        final boolean recording;
        Target(String id,boolean recording) { this.id=id; this.recording=recording; }
    }

    final String id, startID, endID, name;
    final int first,last;
    final Reading reading;
    // Only an interpolated frame has a clock. Its computed coordinates never become a receipt.
    final long frame;
    final InspectorPeriodKey period;
    final InspectorTrial trial;

    InspectorReviewMark(String id,Reading reading,int first,int last,String startID,String endID,long frame,String name) {
        this(id,reading,first,last,startID,endID,frame,name,null);
    }

    InspectorReviewMark(String id,Reading reading,int first,int last,String startID,String endID,long frame,String name,
                        InspectorPeriodKey period) {
        this(id,reading,first,last,startID,endID,frame,name,period,null);
    }

    InspectorReviewMark(String id,Reading reading,int first,int last,String startID,String endID,long frame,String name,
                        InspectorPeriodKey period,InspectorTrial trial) {
        this.trial=trial;
        this.period=period;
        this.id=id;
        this.reading=reading;
        this.first=first;
        this.last=last;
        this.startID=startID;
        this.endID=endID;
        this.frame=frame;
        this.name=name;
    }

    // Order the directory by the full receipt sequence. A period starts just before its
    // first receipt, even when the period itself has no receipts.
    long receiptOffset() { return (period==null ? 0L : period.first)+Math.max(0L,(long)first-1); }

    String readingKey() { return reading.name()+(trial==null ? "" : "@"+trial.key())+(period==null ? "" : "/"+period.key()); }

    static InspectorReviewMark trial(InspectorTrack track,InspectorTrackReports.Span span,InspectorTrial trial) {
        return new InspectorReviewMark(UUID.randomUUID().toString(),trial.base==InspectorTrial.Base.RULES ? Reading.RULES : Reading.LINE,
                span.first,span.last,track.reports.at(span.first).id,track.reports.at(span.last).id,-1,"",
                track.recording==null ? null : track.recording.period,trial);
    }

    static InspectorReviewMark interval(InspectorBackgroundSnapshot data,int index) {
        if(!data.complete || !data.ordered || index<0 || index>=data.periods.size()) return null;
        InspectorPeriodKey key=InspectorPeriodKey.of(data.periods.get(index));
        if(key==null) return null;
        boolean empty=key.first==key.limit;
        return new InspectorReviewMark(UUID.randomUUID().toString(),Reading.PERIOD,0,0,
                empty ? "" : data.rows.get(key.first).id,empty ? "" : data.rows.get(key.limit-1).id,-1,"",key);
    }

    String evidence(InspectorViews u,InspectorTrackReports reports) {
        if(first==last) return u.s(pv_review_report)+" #"+first;
        String text=u.s(pv_review_reports)+" #"+first+" → #"+last;
        if(last-first>1) {
            InspectorTrackReports.Counts counts=reports.counts(new InspectorTrackReports.Span(first+1,last-1));
            java.util.ArrayList<String> between=new java.util.ArrayList<>(3);
            if(counts.accepted>0) between.add(u.s(pv_review_used,counts.accepted));
            if(counts.discarded>0) between.add(u.s(pv_review_skipped,counts.discarded));
            if(counts.failed>0) between.add(u.s(pv_review_failed,counts.failed));
            text+="  ·  "+u.s(pv_review_span,android.text.TextUtils.join(" · ",between));
        }
        return text;
    }

    boolean matches(InspectorReviewMark other) {
        if(trial!=null || other!=null && other.trial!=null)
            return trial!=null && other!=null && other.trial!=null && readingKey().equals(other.readingKey())
                    && trial.identity.equals(other.trial.identity);
        return other!=null && java.util.Objects.equals(period,other.period) && reading==other.reading && first==other.first && last==other.last && frame==other.frame &&
                startID.equals(other.startID) && endID.equals(other.endID);
    }

    private static InspectorReviewMark anchor(InspectorTrack track,Reading reading,int from,int to,long frame) {
        int a=track.stops.get(from).report,b=track.stops.get(to).report;
        return new InspectorReviewMark(UUID.randomUUID().toString(),reading,a,b,track.reports.at(a).id,
                track.reports.at(b).id,frame,"",track.recording==null ? null : track.recording.period);
    }

    static InspectorReviewMark replay(InspectorTrack track,int index,long frame) {
        int to=frame<0 ? index : index+1;
        if(index<0 || to>=track.stops.size()) return null;
        if(frame>=0) {
            InspectorTrack.Stop a=track.stops.get(index),b=track.stops.get(to);
            if(a.section!=b.section || frame<=a.progressMs || frame>=b.progressMs) return null;
        }
        return anchor(track,Reading.REPLAY,index,to,frame);
    }

    static InspectorReviewMark analysis(Focus focus) {
        Reading reading;
        switch(focus.metric) {
            case SPACING:
                reading=focus.filter()==Filter.ALL ? Reading.SPACING :
                        focus.filter()==Filter.SAME ? Reading.SAME : Reading.CHANGED;
                break;
            case ACCURACY: reading=Reading.ACCURACY; break;
            case INTERVALS:
                reading=focus.clock==InspectorTrackIntervals.Clock.SAMPLED ? Reading.SAMPLED : Reading.RECEIVED;
                break;
            case SPEED:
                reading=focus.speed==InspectorTrackSpeeds.Mode.REPORTED ? Reading.REPORTED : Reading.BETWEEN;
                break;
            case SOURCES: reading=focus.isolated ? Reading.ISOLATED : Reading.SOURCES; break;
            default: throw new AssertionError(focus.metric);
        }
        if(focus.singlePoint()) return anchor(focus.track,reading,focus.point(),focus.point(),-1);
        Pair pair=focus.displayedPair();
        return pair==null ? null : anchor(focus.track,reading,pair.end-1,pair.end,-1);
    }

    static final class Position {
        final int point;
        final long frame;
        final Focus focus;
        final InspectorTrial.Calculation calculation;
        Position(int point,long frame,Focus focus) { this(point,frame,focus,null); }
        Position(int point,long frame,Focus focus,InspectorTrial.Calculation calculation) {
            this.point=point; this.frame=frame; this.focus=focus; this.calculation=calculation;
        }
    }

    /** Rebase by receipt offset. An estimated frame additionally requires the original clock and times. */
    Position inRecording(InspectorTrack local,InspectorTrack full) {
        if(trial!=null || period==null || local.recording==null || full.recording==null || full.recording.period!=null ||
                !local.recording.id.equals(full.recording.id) || period.limit>full.reports.all.last) return null;
        Position source=resolve(local);
        if(source==null) return null;
        int a=period.first+first,b=period.first+last;
        long progress=-1;
        if(frame>=0) {
            int i=full.reports.stop(a),j=full.reports.stop(b);
            if(local.receiptTimeline!=full.receiptTimeline || i<0 || j!=i+1 ||
                    full.stops.get(i).timeMs!=local.stops.get(source.point).timeMs ||
                    full.stops.get(j).timeMs!=local.stops.get(source.point+1).timeMs) return null;
            progress=full.stops.get(i).progressMs+(frame-local.stops.get(source.point).progressMs);
        }
        return new InspectorReviewMark(id,reading,a,b,startID,endID,progress,name).resolve(full);
    }

    /** A nearby edge or a new maximum cannot stand in for the original reading. */
    Position resolve(InspectorTrack track) {
        if(!java.util.Objects.equals(period,track.recording==null ? null : track.recording.period)) return null;
        if(first<1 || last<first || last>track.reports.all.last || !startID.equals(track.reports.at(first).id)
                || !endID.equals(track.reports.at(last).id)) return null;
        int a=track.reports.stop(first),b=track.reports.stop(last);
        if(a<0 || b<0) return null;
        if(trial!=null) return trial.valid(track,first,last) ? new Position(track.reports.stop(trial.report),-1,null) : null;
        if(reading==Reading.REPLAY)
            return matches(replay(track,a,frame)) ? new Position(a,frame,null) : null;
        Focus focus=new Focus(track);
        focus.compare(reading==Reading.CHANGED ? Filter.CHANGED : reading==Reading.SAME ? Filter.SAME : Filter.ALL,b);
        switch(reading) {
            case SPACING: case CHANGED: case SAME: break;
            case ACCURACY: focus.metric=Metric.ACCURACY; break;
            case SAMPLED: case RECEIVED:
                focus.metric=Metric.INTERVALS;
                focus.clock=reading==Reading.RECEIVED ? InspectorTrackIntervals.Clock.RECEIVED : InspectorTrackIntervals.Clock.SAMPLED;
                break;
            case REPORTED: case BETWEEN:
                focus.metric=Metric.SPEED;
                focus.speed=reading==Reading.REPORTED ? InspectorTrackSpeeds.Mode.REPORTED : InspectorTrackSpeeds.Mode.BETWEEN;
                break;
            case SOURCES: case ISOLATED:
                focus.metric=Metric.SOURCES;
                focus.isolated=reading==Reading.ISOLATED;
                break;
            default: return null;
        }
        if(focus.singlePoint()) focus.select(b);
        return matches(analysis(focus)) ? new Position(b,-1,focus) : null;
    }
}

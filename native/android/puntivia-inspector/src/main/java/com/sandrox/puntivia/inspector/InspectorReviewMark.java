package com.sandrox.puntivia.inspector;

import java.util.UUID;

import static com.sandrox.puntivia.inspector.InspectorTrackProfile.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Receipt identity and ordinal must both agree, even across stops that share a playback time. */
final class InspectorReviewMark {
    enum Reading {
        REPLAY(pv_track_replay), SPACING(pv_track_pair), CHANGED(pv_track_pair), SAME(pv_track_pair),
        ACCURACY(pv_track_accuracy_info), SAMPLED(pv_track_sample_delta), RECEIVED(pv_track_receipt_delta),
        REPORTED(pv_track_reported_speed), BETWEEN(pv_track_between_speed), SOURCES(pv_track_sources),
        ISOLATED(pv_track_sources);
        final int title;
        Reading(int title) { this.title=title; }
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

    InspectorReviewMark(String id,Reading reading,int first,int last,String startID,String endID,long frame,String name) {
        this.id=id;
        this.reading=reading;
        this.first=first;
        this.last=last;
        this.startID=startID;
        this.endID=endID;
        this.frame=frame;
        this.name=name;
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
        return other!=null && reading==other.reading && first==other.first && last==other.last && frame==other.frame &&
                startID.equals(other.startID) && endID.equals(other.endID);
    }

    private static InspectorReviewMark anchor(InspectorTrack track,Reading reading,int from,int to,long frame) {
        int a=track.stops.get(from).report,b=track.stops.get(to).report;
        return new InspectorReviewMark(UUID.randomUUID().toString(),reading,a,b,track.reports.at(a).id,
                track.reports.at(b).id,frame,"");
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
        Position(int point,long frame,Focus focus) { this.point=point; this.frame=frame; this.focus=focus; }
    }

    /** A nearby edge or a new maximum cannot stand in for the original reading. */
    Position resolve(InspectorTrack track) {
        if(first<1 || last<first || last>track.reports.all.last || !startID.equals(track.reports.at(first).id)
                || !endID.equals(track.reports.at(last).id)) return null;
        int a=track.reports.stop(first),b=track.reports.stop(last);
        if(a<0 || b<0) return null;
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

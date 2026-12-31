package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

/** A bounded hint for the home row. Only the mark and its archive may resolve a destination. */
final class InspectorPinFocus {
    final InspectorReviewMark mark;
    final String preview;

    InspectorPinFocus(InspectorReviewMark mark,String preview) {
        this.mark=mark;
        this.preview=preview;
    }

    // Keep a single value in native units. Labels are resolved in the current language.
    static InspectorPinFocus from(InspectorReviewMark mark,InspectorReviewMark.Position position) {
        Object value=null;
        if(position!=null) {
            InspectorTrackProfile.Focus focus=position.focus;
            if(focus==null) value=position.point+1;
            else switch(focus.metric) {
                case SPACING: value=focus.pair().meters; break;
                case ACCURACY: value=focus.track.stops.get(focus.point()).accuracy; break;
                case INTERVALS: value=focus.track.profile.intervals.get(focus.clock).values[focus.intervalIndex()]; break;
                case SPEED: value=focus.track.profile.speeds.get(focus.speed).values[focus.selection()]; break;
                case SOURCES: value=focus.source().label.name(); break;
            }
        }
        return new InspectorPinFocus(mark,value==null ? "" : value.toString());
    }

    String title(InspectorViews u) {
        if(!mark.name.isEmpty()) return mark.name;
        if(mark.reading==InspectorReviewMark.Reading.PERIOD) return phase(u);
        return mark.reading.caption(u);
    }

    private String phase(InspectorViews u) {
        return u.s(mark.period.background ? pv_review_phase_back : pv_review_phase_front);
    }

    String context(InspectorViews u) {
        String metric=mark.name.isEmpty() || mark.reading==InspectorReviewMark.Reading.PERIOD ?
                null : mark.reading.caption(u);
        if(mark.period==null || (mark.reading==InspectorReviewMark.Reading.PERIOD && mark.name.isEmpty())) return metric;
        return metric==null ? phase(u) : phase(u)+" · "+metric;
    }

    String detail(InspectorViews u) {
        String context=context(u);
        return context==null ? value(u) : context+" · "+value(u);
    }

    private static String group(String value) { return value.replace(' ','\u00a0'); }

    String value(InspectorViews u) {
        if(mark.trial!=null) {
            InspectorTrial t=mark.trial;
            return t.base==InspectorTrial.Base.RULES ? u.s(t.decision.title)+" · "+group(t.original+" → "+t.result) :
                    group(InspectorTrackAnalysis.distance(t.tolerance))+" · "+group(u.s(pv_pin_vertices,t.result));
        }
        if(mark.reading==InspectorReviewMark.Reading.PERIOD) {
            int count=mark.period.limit-mark.period.first;
            String clock=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(new java.util.Date(mark.period.start));
            return clock+" · "+group(u.s(count==1 ? pv_archive_one_count : pv_archive_count,count));
        }
        if(preview.isEmpty()) return u.s(mark.reading==InspectorReviewMark.Reading.BETWEEN ?
                pv_track_speed_missing : pv_track_report_missing);
        try {
            switch(mark.reading) {
                case REPLAY: return mark.frame<0 ? u.s(pv_review_point)+" "+preview :
                        u.s(pv_review_frame)+" · "+group(InspectorReportSheet.interval(mark.frame));
                case ACCURACY: return "±"+group(InspectorTrackAnalysis.distance(Double.parseDouble(preview)));
                case SPACING: case SAME: case CHANGED: return group(InspectorTrackAnalysis.distance(Double.parseDouble(preview)));
                case SAMPLED: case RECEIVED: return group(InspectorReportSheet.interval(Long.parseLong(preview)));
                case REPORTED: case BETWEEN: return group(InspectorTrackSpeeds.format(Double.parseDouble(preview)));
                case ISOLATED: case SOURCES: return InspectorTrackSourcePlot.name(u,InspectorTrackSources.label(preview));
                default: throw new AssertionError(mark.reading);
            }
        } catch(NumberFormatException invalid) { return u.s(pv_review_inactive); }
    }
}

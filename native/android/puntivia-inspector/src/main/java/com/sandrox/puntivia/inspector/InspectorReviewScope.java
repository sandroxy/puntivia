package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.*;

/** The scope is fixed at entry. Never derive it from the current tab or the player's clock. */
final class InspectorReviewScope {
    private final int origin;
    private final String name;
    private final Long requestStart;
    private final Period period;
    final boolean local, partial;
    final String savedID;
    final InspectorRequestReview request;

    private InspectorReviewScope(int origin, String name, Long requestStart, Period period, boolean local, boolean partial) {
        this(origin,name,requestStart,period,local,partial,null,null);
    }

    static InspectorReviewScope saved(InspectorSavedHistory saved) {
        return new InspectorReviewScope(pv_archive_projection,saved.item.name,saved.item.started,
                null,false,saved.item.saved.incomplete(),saved.item.id,null);
    }

    private InspectorReviewScope(int origin,String name,Long requestStart,Period period,boolean local,boolean partial,
                                 String savedID,InspectorRequestReview request) {
        this.request=request;
        this.savedID=savedID;
        this.origin = origin;
        this.name = name;
        this.requestStart = requestStart;
        this.period = period;
        this.local = local;
        this.partial = partial;
    }

    static InspectorReviewScope request(long start,InspectorRequestReview request) {
        return new InspectorReviewScope(pv_review_request,null,start,null,false,
                request!=null && request.draft.summary.incomplete(),null,request);
    }

    static InspectorReviewScope recording(String name) {
        return new InspectorReviewScope(pv_recording_title, name, null, null, false, false);
    }

    static InspectorReviewScope interval(InspectorBackgroundSnapshot task, Period part, String recordingName) {
        return new InspectorReviewScope(recordingName == null ? pv_access_background_title : pv_recording_title,
                recordingName, null, part, part != task.entire, !task.complete);
    }

    String label(InspectorViews ui) {
        String text = ui.s(origin);
        if (!local) return text;
        return text+" · "+ui.s(period.phase == Phase.FOREGROUND ? pv_review_phase_front :
                period.phase == Phase.BACKGROUND ? pv_review_phase_back : pv_background_phase_unknown);
    }

    String title(InspectorViews ui) {
        return label(ui)+(name == null ? "" : " · "+name);
    }

    String range(InspectorHistoryText clock) {
        if (requestStart != null) return clock.date(requestStart, true);
        if (period == null) return "";
        String day = clock.date(period.start,false);
        if (!day.equals(clock.date(period.end,false)))
            return clock.date(period.start,true)+" –\n"+clock.date(period.end,true);
        return day+"\n"+clock.readingTime(period.start,true)+" – "+clock.readingTime(period.end,true);
    }

    String all(InspectorViews ui, int count) {
        return ui.s(local ? pv_review_interval_all : (origin == pv_review_request || savedID!=null) ? pv_review_request_all :
                origin == pv_recording_title ? pv_review_recording_all : pv_review_task_all, count);
    }
}

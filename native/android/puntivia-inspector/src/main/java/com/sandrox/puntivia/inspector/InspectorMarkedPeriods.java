package com.sandrox.puntivia.inspector;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Read one track per distinct marked interval on the archive worker, not on each render. */
final class InspectorMarkedPeriods {
    final InspectorBackgroundSnapshot data;
    private final Map<InspectorPeriodKey,Integer> indexes=new HashMap<>();
    private final Map<InspectorPeriodKey,InspectorTrack> tracks=new HashMap<>();

    InspectorMarkedPeriods(InspectorRecordingArchive db,InspectorRecording.Capture capture,
                           List<InspectorReviewMark> marks) throws IOException {
        data=capture.distribution(db);
        for(int i=0;i<data.periods.size();i++) {
            InspectorPeriodKey key=InspectorPeriodKey.of(data.periods.get(i));
            if(key!=null) indexes.put(key,i);
        }
        for(InspectorReviewMark mark:marks) {
            if(mark.period==null || mark.reading==InspectorReviewMark.Reading.PERIOD || tracks.containsKey(mark.period))
                continue;
            Integer i=indexes.get(mark.period);
            if(i!=null) tracks.put(mark.period,capture.review(db,data.periods.get(i)));
        }
    }

    int index(InspectorReviewMark mark) {
        Integer i=indexes.get(mark.period);
        if(i==null || mark.reading==InspectorReviewMark.Reading.PERIOD &&
                !mark.matches(InspectorReviewMark.interval(data,i))) return -1;
        return i;
    }

    InspectorTrack track(InspectorReviewMark mark) { return tracks.get(mark.period); }
}

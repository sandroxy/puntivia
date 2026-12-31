package com.sandrox.puntivia.inspector;

import java.text.SimpleDateFormat;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Search only the displayed projection. A request's source describes its last accepted receipt. */
final class InspectorArchiveSearch {
    private final InspectorFormat fmt;
    private final String term;
    private final SimpleDateFormat clock;

    InspectorArchiveSearch(InspectorFormat fmt,String search) {
        this.fmt=fmt;
        term=fold(search);
        clock=new SimpleDateFormat(term.contains(".") ? "yyyy-MM-dd HH:mm:ss.SSS" : "yyyy-MM-dd HH:mm:ss",Locale.ROOT);
    }

    static String caption(InspectorSavedHistory.Summary s,InspectorFormat fmt) {
        if(!s.request) {
            if("error".equals(s.category)) return fmt.eventName(s.outcome);
            return "discarded".equals(s.category) ? fmt.historyOutcome(s.outcome) : fmt.historySource(s.source);
        }
        if("failed".equals(s.outcome)) return fmt.s(pv_history_failed);
        if(s.interrupted) return fmt.s(pv_history_interrupted);
        return fmt.s(s.single ? pv_profile_once : pv_profile_watch);
    }

    private static String fold(String value) {
        return value.toLowerCase(Locale.ROOT).replace('‑','-').replace("wi-fi","wifi");
    }

    boolean matches(InspectorRecordingArchive.Item item) {
        if(item.name!=null && fold(item.name).contains(term)) return true;
        InspectorSavedHistory.Summary s=item.saved;
        if(s!=null) {
            List<String> labels=new ArrayList<>();
            if(s.code!=null) labels.add(s.code);
            if(fmt!=null) {
                labels.add(caption(s,fmt));
                if(s.source!=null) labels.add(fmt.historySource(s.source));
                if(!s.request) labels.add(fmt.s("accepted".equals(s.category) ? pv_history_accepted :
                        "discarded".equals(s.category) ? pv_history_discarded : pv_history_error));
                if(s.same) labels.add(fmt.s(pv_reading_same));
                if(s.request && s.count==0) labels.add(fmt.s(s.total!=null && s.total==0 ?
                        pv_archive_no_reports : pv_archive_no_details));
            }
            for(String label:labels) if(fold(label).contains(term)) {
                item.match=label;
                return true;
            }
        }
        return clock.format(new Date(item.started)).contains(term);
    }
}

package com.sandrox.puntivia.inspector;

import java.text.SimpleDateFormat;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Labels use the captured record, not live configuration or a newly queried address. */
final class InspectorHistoryText {
    final PuntiviaInspectorActivity host;
    private final Locale locale;
    private SimpleDateFormat day, timestamp;
    private final SimpleDateFormat seconds = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
    private final SimpleDateFormat milliseconds = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);
    InspectorHistoryText(PuntiviaInspectorActivity host) { this.host=host;locale=host.ui.context.getResources().getConfiguration().getLocales().get(0); }
    String s(int id){return host.ui.s(id);}
    // History views own these formatters on the UI thread. The system zone can change during a session.
    String date(long ms, boolean precise) {
        if (precise && timestamp == null) timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", locale);
        if (!precise && day == null) day = new SimpleDateFormat("yyyy-MM-dd", locale);
        SimpleDateFormat formatter = precise ? timestamp : day;
        formatter.setTimeZone(TimeZone.getDefault());
        return formatter.format(new Date(ms));
    }
    String clock(long ms){return host.fmt.clock(ms);}
    String readingTime(long ms, boolean precise) {
        SimpleDateFormat format = precise ? milliseconds : seconds;
        format.setTimeZone(TimeZone.getDefault());
        return format.format(new Date(ms));
    }
    boolean interrupted(InspectorHistoryDatabase.Record r){return r.isRequest()&&!r.fields.containsKey("endedAtMs")&&!InspectorHistory.SESSION.equals(r.fields.get("session"));}
    String status(InspectorHistoryDatabase.Record r){
        if (!r.isRequest()) {
            switch (r.category()) {
                case "accepted": return s(pv_history_accepted);
                case "discarded": return s(pv_history_discarded);
                default: return s(pv_history_error);
            }
        }
        if(interrupted(r))return s(pv_history_interrupted);
        switch(r.outcome){case "active":return s(pv_history_active);case "waiting":return s(pv_history_waiting);case "completed":return s(pv_history_completed);case "cancelled":return s(pv_history_cancelled);case "failed":return s(pv_history_failed);default:return r.outcome;}
    }
    String summary(InspectorHistoryDatabase.Record r) {
        if (r.isRequest()) {
            String mode = s("single".equals(r.fields.get("profile")) ? pv_profile_once : pv_profile_watch);
            String origin = s("map".equals(r.fields.get("origin")) ? pv_history_map_request : pv_history_caller_request);
            return mode + " · " + origin;
        }
        String address = r.fields.get("address");
        if (!r.category().equals("accepted")) {
            return reason(r) + (address == null || address.isEmpty() ? "" : " · " + address);
        }
        return address == null || address.isEmpty() ? source(r.fields.get("source")) : address;
    }
    String reason(InspectorHistoryDatabase.Record r){
        return r.category().equals("error")?host.fmt.eventName(r.outcome)+(r.fields.containsKey("nativeCode")?" · "+r.fields.get("nativeCode"):""):host.fmt.historyOutcome(r.outcome);
    }
    String source(String raw){
        if(raw==null)return s(pv_unknown);
        if(raw.equalsIgnoreCase("system"))return s(pv_service);
        try{return host.fmt.source(com.sandrox.puntivia.location.LocationDetails.Source.valueOf(raw.toUpperCase(Locale.ROOT)));}catch(IllegalArgumentException error){return s(pv_unknown);}
    }
    String number(InspectorHistoryDatabase.Record r,String key,String unit,int decimals){
        String value=r.fields.get(key);if(value==null)return s(r.fields.containsKey("snapshotVersion")?pv_field_absent:pv_history_not_recorded);
        try{double n=Double.parseDouble(value);if(!Double.isFinite(n))return s(pv_field_absent);return String.format(locale,"%."+decimals+"f",n)+unit;}catch(NumberFormatException error){return s(pv_field_absent);}
    }
    String accuracy(InspectorHistoryDatabase.Record r){return r.fields.containsKey("accuracyMeters")?"±"+number(r,"accuracyMeters"," m",1):null;}
}

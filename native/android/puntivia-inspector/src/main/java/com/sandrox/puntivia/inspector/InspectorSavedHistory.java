package com.sandrox.puntivia.inspector;

import android.util.Base64;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** A frozen receipt or one request prefix. Only its display projection is needed in the directory. */
final class InspectorSavedHistory {
    enum Section {
        ALL(0,R.string.pv_archive_all), RECORDINGS(1,R.string.pv_archive_recordings),
        REQUESTS(2,R.string.pv_archive_requests), RECEIPTS(3,R.string.pv_archive_receipts);
        final int code, title;
        Section(int code,int title) { this.code=code; this.title=title; }
    }

    static final class Summary {
        final boolean request, single, same, interrupted, ongoing;
        final String outcome, category, code, source;
        final int count, used, skipped;
        final Long total, end;
        final Double accuracy;
        final InspectorRecordingPreview preview;

        Summary(Record row, InspectorRequestEvidence evidence, boolean interrupted) {
            InspectorRequestReading.Card card=evidence==null ? null : evidence.card;
            request=row.isRequest();
            single="single".equals(row.fields.get("profile"));
            same=card!=null && card.samePosition;
            this.interrupted=interrupted;
            outcome=row.outcome;
            category=row.category();
            source=card==null ? row.fields.get("source") : card.source;
            end=InspectorServiceRun.number(row.fields.get("endedAtMs"));
            ongoing=request && end==null && !interrupted && ("active".equals(outcome) || "waiting".equals(outcome));
            code=row.fields.get("nativeCode");
            total=InspectorServiceRun.number(row.fields.get("callbackCount"));
            count=card==null ? 0 : card.retained;
            used=card==null ? 0 : card.accepted;
            skipped=card==null ? 0 : card.discarded;
            preview=card==null ? null : card.preview;
            accuracy=accuracy(row.fields.get("accuracyMeters"));
        }

        private static Double accuracy(String text) {
            if(text==null) return null;
            try {
                double n=Double.parseDouble(text);
                return Double.isFinite(n) && n>=0 ? n : null;
            } catch(NumberFormatException e) { return null; }
        }

        boolean incomplete() { return request && total!=null && total>count; }

        String json() throws JSONException {
            return new JSONObject().put("request",request).put("single",single).put("same",same)
                    .put("interrupted",interrupted).put("ongoing",ongoing).put("outcome",outcome)
                    .put("category",category).put("code",code).put("source",source).put("accuracy",accuracy)
                    .put("count",count).put("used",used).put("skipped",skipped).put("total",total).put("end",end)
                    .put("marks",preview==null ? null : Base64.encodeToString(preview.data,Base64.NO_WRAP)).toString();
        }

        Summary(String json) throws JSONException,IOException {
            JSONObject o=new JSONObject(json);
            request=o.getBoolean("request"); single=o.getBoolean("single"); same=o.getBoolean("same");
            interrupted=o.getBoolean("interrupted"); ongoing=o.getBoolean("ongoing");
            outcome=o.getString("outcome"); category=o.getString("category");
            code=o.optString("code",null); source=o.optString("source",null);
            count=o.getInt("count"); used=o.getInt("used"); skipped=o.getInt("skipped");
            total=o.has("total") ? o.getLong("total") : null;
            end=o.has("end") ? o.getLong("end") : null;
            accuracy=o.has("accuracy") ? o.getDouble("accuracy") : null;
            preview=o.has("marks") ? new InspectorRecordingPreview(null,Base64.decode(o.getString("marks"),Base64.NO_WRAP)) : null;
            if(count<0 || used<0 || skipped<0 || used>count-skipped || count>0 && preview==null)
                throw new IOException("Invalid snapshot summary");
        }
    }

    static final class Draft {
        final Record record;
        final InspectorRequestEvidence evidence;
        final Summary summary;
        Draft(Record row, InspectorRequestEvidence evidence, boolean interrupted) {
            record=row;
            this.evidence=row.isRequest() ? evidence : null;
            summary=new Summary(row,this.evidence,interrupted);
        }
    }

    static final class Batch {
        final Draft draft;
        final List<String> reports=new ArrayList<>(), shared=new ArrayList<>();
        final List<Record> events=new ArrayList<>();
        Batch(Draft draft) { this.draft=draft; }
    }

    final InspectorRecordingArchive.Item item;
    final Record record;
    final List<Record> events;
    final Set<String> shared;
    final InspectorTrack track;

    InspectorSavedHistory(InspectorRecordingArchive.Item item, Record record, List<Record> events,
                          Set<String> shared, InspectorTrack track) {
        this.item=item;
        this.record=record;
        this.events=events;
        this.shared=shared;
        this.track=track;
    }
}

package com.sandrox.puntivia.inspector;

import android.content.Context;
import com.sandrox.puntivia.location.*;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorFormat {
    final Context context;
    InspectorFormat(Context context) {
        this.context = context;
    }
    String s(int id) {
        return context.getString(id);
    }
    String row(int label, String value) {
        return s(label) + "   " + value;
    }
    String clock(long ms) {
        return DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date(ms));
    }
    String point(GeoPoint p) {
        return String.format(
                Locale.ROOT, "%.6f, %.6f  ·  %s", p.latitude, p.longitude, p.coordinateSystem.identifier);
    }
    String accuracy(LocationFix fix) {
        return fix.horizontalAccuracyMeters == null
                ? s(pv_unknown)
                : String.format(Locale.getDefault(), "± %.0f m", fix.horizontalAccuracyMeters);
    }
    String sample(LocationFix fix) {
        if (fix == null)
            return s(pv_no_fix);
        return point(fix.coordinate) + "\n" + row(pv_accuracy, accuracy(fix)) + "\n"
                + row(pv_sampled, fix.sampledAtMs == null ? s(pv_unknown) : clock(fix.sampledAtMs)) + "\n"
                + row(pv_received, clock(fix.receivedAtMs));
    }
    String problem(LocationProblem error) {
        return error.stage + " · " + error.code + (error.nativeCode == null ? "" : " · " + error.nativeCode);
    }
    String event(DiagnosticEvent e) {
        return clock(e.recordedAtMs) + "   " + (e.attempt == 0 ? "map" : "#" + e.attempt) + "  +" + e.elapsedMs
                + " ms  " + e.stage + (e.nativeCode == null ? "" : " · " + e.nativeCode);
    }
    String timeline(List<DiagnosticEvent> entries) {
        if (entries.isEmpty())
            return s(pv_none);
        DiagnosticEvent failure = null, special = null, firstFix = null;
        for (DiagnosticEvent e : entries) {
            if (e.failure && failure == null)
                failure = e;
            if (e.failure && Integer.valueOf(505).equals(e.nativeCode))
                special = e;
            if (e.stage.equals("fixAccepted") && (firstFix == null || firstFix.attempt != e.attempt))
                firstFix = e;
        }
        StringBuilder result = new StringBuilder();
        if (failure != null)
            result.append(row(pv_first_error, event(failure))).append("\n");
        if (special != null)
            result.append(row(pv_last505, event(special))).append("\n");
        if (firstFix != null)
            result.append(row(pv_first_fix, event(firstFix))).append("\n");
        result.append(s(pv_history));
        for (int i = entries.size() - 1; i >= Math.max(0, entries.size() - 10); i--)
            result.append("\n").append(event(entries.get(i)));
        return result.toString();
    }
}

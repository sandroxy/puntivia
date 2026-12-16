package com.sandrox.puntivia.inspector;

import android.content.Context;
import com.sandrox.puntivia.location.*;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorFormat {
    final Context context;
    private DateFormat clock;
    private Locale clockLocale;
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
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        if (!locale.equals(clockLocale)) {
            clock = DateFormat.getTimeInstance(DateFormat.MEDIUM, locale);
            clockLocale = locale;
        }
        clock.setTimeZone(TimeZone.getDefault());
        return clock.format(new Date(ms));
    }
    String point(GeoPoint p) {
        return InspectorCoordinateText.format(p) + "  ·  " + InspectorCoordinateText.systemName(p.coordinateSystem);
    }
    String accuracy(LocationFix fix) {
        return fix.horizontalAccuracyMeters == null
                ? s(pv_unknown)
                : String.format(Locale.getDefault(), "± %.0f m", fix.horizontalAccuracyMeters);
    }
    String source(LocationDetails d) { return source(d.source); }
    String source(LocationDetails.Source kind) {
        int source;
        switch (kind) {
            case GNSS:
                source = pv_gnss;
                break;
            case WIFI:
                source = pv_wifi;
                break;
            case CELLULAR:
                source = pv_cellular;
                break;
            case NETWORK:
                source = pv_network;
                break;
            case OFFLINE:
                source = pv_offline;
                break;
            case CACHE:
                source = pv_cache;
                break;
            default:
                source = pv_unknown;
        }
        return s(source);
    }
    String distance(double meters) {
        return String.format(context.getResources().getConfiguration().getLocales().get(0), meters >= 1000 ? "%.1f km" : "%.0f m", meters >= 1000 ? meters / 1000 : meters);
    }
    String duration(int seconds) {
        if (seconds < 60) return context.getString(pv_duration_seconds, seconds);
        int minutes = (int)Math.ceil(seconds / 60.0);
        return minutes < 60 ? context.getString(pv_duration_minutes, minutes) : context.getString(pv_duration_hours, minutes / 60, minutes % 60);
    }
    String historyTime(long time) {
        return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM,
                context.getResources().getConfiguration().getLocales().get(0)).format(new java.util.Date(time));
    }
    String historyOutcome(String outcome) {
        switch (outcome) {
        case "fixAccepted": return s(pv_history_accepted);
        case "coordinateRejected": return s(pv_history_invalid_coordinate);
        case "networkCacheReplay": return s(pv_history_cached);
        case "sampleTimeRepeated": return s(pv_history_duplicate);
        case "sampleOutOfOrder": return s(pv_history_out_of_order);
        default: return s(pv_history_error);
        }
    }
    String age(LocationFix fix, long seconds) {
        int minutes = (int)Math.min(Integer.MAX_VALUE, seconds / 60);
        String elapsed = seconds < 60 ? context.getString(pv_duration_seconds, seconds)
                : minutes < 60 ? context.getString(pv_duration_minutes, minutes)
                : context.getString(pv_duration_hours, minutes / 60, minutes % 60);
        return context.getString(fix.sampledAtMs == null ? pv_received_ago : pv_fresh_ago, elapsed);
    }
    java.util.List<android.util.Pair<Integer, String>> observations(LocationFix fix, Double heading) {
        LocationDetails d = fix.details;
        String environment = s(d.environment == LocationDetails.Environment.INDOOR ? pv_indoor
                        : d.environment == LocationDetails.Environment.OUTDOOR     ? pv_outdoor
                                                                                   : pv_undetermined);
        java.util.List<android.util.Pair<Integer, String>> fields = new java.util.ArrayList<>();
        fields.add(android.util.Pair.create(pv_source, source(d)));
        fields.add(android.util.Pair.create(pv_environment, environment));
        if (d.satellites != null)
            fields.add(android.util.Pair.create(pv_satellites, d.satellites.toString()));
        if (d.satelliteSignal != LocationDetails.Signal.UNKNOWN) {
            int quality = d.satelliteSignal == LocationDetails.Signal.GOOD ? pv_good
                    : d.satelliteSignal == LocationDetails.Signal.MODERATE ? pv_moderate
                                                                           : pv_weak;
            fields.add(android.util.Pair.create(pv_signal, s(quality)));
        }
        fields.add(android.util.Pair.create(
                pv_sampled, fix.sampledAtMs == null ? s(pv_unknown) : clock(fix.sampledAtMs)));
        fields.add(android.util.Pair.create(pv_received, clock(fix.receivedAtMs)));
        if (heading != null)
            fields.add(android.util.Pair.create(
                    pv_device_heading, String.format(Locale.getDefault(), "%.0f°", heading)));
        if (d.altitudeMeters != null)
            fields.add(android.util.Pair.create(
                    pv_altitude, String.format(Locale.getDefault(), "%.1f m", d.altitudeMeters)));
        if (d.speedMetersPerSecond != null)
            fields.add(android.util.Pair.create(
                    pv_speed, String.format(Locale.getDefault(), "%.1f m/s", d.speedMetersPerSecond)));
        if (d.courseDegrees != null)
            fields.add(android.util.Pair.create(
                    pv_course, String.format(Locale.getDefault(), "%.0f°", d.courseDegrees)));
        if (d.floor != null)
            fields.add(android.util.Pair.create(pv_floor, d.floor));
        return fields;
    }
    java.util.List<android.util.Pair<Integer,String>> mapObservations(LocationFix fix, Double heading, java.util.Set<Integer> retained) {
        java.util.Map<Integer,String> values = new java.util.HashMap<>();
        for (android.util.Pair<Integer,String> field : observations(fix, heading)) values.put(field.first, field.second);
        retained.addAll(java.util.Arrays.asList(pv_source, pv_environment, pv_device_heading, pv_altitude, pv_speed, pv_course));
        retained.addAll(values.keySet());
        java.util.List<android.util.Pair<Integer,String>> rows = new java.util.ArrayList<>();
        for (int key : new int[]{pv_source, pv_environment, pv_device_heading, pv_altitude, pv_speed, pv_course, pv_floor, pv_satellites, pv_signal}) {
            if (retained.contains(key)) rows.add(android.util.Pair.create(key,
                    values.containsKey(key) ? values.get(key) : s(key == pv_device_heading ? pv_runtime_unavailable : pv_field_absent)));
        }
        return rows;
    }
    String preciseClock(long ms) {
        return new java.text.SimpleDateFormat("HH:mm:ss.SSS", context.getResources().getConfiguration().getLocales().get(0)).format(new Date(ms));
    }
    String sample(LocationFix fix) {
        if (fix == null)
            return s(pv_no_fix);
        StringBuilder text =
                new StringBuilder(point(fix.coordinate)).append("\n").append(row(pv_accuracy, accuracy(fix)));
        for (android.util.Pair<Integer, String> field : observations(fix, null))
            text.append("\n").append(row(field.first, field.second));
        return text.toString();
    }
    String problem(LocationProblem error) {
        return error.stage + " · " + error.code + (error.nativeCode == null ? "" : " · " + error.nativeCode);
    }
    String eventName(String stage) {
        switch (stage) {
            case "providerFailed": return s(pv_history_event_failure);
            case "permissionDenied": return s(pv_history_event_denied);
            case "servicesDisabled": return s(pv_history_event_services);
            case "consentRequired": return s(pv_history_event_consent);
            case "missingKey": return s(pv_history_event_key);
            case "providerCallback": return s(pv_history_event_callback);
            case "configurationConflict": return s(pv_history_event_conflict);
            case "backgroundModeMissing": return s(pv_history_event_background);
            case "invalidTimeout": return s(pv_history_event_timeout_invalid);
            case "timeout": return s(pv_first_timeout);
            case "coordinateSystemUnavailable": return s(pv_attempt_rejected);
            case "sdkDiagnostic": return s(pv_history_sdk_diagnostic);
            case "indoorDeclined": return s(pv_indoor_declined);
            case "checkingPermission": return s(pv_history_event_permission);
            case "authenticationResult": return s(pv_history_event_auth);
            case "requestCancelled": return s(pv_history_event_cancel);
            case "joinedProvider": return s(pv_history_event_join);
            case "watchStale": return s(pv_history_event_stale);
            case "watchRecovered": return s(pv_history_event_recovered);
            case "recoveryRestart": return s(pv_history_event_restart);
            case "recoveryRequest": return s(pv_history_event_retry);
            case "singleRetry": return s(pv_history_event_single_retry);
            case "indoorRequested": return s(pv_history_event_indoor);
            case "invalidFix": return s(pv_history_event_invalid);
            case "supplementUnavailable": return s(pv_history_event_supplement);

            case "initializing":
                return s(pv_attempt_init);
            case "coordinateRejected":
                return s(pv_attempt_rejected);
            case "providerUnavailable":
                return s(pv_attempt_unavailable);
            case "providerStarted":
                return s(pv_provider_started);
            case "providerStopped":
                return s(pv_provider_stopped);
            case "sampleOutOfOrder":
                return s(pv_sample_order);
            case "sampleTimeRepeated":
                return s(pv_sample_repeat);
            case "networkCacheReplay":
                return s(pv_sample_cache);
            case "authenticating":
                return s(pv_auth_check);
            case "authenticationFailed":
                return s(pv_auth_failed);
            case "firstFixTimeout":
                return s(pv_first_timeout);
            case "fixAccepted":
                return s(pv_first_accepted);
            default:
                return stage;
        }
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

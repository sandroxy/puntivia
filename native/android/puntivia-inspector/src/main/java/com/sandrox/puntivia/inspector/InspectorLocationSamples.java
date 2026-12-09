package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.baidu.location.BDLocation;
import com.baidu.location.LocationClient;
import com.sandrox.puntivia.location.*;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit SDK operations own a short-lived watch; entering a sample never starts positioning. */
final class InspectorLocationSamples {
    private static final class Result {
        int status = pv_sample_not_run;
        Integer code, submission;
        Long received, sampled, read;
        GeoPoint coordinate;
        Double accuracy;
        LocationDetails.Source source;
        String outcome, error;
    }
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final EnumMap<Page, Result> results = new EnumMap<>(Page.class);
    private final Map<String, InspectorToolLayout.Row> rows = new LinkedHashMap<>();
    private Subscription watch, readiness, observation;
    private Runnable timeout, readinessPoll;
    private Page running;
    private int generation;
    private boolean querying;
    private TextView button, error;
    private ProgressBar progress;
    private LinearLayout errorBox;
    InspectorLocationSamples(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    static boolean handles(Page page) {
        return page == Page.SAMPLE_HOTSPOT || page == Page.SAMPLE_STORED_POSITION || page == Page.SAMPLE_OFFLINE_LOCATION;
    }
    static int title(Page page) {
        return page == Page.SAMPLE_HOTSPOT ? pv_sample_hotspot
            : page == Page.SAMPLE_STORED_POSITION ? pv_sample_stored_position : pv_sample_offline_location;
    }
    private String s(int key) { return host.ui.s(key); }
    private Result result(Page page) { return results.computeIfAbsent(page, ignored -> new Result()); }
    void menu() {
        layout.section(pv_sample_location);
        LinearLayout group = layout.panel();
        for (Page page : new Page[]{Page.SAMPLE_HOTSPOT, Page.SAMPLE_STORED_POSITION, Page.SAMPLE_OFFLINE_LOCATION})
            layout.row(group, host.getResources().getResourceEntryName(title(page)).substring(3), s(title(page)), "",
                R.drawable.pv_chevron, () -> tools.open(page));
    }
    private void fact(LinearLayout group, String id, int title) {
        rows.put(id, layout.row(group, "locationSample." + id, s(title), "", 0, null));
    }
    void show() {
        rows.clear();
        Page page = tools.page;
        layout.note(s(page == Page.SAMPLE_HOTSPOT ? pv_hotspot_hint
            : page == Page.SAMPLE_STORED_POSITION ? pv_sample_stored_hint : pv_sample_offline_hint));
        layout.gap(layout.page, 16);
        button = layout.primary(layout.page, page == Page.SAMPLE_HOTSPOT ? pv_hotspot_identify
            : page == Page.SAMPLE_STORED_POSITION ? pv_sample_read_position : pv_request_offline,
            page == Page.SAMPLE_HOTSPOT ? "hotspot.run" : page == Page.SAMPLE_STORED_POSITION ? "stored.run" : "offline.run", this::run);
        layout.section(pv_sample_status);
        LinearLayout status = layout.panel();
        if (page == Page.SAMPLE_OFFLINE_LOCATION) {
            fact(status, "submission", pv_sample_submission);
            fact(status, "submissionCode", pv_sample_request_code);
            layout.section(pv_sample_offline_callback);
            status = layout.panel();
        }
        fact(status, "status", page == Page.SAMPLE_HOTSPOT ? pv_hotspot_result : pv_sample_status);
        if (page == Page.SAMPLE_HOTSPOT) {
            fact(status, "received", pv_received);
            fact(status, "code", pv_sample_sdk_state);
        } else {
            fact(status, "coordinate", pv_coord_input);
            fact(status, "accuracy", pv_accuracy);
            fact(status, "source", pv_source);
            fact(status, "sampled", pv_sampled);
            fact(status, page == Page.SAMPLE_STORED_POSITION ? "read" : "received",
                page == Page.SAMPLE_STORED_POSITION ? pv_sample_read_at : pv_received);
            if (page == Page.SAMPLE_OFFLINE_LOCATION) {
                fact(status, "code", pv_sample_sdk_state);
                fact(status, "outcome", pv_outcome);
            }
        }
        progress = new ProgressBar(host);
        LinearLayout.LayoutParams spinner = new LinearLayout.LayoutParams(layout.u.dp(24), layout.u.dp(24));
        spinner.gravity = android.view.Gravity.CENTER_HORIZONTAL; spinner.topMargin = layout.u.dp(12);
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(host.ui.accent));
        layout.page.addView(progress, spinner);
        errorBox = layout.u.column(); layout.page.addView(errorBox);
        layout.gap(errorBox, 12);
        error = layout.row(layout.panel(errorBox), "locationSample.error", "", "", 0, null).name;
        if (page == Page.SAMPLE_HOTSPOT) {
            layout.gap(layout.page, 12);
            layout.button(layout.page, pv_wifi_settings, "wifi_settings", 0,
                () -> host.startActivity(LocationOperations.wifiSettings()), false);
        }
        update();
    }
    private void value(String id, String value) {
        InspectorToolLayout.Row row = rows.get(id);
        if (row == null) return;
        if (id.equals("coordinate")) row.hint(value == null ? s(pv_field_absent) : value);
        else row.value(value == null ? s(pv_field_absent) : value);
    }
    private String clock(Long time) { return time == null ? null : host.fmt.clock(time); }
    private void update() {
        if (!handles(tools.page) || button == null) return;
        Result result = result(tools.page);
        button.setEnabled(running == null);
        progress.setVisibility(running == tools.page ? View.VISIBLE : View.GONE);
        value("status", s(result.status));
        value("submission", result.submission == null ? s(pv_sample_not_run)
            : s(result.submission == 0 ? pv_sample_submitted : pv_sample_not_submitted));
        value("submissionCode", result.submission == null ? null : result.submission.toString());
        value("coordinate", result.coordinate == null ? null : host.fmt.point(result.coordinate));
        value("accuracy", result.accuracy == null ? null : String.format(java.util.Locale.ROOT, "%.1f m", result.accuracy));
        value("source", result.source == null ? null : host.fmt.source(result.source));
        value("sampled", clock(result.sampled)); value("read", clock(result.read)); value("received", clock(result.received));
        value("code", result.code == null ? null : result.code.toString());
        value("outcome", result.outcome == null ? null : host.fmt.eventName(result.outcome));
        error.setText(result.error == null ? "" : result.error);
        errorBox.setVisibility(result.error == null ? View.GONE : View.VISIBLE);
    }
    private void run() {
        if (running != null) return;
        if (!host.ready()) { host.accessAction(); return; }
        release();
        Page page = tools.page;
        Result result = new Result(); results.put(page, result);
        result.status = pv_sample_service_preparing; running = page;
        int current = generation;
        update();
        try {
            watch = host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, new PuntiviaLocation.Listener() {
                public void onFix(LocationFix fix) { activate(current); }
                public void onError(LocationProblem problem) {
                    if (generation == current && running == page) fail(problem);
                }
            });
            readiness = host.runtime.observeDiagnostics(() -> activate(current));
            long readyBy = SystemClock.elapsedRealtime() + 15000;
            readinessPoll = () -> {
                if (generation != current || running != page || querying) return;
                if (SystemClock.elapsedRealtime() >= readyBy) {
                    result.status = pv_sample_service_unavailable; release(); update(); return;
                }
                activate(current);
                if (generation == current && running == page && !querying)
                    handler.postDelayed(readinessPoll, 100);
            };
            readinessPoll.run();
        } catch (RuntimeException error) { fail(error); }
    }
    private void activate(int current) {
        if (current != generation || running == null || querying || watch == null || watch.configuration() == null) return;
        try {
            if (!host.runtime.operations.isClientStarted()) return;
        } catch (RuntimeException error) { fail(error); return; }
        querying = true;
        if (readinessPoll != null) { handler.removeCallbacks(readinessPoll); readinessPoll = null; }
        if (readiness != null) { readiness.close(); readiness = null; }
        Page page = running;
        Result result = result(page);
        result.status = pv_sample_waiting_result;
        try {
            if (page == Page.SAMPLE_STORED_POSITION) {
                LocationOperations.StoredPosition stored = host.runtime.operations.readLastPosition();
                result.read = System.currentTimeMillis();
                result.status = stored == null ? pv_sample_no_stored : pv_sample_stored_available;
                if (stored != null) {
                    result.coordinate = stored.coordinate; result.sampled = stored.sampledAtMs; result.read = stored.readAtMs;
                    result.accuracy = stored.horizontalAccuracyMeters; result.source = stored.source;
                }
                release();
            } else if (page == Page.SAMPLE_HOTSPOT) {
                observation = host.runtime.operations.observeHotspot(value -> {
                    if (generation != current || running != page) return;
                    result.status = value.providerState == LocationClient.CONNECT_HOT_SPOT_TRUE ? pv_hotspot_mobile
                        : value.providerState == LocationClient.CONNECT_HOT_SPOT_FALSE ? pv_hotspot_other
                        : value.providerState == LocationClient.CONNECT_HOT_SPOT_UNKNOWN ? pv_hotspot_unknown : pv_hotspot_unrecognized;
                    result.code = value.providerState; result.received = value.receivedAtMs;
                    release(); update();
                });
                if (!host.runtime.operations.requestHotspot()) {
                    result.status = pv_sample_not_submitted; release();
                } else awaitResult(current, pv_sample_no_result);
            } else {
                long attempt = watch.configuration().attempt, requestedAt = System.currentTimeMillis();
                observation = host.runtime.observeProviderObservations((value, configuration) -> {
                    if (generation != current || running != page || value.attempt != attempt || value.receivedAtMs < requestedAt) return;
                    boolean failed = value.nativeCode != null && value.nativeCode == BDLocation.TypeOffLineLocationFail;
                    if (!failed && value.source != LocationDetails.Source.OFFLINE) return;
                    // The SDK shares its callback stream; retain the actual source and processing outcome.
                    result.status = failed ? pv_sample_offline_failed : pv_sample_offline_received;
                    result.code = value.nativeCode; result.coordinate = value.coordinate;
                    result.received = value.receivedAtMs; result.sampled = value.sampledAtMs;
                    result.accuracy = value.accuracyMeters; result.source = value.source; result.outcome = value.outcome;
                    release(); update();
                });
                result.submission = host.runtime.operations.requestOffline();
                if (result.submission != 0) { result.status = pv_sample_not_submitted; release(); }
                else awaitResult(current, pv_sample_offline_none);
            }
        } catch (RuntimeException error) { fail(error); }
        update();
    }
    private void awaitResult(int current, int missing) {
        if (generation != current || running == null) return;
        timeout = () -> {
            if (generation != current || running == null) return;
            result(running).status = missing; release(); update();
        };
        handler.postDelayed(timeout, 15000);
    }
    private void fail(RuntimeException error) {
        if (running == null) return;
        Result result = result(running); result.status = pv_sample_failed;
        result.error = error instanceof LocationProblem ? host.fmt.problem((LocationProblem)error) : error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        release(); update();
    }
    private void release() {
        generation++; running = null; querying = false;
        if (timeout != null) handler.removeCallbacks(timeout);
        if (readinessPoll != null) handler.removeCallbacks(readinessPoll);
        timeout = readinessPoll = null;
        if (readiness != null) readiness.close();
        if (observation != null) observation.close();
        if (watch != null) watch.close();
        readiness = observation = watch = null;
    }
    void pause() {
        if (running != null) result(running).status = pv_sample_cancelled;
        release(); update();
    }
    void leave() { pause(); rows.clear(); button = null; }
    void clear() { leave(); results.clear(); }
}

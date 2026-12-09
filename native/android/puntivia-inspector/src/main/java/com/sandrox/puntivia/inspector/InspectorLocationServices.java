package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

import android.widget.LinearLayout;
import com.sandrox.puntivia.location.*;
import java.util.*;

/** Foreground diagnostic observation shares the global configuration and never retimestamps cached fixes. */
final class InspectorLocationServices {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private LocationFix sample;
    private Subscription watch, hotspot, readiness, reminder;
    private int generation;
    private boolean failed, visible;
    private String error;
    private java.util.function.Consumer<String> failureSink;
    private final Map<String, InspectorToolLayout.Row> rows = new HashMap<>();
    InspectorLocationServices(
        PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
    }
    boolean handles(Page page) {
        return page == Page.ATTACHED || page == Page.DIAGNOSTICS || page == Page.COMPONENTS;
    }
    int title(Page page) {
        return page == Page.ATTACHED   ? pv_attached_result
            : page == Page.DIAGNOSTICS ? pv_location_diagnostics
                                       : pv_runtime_components;
    }
    private String s(int id) {
        return host.ui.s(id);
    }
    private void value(String key, String value) {
        InspectorToolLayout.Row row = rows.get(key);
        if (row != null) {
            String text = value == null ? s(pv_field_absent) : value;
            if (key.equals("point") || key.equals("cachedPoint"))
                row.hint(text);
            else
                row.value(text);
        }
    }
    private void fact(LinearLayout panel, String key, int label) {
        rows.put(key, layout.row(panel, "diagnostic." + key, s(label), "", 0, null));
        value(key, null);
    }
    void render() {
        visible = true;
        rows.clear();
        sample = host.runtime.hasConsent() ? host.displayedFix() : null;
        if (tools.page == Page.ATTACHED) {
            attached();
            return;
        }
        if (tools.page == Page.COMPONENTS) {
            LinearLayout box = layout.panel();
            layout.row(box, "locationComponent", s(pv_component_build), "", 0, null)
                .value("Location_All 9.7.0");
            layout.row(box, "locationVersion", s(pv_version_read), "", 0, null)
                .value(host.runtime.operations.sdkVersion());
            return;
        }
        failed = false;
        error = null;
        layout.section(pv_diagnostic_state);
        fact(layout.panel(), "state", pv_diagnostic_state);
        layout.rowAction(
            rows.get("state"), R.drawable.pv_refresh, pv_sample_refresh, "diagnostic.retry", false, () -> {
                releaseForeground();
                error = null;
                update();
            });
        layout.section(pv_diagnostic_sample);
        LinearLayout fix = layout.panel();
        fact(fix, "point", pv_coord_input);
        fact(fix, "accuracy", pv_accuracy);
        fact(fix, "source", pv_source);
        fact(fix, "sampled", pv_sampled);
        fact(fix, "received", pv_received);
        layout.section(pv_diagnostic_network);
        LinearLayout network = layout.panel();
        fact(network, "network", pv_diagnostic_raw_state);
        fact(network, "networkAt", pv_received);
        layout.command(network, "wifi_settings", s(pv_wifi_settings), "", 0, false,
            () -> host.startActivity(LocationOperations.wifiSettings()));
        layout.section(pv_diagnostic_indoor);
        LinearLayout indoor = layout.panel();
        fact(indoor, "indoor", pv_indoor_mode);
        fact(indoor, "floor", pv_device_floor);
        fact(indoor, "building", pv_capability_building);
        layout.section(pv_diagnostic_risk);
        fact(layout.panel(), "risk", pv_diagnostic_mock);
        rows.get("risk").hint("mockGnssProbability");
        layout.gap(layout.page, 8);
        layout.note(s(pv_diagnostic_risk_hint));
        layout.section(pv_diagnostic_cached);
        LinearLayout cached = layout.panel();
        layout.command(cached, "stored_read", s(pv_stored_read), "", 0, false, () -> invoke(() -> {
            LocationOperations.StoredPosition last = host.runtime.operations.readLastPosition();
            value("cachedPoint", last == null ? s(pv_none) : host.fmt.point(last.coordinate));
            value("cachedSampled",
                last == null || last.sampledAtMs == null ? null : host.fmt.clock(last.sampledAtMs));
            value("cachedRead", last == null ? null : host.fmt.clock(last.readAtMs));
        }));
        fact(cached, "cachedPoint", pv_coord_input);
        fact(cached, "cachedSampled", pv_sampled);
        fact(cached, "cachedRead", pv_diagnostic_read_at);
        layout.section(pv_request_offline);
        LinearLayout offline = layout.panel();
        layout.command(offline, "request_offline", s(pv_request_offline), "", 0, false,
            () -> invoke(() -> value("offline", Integer.toString(host.runtime.operations.requestOffline()))));
        fact(offline, "offline", pv_diagnostic_request_code);
        layout.note(s(pv_diagnostic_offline_hint));
        update();
    }
    void update() {
        if (!visible || tools.page != Page.DIAGNOSTICS || !layout.surface.isShown()
            || !host.isInspectorForeground())
            return;
        if (watch == null && !failed && host.ready())
            start(null);
        InspectorToolLayout.Row state = rows.get("state");
        state.value("");
        state.name.setText(s(watch == null ? pv_diagnostic_paused : pv_diagnostic_observing));
        state.hint(error == null ? "" : error);
        value("point", sample == null ? null : host.fmt.point(sample.coordinate));
        value("accuracy", sample == null ? null : host.fmt.accuracy(sample));
        value("source", sample == null ? null : host.fmt.source(sample.details));
        value("sampled",
            sample == null || sample.sampledAtMs == null ? null : host.fmt.clock(sample.sampledAtMs));
        value("received", sample == null ? null : host.fmt.clock(sample.receivedAtMs));
        switch (host.runtime.indoorState()) {
            case AWAITING_BUILDING:
                value("indoor", s(pv_indoor_waiting));
                break;
            case REQUESTED:
                value("indoor", s(pv_indoor_requested));
                break;
            case DECLINED:
                value("indoor", s(pv_indoor_declined));
                break;
            default:
                value("indoor", s(pv_off_label));
        }
        value("floor", sample == null ? null : sample.details.floor);
        value("building",
            sample == null                              ? null
                : sample.details.buildingName() != null ? sample.details.buildingName()
                                                        : sample.details.buildingId());
        value("risk",
            sample == null ? null : sample.details.supplement().providerFields.get("mockGnssProbability"));
    }
    private void invoke(Runnable action) {
        if (!host.ready()) {
            host.accessAction();
            return;
        }
        try {
            action.run();
        } catch (LocationProblem ex) {
            error = host.fmt.problem(ex);
            value("state", error);
            if (failureSink != null)
                failureSink.accept(error);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            error = ex.getMessage();
            value("state", error);
            if (failureSink != null)
                failureSink.accept(error);
        }
    }
    void start(Runnable ready) {
        start(ready, null);
    }
    void start(Runnable ready, java.util.function.Consumer<String> failure) {
        failureSink = failure;
        if (watch != null) {
            if (ready != null)
                invoke(ready);
            return;
        }
        if (!host.ready()) {
            if (ready != null)
                host.accessAction();
            return;
        }
        int session = ++generation;
        try {
            watch = host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, new PuntiviaLocation.Listener() {
                public void onFix(LocationFix fix) {
                    if (session != generation)
                        return;
                    sample = fix;
                    error = null;
                    update();
                }
                public void onError(LocationProblem problem) {
                    if (session != generation)
                        return;
                    releaseForeground();
                    failed = true;
                    error = host.fmt.problem(problem);
                    if (failureSink != null)
                        failureSink.accept(error);
                    update();
                }
            });
            boolean[] activated = {false};
            Runnable activate = () -> {
                if (activated[0] || session != generation || watch == null
                    || host.runtime.lastConfiguration() == null)
                    return;
                activated[0] = true;
                if (readiness != null) {
                    readiness.close();
                    readiness = null;
                }
                invoke(() -> {
                    if (tools.page == Page.DIAGNOSTICS) {
                        hotspot = host.runtime.operations.observeHotspot(observation -> {
                            value("network", Integer.toString(observation.providerState));
                            value("networkAt", host.fmt.clock(observation.receivedAtMs));
                        });
                        if (!host.runtime.operations.requestHotspot())
                            value("network", s(pv_diagnostic_not_sent));
                    }
                    if (ready != null)
                        ready.run();
                });
            };
            readiness = host.runtime.observeDiagnostics(activate);
            activate.run();
        } catch (LocationProblem ex) {
            failed = true;
            error = host.fmt.problem(ex);
            if (failureSink != null)
                failureSink.accept(error);
        }
    }
    void remind(GeoPoint point, float radius, java.util.function.Consumer<Double> callback, Runnable started,
        java.util.function.Consumer<String> failure) {
        start(() -> {
            if (reminder != null)
                reminder.close();
            reminder = host.runtime.operations.remind(point, radius, callback);
            started.run();
        }, failure);
    }
    void releaseForeground() {
        generation++;
        if (readiness != null)
            readiness.close();
        if (hotspot != null)
            hotspot.close();
        if (reminder != null)
            reminder.close();
        if (watch != null)
            watch.close();
        readiness = hotspot = reminder = watch = null;
        failed = false;
    }
    void leave() {
        visible = false;
        rows.clear();
        releaseForeground();
    }
    void clear() {
        leave();
        sample = null;
        error = null;
    }
    static GeoPoint parse(String text, CoordinateSystem system) {
        return InspectorCoordinateText.parse(text, system);
    }
    private void attached() {
        LinearLayout group = layout.panel();
        LocationFix fix = sample;
        layout.row(group, "attachedSample", s(pv_latest_map_sample),
            fix == null ? s(pv_no_fix)
                        : host.fmt.point(fix.coordinate) + " · " + host.fmt.clock(fix.receivedAtMs),
            0, null);
        layout.note(s(pv_sample_attached_hint));
        if (fix == null)
            return;
        LocationSupplement extra = fix.details.supplement();
        if (extra == null)
            return;
        fields(pv_attached_address, extra.address);
        if (fix.details.description() != null)
            layout.note(fix.details.description());
        fields(pv_attached_region, extra.region);
        layout.section(pv_attached_places);
        LinearLayout places = layout.panel();
        if (extra.places.isEmpty())
            layout.note(s(pv_field_absent));
        for (LocationSupplement.Place place : extra.places) {
            List<String> parts = new ArrayList<>();
            for (String value : new String[] {place.id, place.tags, place.address})
                if (value != null)
                    parts.add(value);
            layout.row(places, "attachedPlace", place.name == null ? s(pv_field_absent) : place.name,
                android.text.TextUtils.join(" · ", parts), 0, null);
        }
        fields(pv_vendor_fields, extra.providerFields);
        fields(pv_vendor_extras, extra.extras);
    }
    private void fields(int section, Map<String, String> fields) {
        layout.section(section);
        if (fields.isEmpty()) {
            layout.note(s(pv_field_absent));
            return;
        }
        LinearLayout group = layout.panel();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            layout.row(group, "field." + entry.getKey(), entry.getKey(), entry.getValue(), 0, null);
        }
    }
}

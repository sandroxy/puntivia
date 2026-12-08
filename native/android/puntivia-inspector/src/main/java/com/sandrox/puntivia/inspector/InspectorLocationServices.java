package com.sandrox.puntivia.inspector;

import android.view.View;

import android.app.Notification;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorLocationServices {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final List<String> events = new ArrayList<>();
    private LocationFix sample;
    private GeoPoint input;
    private Subscription watch, background, hotspot, reminder;
    private int generation;
    private TextView output;
    private InspectorToolLayout.Row backgroundRow;
    private InspectorToolLayout.Row queryInputRow;
    private int inputSource;
    private static final int[] INPUT_LABELS = {pv_sample_scope, pv_beijing_input, pv_tokyo_input, pv_edit_coordinates};
    private boolean isOpen;
    InspectorLocationServices(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    boolean handles(InspectorTools.Page page) {
        return page == InspectorTools.Page.ATTACHED || page == InspectorTools.Page.QUERIES
                || page == InspectorTools.Page.INDOOR || page == InspectorTools.Page.WEAK
                || page == InspectorTools.Page.COMPONENTS || page == InspectorTools.Page.SERVICES || page == InspectorTools.Page.HOST_SERVICES;
    }
    int title(InspectorTools.Page page) {
        switch (page) {
            case ATTACHED: return pv_attached_result;
            case QUERIES: return pv_position_query;
            case INDOOR:
                return pv_indoor_service;
            case WEAK:
                return pv_offline_location;
            case COMPONENTS:
                return pv_runtime_components;
            case HOST_SERVICES: return pv_host_services;
            default: return pv_provider_services;
        }
    }
    private String s(int id) {
        return host.ui.s(id);
    }
    private void action(LinearLayout group, int name, Runnable command) {
        layout.command(group, host.getResources().getResourceEntryName(name).substring(3), s(name), "", 0, false, () -> invoke(command));
    }
    private void invoke(Runnable command) {
        if (!host.runtime.hasConsent()) { host.accessAction(); return; }
        try { command.run(); }
        catch (LocationProblem error) { record(host.fmt.problem(error)); }
        catch (IllegalArgumentException | IllegalStateException | SecurityException error) { record(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()); }
    }
    private void record(String message) {
        events.add(0, host.fmt.clock(System.currentTimeMillis()) + "   " + message);
        if (events.size() > 12) events.remove(12);
        updateValues();
    }
    private void updateValues() {
        if (!isOpen) return;
        if (output != null) {
            output.setText(events.isEmpty() ? s(pv_none) : android.text.TextUtils.join("\n", events));
            output.setVisibility(View.VISIBLE);
        }
        if (backgroundRow != null) backgroundRow.name.setText(background == null ? pv_open_background : pv_stop_background);
        if (queryInputRow != null) {
            queryInputRow.value(s(INPUT_LABELS[inputSource]));
            GeoPoint point = input != null ? input : sample == null ? null : sample.coordinate;
            queryInputRow.hint(point == null ? s(pv_no_fix) : host.fmt.point(point));
        }
    }
    void render() {
        isOpen = true;
        backgroundRow = null;
        queryInputRow = null;
        output = null;
        LocationFix displayed = host.displayedFix();
        if (watch == null && host.runtime.hasConsent()) sample = displayed;
        if (tools.page == InspectorTools.Page.ATTACHED) { attached(); return; }
        if (tools.page == InspectorTools.Page.INDOOR || tools.page == InspectorTools.Page.COMPONENTS
                || tools.page == InspectorTools.Page.WEAK) {
            evidence();

        } else {
            if (tools.page == InspectorTools.Page.QUERIES) queries();
            else if (tools.page == InspectorTools.Page.HOST_SERVICES) hostServices();
            else services();
        }
        layout.section(pv_events_service);
        output = layout.receipt("", "serviceEvents");
        output.setTag("puntivia.serviceEvents");
        updateValues();
    }
    private boolean ensureWatch() {
        if (watch != null) return true;
        if (!host.ready()) { host.accessAction(); return false; }
        int session = ++generation;
        watch = host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, new PuntiviaLocation.Listener() {
            public void onFix(LocationFix fix) {
                if (session != generation) return;
                sample = fix;
                if (background != null || events.isEmpty()) record(host.fmt.source(fix.details) + " · " + host.fmt.accuracy(fix));
                if (tools.page == InspectorTools.Page.ATTACHED && isOpen) tools.open(tools.page);
            }
            public void onError(LocationProblem problem) {
                if (session != generation) return;
                stopServices(); record(host.fmt.problem(problem));
            }
        });
        updateValues();
        return watch != null;
    }
    private void attached() {
        LinearLayout group = layout.panel();
        LocationFix fix = sample;
        layout.row(group, "attachedSample", s(pv_latest_map_sample), fix == null ? s(pv_no_fix) :
                host.fmt.point(fix.coordinate) + " · " + host.fmt.clock(fix.receivedAtMs), 0, null);
        layout.note(s(pv_sample_attached_hint));
        if (fix == null) return;
        LocationSupplement extra = fix.details.supplement();
        if (extra == null) return;
        fields(pv_attached_address, extra.address);
        if (fix.details.description() != null) layout.note(fix.details.description());
        fields(pv_attached_region, extra.region);
        layout.section(pv_attached_places);
        LinearLayout places = layout.panel();
        if (extra.places.isEmpty()) layout.note(s(pv_field_absent));
        for (LocationSupplement.Place place : extra.places) {
            List<String> parts = new ArrayList<>();
            for (String value : new String[]{place.id, place.tags, place.address}) if (value != null) parts.add(value);
            layout.row(places, "attachedPlace", place.name == null ? s(pv_field_absent) : place.name, android.text.TextUtils.join(" · ", parts), 0, null);
        }
        fields(pv_vendor_fields, extra.providerFields); fields(pv_vendor_extras, extra.extras);
    }
    private void fields(int section, Map<String, String> fields) {
        layout.section(section);
        if (fields.isEmpty()) { layout.note(s(pv_field_absent)); return; }
        LinearLayout group = layout.panel();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            layout.row(group, "field." + entry.getKey(), entry.getKey(), entry.getValue(), 0, null);
        }
    }
    private GeoPoint point() {
        if (input != null) return input;
        if (sample != null) return sample.coordinate;
        throw new LocationProblem("missingInput", "coordinate", "Choose a coordinate or acquire a fix");
    }
    private void choosePoint() {
        layout.menu(s(pv_query_input), new String[]{s(pv_sample_scope), s(pv_beijing_input), s(pv_tokyo_input), s(pv_edit_coordinates)}, new String[]{"sample_scope", "beijing_input", "tokyo_input", "edit_coordinates"}, inputSource, which -> invoke(() -> {
            if (which == 3) {
                layout.form(pv_query_input, new int[]{pv_edit_coordinates}, new String[]{""}, values -> {
                    input = parse(values[0], host.runtime.coordinateSystem); inputSource = which; record(host.fmt.point(input));
                });
                return;
            }
            if (which == 0) { input = null; }
            else if (which == 2) input = new GeoPoint(35.68124, 139.76712, CoordinateSystem.WGS84);
            else input = new GeoPoint(39.90882, 116.39747, CoordinateSystem.GCJ02);
            inputSource = which;
            record(host.fmt.point(point()));
        }));
    }
    private void queries() {
        layout.note(s(pv_operation_client_hint));
        LocationOperations ops = host.runtime.operations;
        layout.gap(layout.page, 14);
        queryInputRow = layout.row(layout.panel(), "query_input", s(pv_query_input), "", R.drawable.pv_down, this::choosePoint);
        layout.gap(layout.page, 10);
        LinearLayout group = layout.panel();
        action(group, pv_coverage_query, () -> record(host.fmt.point(point()) + " · " + s(ops.covers(point()) ? pv_coverage_yes : pv_coverage_no)));
        action(group, pv_project_query, () -> {
            GeoPoint bd = CoordinateTransforms.convert(point(), CoordinateSystem.BD09LL, ops.covers(point()) ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS);
            BaiduMercator.Point metres = BaiduMercator.project(bd);
            record(host.fmt.point(point()) + " → BD-09MC " + Math.round(metres.easting) + ", " + Math.round(metres.northing) + " m");
        });
        action(group, pv_hotspot_query, () -> {
            if (!ensureWatch()) return;
            if (hotspot == null) hotspot = ops.observeHotspot(value -> record(s(pv_hotspot_query) + " · " + value.providerState));
            record(s(pv_request_pending) + " · " + ops.requestHotspot());
        });
        action(group, pv_risk_query, () -> {
            String value = sample == null ? null : sample.details.supplement().providerFields.get("mockGnssProbability");
            record(s(pv_risk_query) + " · " + (value == null ? s(pv_field_absent) : value));
        });
    }
    private void services() {
        layout.note(s(pv_background_task_hint));
        backgroundRow = layout.command(layout.panel(), "backgroundService", s(pv_open_background), "", R.drawable.pv_pulse, false, () -> invoke(() -> {
            if (background != null) { stopServices(); record(s(pv_stop_background)); return; }
            Notification notification = host.locationServiceNotification();
            if (notification == null) { record(s(pv_services_unavailable)); return; }
            if (!ensureWatch()) return;
            try {
                background = host.runtime.operations.startBackground(2268, notification);
                record(s(pv_open_background));
            } catch (RuntimeException error) { stopServices(); throw error; }
        }));
    }
    private void hostServices() {
        LocationOperations ops = host.runtime.operations;
        LinearLayout group = layout.panel();
        action(group, pv_wifi_settings, () -> host.startActivity(LocationOperations.wifiSettings()));
        action(group, pv_alert_location, () -> {
            if (reminder != null) { reminder.close(); reminder = null; record(s(pv_stop)); return; }
            layout.form(pv_alert_location, new int[]{pv_edit_coordinates, pv_radius_metres}, new String[]{coordinateText(), ""}, values -> {
                GeoPoint center = parse(values[0], host.runtime.coordinateSystem);
                if (!ensureWatch()) return;
                reminder = ops.remind(center, Float.parseFloat(values[1]), distance -> record(s(pv_alert_location) + " · " + Math.round(distance) + " m"));
                record(s(pv_request_pending));
            });
        });
        action(group, pv_web_assistant, () -> { if (ensureWatch()) InspectorWebLocation.show(host, ops, this::record); });
    }
    private void evidence() {
        LinearLayout box = layout.panel();
        if (tools.page == InspectorTools.Page.WEAK) {
            action(box, pv_stored_read, () -> {
                if (!ensureWatch()) return;
                LocationOperations.StoredPosition last = host.runtime.operations.readLastPosition();
                record
                (last == null ? s(pv_none)
                              : host.fmt.point(last.coordinate) + " · " + s(pv_received) + " "
                                        + host.fmt.clock(last.readAtMs) + " · " + s(pv_sampled) + " "
                                        + (last.sampledAtMs == null ? s(pv_unknown)
                                                                    : host.fmt.clock(last.sampledAtMs)));
            });
            layout.note(s(pv_operation_client_hint));
            action(box, pv_request_offline, () -> {
                if (ensureWatch()) record(s(pv_request_offline) + " · " + host.runtime.operations.requestOffline());
            });
            return;
        }
        layout.row(box, "locationComponent", s(pv_component_build), "", 0, null).value("Location_All 9.7.0");
        action(box, pv_version_read, () -> record(host.runtime.operations.sdkVersion()));
        if (tools.page == InspectorTools.Page.INDOOR) {
            ProviderObservation raw = host.runtime.lastCallback();
            layout.row(box, "indoorMode", s(pv_indoor_mode), "", 0, null).value(host.runtime.indoorState().name());
            layout.row(box, "deviceFloor", s(pv_device_floor), "", 0, null)
                    .value(raw == null || raw.floor == null ? s(pv_unknown) : raw.floor);
            layout.row(box, "coveredBuilding", s(pv_capability_building), "", 0, null)
                    .value(raw == null || raw.coveredBuildingId == null ? s(pv_no_indoor_evidence)
                                                                        : raw.coveredBuildingId);
        }
    }
    private String coordinateText() { return sample == null ? "" : InspectorCoordinateText.format(sample.coordinate); }
    static GeoPoint parse(String text, CoordinateSystem system) { return InspectorCoordinateText.parse(text, system); }
    private void stopServices() {
        ++generation;
        if (background != null) background.close();
        if (hotspot != null) hotspot.close();
        if (reminder != null) reminder.close();
        if (watch != null) watch.close();
        background = hotspot = reminder = watch = null;
    }
    void releaseForeground() { if (background == null) stopServices(); }
    void leave() {
        isOpen = false;
        output = null;
        stopServices(); events.clear(); input = null;
    }
    void clear() {
        boolean visible = isOpen && handles(tools.page);
        leave();
        sample = null;
        if (visible) tools.open(tools.page);
    }
}

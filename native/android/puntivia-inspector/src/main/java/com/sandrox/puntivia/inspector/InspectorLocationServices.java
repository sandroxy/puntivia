package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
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
    private GeofenceMonitor fences;
    private int generation;
    private TextView output;
    private LinearLayout registered;
    private InspectorToolLayout.Row watchRow, backgroundRow;
    private String fenceRequest, fenceId;
    private int shape;
    private android.widget.EditText[] fenceInputs;
    private boolean isOpen;
    InspectorLocationServices(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    boolean fenceFlow(InspectorTools.Page page) {
        return page == InspectorTools.Page.FENCES || page == InspectorTools.Page.FENCE_CREATE
                || page == InspectorTools.Page.FENCE_DETAIL;
    }
    boolean handles(InspectorTools.Page page) {
        return page == InspectorTools.Page.ATTACHED || page == InspectorTools.Page.QUERIES || fenceFlow(page)
                || page == InspectorTools.Page.INDOOR || page == InspectorTools.Page.WEAK
                || page == InspectorTools.Page.COMPONENTS || page == InspectorTools.Page.SERVICES;
    }
    int title(InspectorTools.Page page) {
        switch (page) {
            case ATTACHED: return pv_attached_result;
            case QUERIES: return pv_position_query;
            case FENCES: return pv_fence_monitor;
            case FENCE_CREATE:
                return pv_fence_create;
            case FENCE_DETAIL:
                return pv_fence_detail;
            case INDOOR:
                return pv_indoor_service;
            case WEAK:
                return pv_offline_location;
            case COMPONENTS:
                return pv_runtime_components;
            default: return pv_provider_services;
        }
    }
    private String s(int id) {
        return host.ui.s(id);
    }
    void menu() {
        ProviderObservation raw = host.runtime.lastCallback();
        layout.section(pv_recent_observation);
        LinearLayout summary = layout.panel();
        summary.setBackground(host.ui.shape(host.ui.dock, 15, false));
        layout.pad(summary, 16, 14);
        summary.addView(layout.text(s(pv_recent_observation), 12, host.ui.dockText, false));
        LinearLayout value = host.ui.row();
        layout.flexible(value,
                layout.text(raw == null ? s(pv_wait_for_sample) : host.fmt.eventName(raw.outcome), 21, host.ui.dockText,
                        true));
        if (raw != null && raw.accuracyMeters != null)
            value.addView(layout.text(Math.round(raw.accuracyMeters) + " m", 25, host.ui.dockText, false));
        summary.addView(value);
        summary.addView(layout.text(
                raw == null ? s(pv_no_observation) : host.fmt.clock(raw.receivedAtMs), 12, host.ui.dockText, false));
        layout.section(pv_location_checks);
        LinearLayout queries = layout.panel();
        layout.row(queries, "locationCallback", s(pv_provider_result), s(pv_hint_callback_android),
                R.drawable.pv_chevron, tools::openCallbacks);
        links(queries, InspectorTools.Page.ATTACHED, InspectorTools.Page.QUERIES);
        layout.section(pv_service_checks);
        links(layout.panel(), InspectorTools.Page.FENCES, InspectorTools.Page.SERVICES, InspectorTools.Page.INDOOR,
                InspectorTools.Page.WEAK, InspectorTools.Page.COMPONENTS);
        layout.section(pv_config_observations);
        layout.row(layout.panel(), "settings", s(pv_settings_title), "", R.drawable.pv_chevron, tools::openSettings);
    }
    private void links(LinearLayout group, InspectorTools.Page... pages) {
        for (InspectorTools.Page page : pages) {
            int title = title(page);
            int hint;
            switch (page) {
                case ATTACHED:
                    hint = pv_hint_attached;
                    break;
                case QUERIES:
                    hint = pv_hint_query;
                    break;
                case FENCES:
                    hint = pv_hint_fence;
                    break;
                case SERVICES:
                    hint = pv_hint_service;
                    break;
                case INDOOR:
                    hint = pv_hint_indoor;
                    break;
                case COMPONENTS:
                    hint = pv_hint_component;
                    break;
                default:
                    hint = 0;
            }
            layout.row(group, host.getResources().getResourceEntryName(title).substring(3), s(title),
                    hint == 0 ? "" : s(hint), R.drawable.pv_chevron, () -> tools.open(page));
        }
    }
    private void action(LinearLayout group, int name, Runnable command) {
        layout.row(group, host.getResources().getResourceEntryName(name).substring(3), s(name), "", R.drawable.pv_chevron, () -> invoke(command));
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
        if (output != null) output.setText(events.isEmpty() ? s(pv_none) : android.text.TextUtils.join("\n", events));
        if (watchRow != null) watchRow.name.setText(watch == null ? pv_active_client : pv_stop_client);
        if (backgroundRow != null) backgroundRow.name.setText(background == null ? pv_open_background : pv_stop_background);
        if (tools.page == InspectorTools.Page.FENCES) updateFences();
    }
    void render() {
        isOpen = true;
        watchRow = backgroundRow = null;
        output = null; registered = null;
        LocationFix displayed = host.displayedFix();
        if (sample == null && host.runtime.hasConsent()) sample = displayed;
        if (tools.page == InspectorTools.Page.ATTACHED) { attached(); return; }
        if (tools.page == InspectorTools.Page.FENCE_CREATE) {
            createFence(shape);
            return;
        }
        if (tools.page == InspectorTools.Page.FENCE_DETAIL) {
            detail();
        } else if (tools.page == InspectorTools.Page.INDOOR || tools.page == InspectorTools.Page.COMPONENTS
                || tools.page == InspectorTools.Page.WEAK) {
            evidence();
        } else if (tools.page == InspectorTools.Page.FENCES) {
            fencePage();
        } else {
            LinearLayout controls = layout.panel();
            watchRow = layout.row(controls, "active_client", s(pv_active_client), s(pv_operating_hint), R.drawable.pv_pulse, () -> invoke(this::toggleWatch));
            if (tools.page == InspectorTools.Page.QUERIES) queries(); else services();
        }
        layout.section(pv_events_service);
        output = layout.note("");
        output.setTag("puntivia.serviceEvents");
        updateValues();
    }
    private void toggleWatch() {
        if (watch != null) { stopServices(); updateValues(); return; }
        if (!host.ready()) { host.accessAction(); return; }
        int session = ++generation;
        watch = host.runtime.watch(90000, new PuntiviaLocation.Listener() {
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
    }
    private void attached() {
        LinearLayout group = layout.panel();
        watchRow = layout.row(group, "active_client", s(watch == null ? pv_active_client : pv_stop_client), "", R.drawable.pv_locate, () -> invoke(this::toggleWatch));
        LocationFix fix = sample;
        layout.row(group, "attachedSample", s(pv_sample_input), fix == null ? s(pv_no_fix) :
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
        new AlertDialog.Builder(host).setTitle(pv_query_input).setItems(new String[]{s(pv_sample_scope), s(pv_beijing_input), s(pv_tokyo_input), s(pv_edit_coordinates)}, (dialog, which) -> invoke(() -> {
            if (which == 3) {
                layout.form(title(tools.page), new int[]{pv_edit_coordinates}, new String[]{""}, values -> {
                    input = parse(values[0], host.runtime.coordinateSystem); record(host.fmt.point(input));
                });
                return;
            }
            if (which == 0) { input = null; }
            else if (which == 2) input = new GeoPoint(35.68124, 139.76712, CoordinateSystem.WGS84);
            else input = new GeoPoint(39.90882, 116.39747, CoordinateSystem.GCJ02);
            record(host.fmt.point(point()));
        })).show();
    }
    private void queries() {
        LocationOperations ops = host.runtime.operations;
        layout.section(pv_query_input);
        LinearLayout group = layout.panel();
        action(group, pv_query_input, this::choosePoint);
        action(group, pv_coverage_query, () -> record(host.fmt.point(point()) + " · " + s(ops.covers(point()) ? pv_coverage_yes : pv_coverage_no)));
        action(group, pv_convert_query, () -> {
            GeoPoint from = point();
            CoordinateSystem to = from.coordinateSystem == CoordinateSystem.BD09LL ? CoordinateSystem.GCJ02 : CoordinateSystem.BD09LL;
            record(host.fmt.point(from) + " → " + host.fmt.point(ops.convert(from, to)));
        });
        action(group, pv_project_query, () -> {
            LocationOperations.MercatorPoint metres = ops.project(point());
            record(host.fmt.point(point()) + " → BD-09MC " + Math.round(metres.easting) + ", " + Math.round(metres.northing) + " m");
        });
        action(group, pv_hotspot_query, () -> {
            if (hotspot == null) hotspot = ops.observeHotspot(value -> record(s(pv_hotspot_query) + " · " + value.providerState));
            record(s(pv_request_pending) + " · " + ops.requestHotspot());
        });
        action(group, pv_risk_query, () -> {
            String value = sample == null ? null : sample.details.supplement().providerFields.get("mockGnssProbability");
            record(s(pv_risk_query) + " · " + (value == null ? s(pv_field_absent) : value));
        });
    }
    private void services() {
        LocationOperations ops = host.runtime.operations;
        layout.section(pv_provider_services);
        LinearLayout group = layout.panel();
        backgroundRow = layout.row(group, "backgroundService", s(pv_open_background), "", R.drawable.pv_pulse, () -> invoke(() -> {
            if (background != null) { background.close(); background = null; record(s(pv_stop_background)); return; }
            if (watch == null) throw new LocationProblem("noActiveWatch", "background", s(pv_operating_hint));
            Notification notification = host.locationServiceNotification();
            if (notification == null) { record(s(pv_services_unavailable)); return; }
            background = ops.startBackground(2268, notification);
            record(s(pv_open_background));
        }));
        action(group, pv_stored_read, () -> {
            LocationOperations.StoredPosition last = ops.readLastPosition();
            record(last == null ? s(pv_none) : host.fmt.point(last.coordinate) + " · " + s(pv_stored_read) + " " +
                    host.fmt.clock(last.readAtMs) + " · " + s(pv_sampled) + " " + (last.sampledAtMs == null ? s(pv_field_absent) : host.fmt.clock(last.sampledAtMs)));
        });
        action(group, pv_request_offline, () -> record(s(pv_request_offline) + " · " + ops.requestOffline()));
        action(group, pv_version_read, () -> record(ops.sdkVersion()));
        action(group, pv_wifi_settings, () -> host.startActivity(LocationOperations.wifiSettings()));
        action(group, pv_alert_location, () -> {
            if (reminder != null) { reminder.close(); reminder = null; record(s(pv_stop)); return; }
            layout.form(title(tools.page), new int[]{pv_edit_coordinates, pv_radius_metres}, new String[]{coordinateText(), ""}, values -> {
                GeoPoint center = parse(values[0], host.runtime.coordinateSystem);
                reminder = ops.remind(center, Float.parseFloat(values[1]), distance -> record(s(pv_alert_location) + " · " + Math.round(distance) + " m"));
                record(s(pv_request_pending));
            });
        });
        action(group, pv_web_assistant, () -> InspectorWebLocation.show(host, ops, this::record));
    }
    private void evidence() {
        LinearLayout box = layout.panel();
        if (tools.page == InspectorTools.Page.WEAK) {
            action(box, pv_stored_read, () -> {
                LocationOperations.StoredPosition last = host.runtime.operations.readLastPosition();
                record
                (last == null ? s(pv_none)
                              : host.fmt.point(last.coordinate) + " · " + s(pv_received) + " "
                                        + host.fmt.clock(last.readAtMs) + " · " + s(pv_sampled) + " "
                                        + (last.sampledAtMs == null ? s(pv_unknown)
                                                                    : host.fmt.clock(last.sampledAtMs)));
            });
            action(box, pv_request_offline,
                    () -> record(s(pv_request_offline) + " · " + host.runtime.operations.requestOffline()));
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
    private void fencePage() {
        LinearLayout group = layout.panel();
        action(group, fences == null ? pv_open_monitor : pv_close_monitor, () -> {
            if (fences == null) {
                fences = host.runtime.openGeofences(event -> {
                    record
                    (event.stage + " · " + Objects.toString(event.label, "") + " · "
                            + (event.fenceId == null ? event.requestId : event.fenceId)
                            + (event.providerStatus == null ? "" : " · " + event.providerStatus)
                            + (event.errorCode == null ? "" : " · " + event.errorCode));
                    if (tools.page == InspectorTools.Page.FENCE_CREATE && event.stage == GeofenceMonitor.Stage.CREATED
                            && event.fenceId != null && Objects.equals(fenceRequest, event.requestId)) {
                        fenceId = event.fenceId;
                        tools.replace(InspectorTools.Page.FENCE_DETAIL);
                    }
                });
                record(s(pv_open_monitor));
            } else { fences.close(); fences = null; record(s(pv_close_monitor)); }
            tools.open(tools.page);
        });
        if (fences != null) {
            action(group, pv_actions_fences, () -> { fences.setActions(GeofenceMonitor.Actions.ALL); record(s(pv_actions_fences)); });
            for (int shape : new int[]{pv_circle_fence, pv_polygon_fence, pv_city_fence, pv_nearby_fence, pv_district_fence}) {
                action(group, shape, () -> {
                    this.shape = shape;
                    fenceRequest = null;
                    tools.open(InspectorTools.Page.FENCE_CREATE);
                });
            }
        }
        layout.section(pv_list_fences);
        registered = layout.panel();
    }
    private void updateFences() {
        if (registered == null) return;
        registered.removeAllViews();
        List<GeofenceMonitor.Fence> values = fences == null ? Collections.emptyList() : fences.fences();
        if (values.isEmpty()) layout.row(registered, "fenceCount", s(pv_none), "", 0, null);
        for (GeofenceMonitor.Fence value : values) {
            layout.row(registered, "fence." + value.id, value.label, value.id, R.drawable.pv_chevron, () -> {
                fenceId = value.id;
                tools.open(InspectorTools.Page.FENCE_DETAIL);
            });
        }
    }
    private void detail() {
        if (fences == null)
            return;
        for (GeofenceMonitor.Fence value : fences.fences())
            if (value.id.equals(fenceId)) {
                LinearLayout panel = layout.panel();
                layout.row(panel, "fenceIdentity", value.label, value.id, 0, null)
                        .value(Integer.toString(value.providerType));
                layout.row(panel, "fenceStatus", s(pv_fence_status), "", 0, null)
                        .value(Integer.toString(value.providerStatus));
                layout.button(layout.page, pv_remove_fence, "removeFence", R.drawable.pv_stop,
                        ()
                                -> new AlertDialog.Builder(host.ui.context)
                                        .setTitle(s(pv_remove_confirm))
                                        .setMessage(value.label + " · " + value.id)
                                        .setNegativeButton(android.R.string.cancel, null)
                                        .setPositiveButton(s(pv_remove_fence), (d, w) -> invoke(() -> {
                                            if (fences.remove(value.id)) {
                                                record
                                                (s(pv_remove_fence) + " · " + value.id);
                                                tools.back();
                                            }
                                        }))
                                        .show(),
                        false);
                return;
            }
        layout.note(s(pv_none));
    }
    private String coordinateText() { return sample == null ? "" : sample.coordinate.latitude + "," + sample.coordinate.longitude; }
    static GeoPoint parse(String text, CoordinateSystem system) {
        String[] parts = text.trim().split(",", -1);
        if (parts.length != 2) throw new IllegalArgumentException("latitude, longitude");
        return new GeoPoint(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()), system);
    }
    private void createFence(int shape) {
        int[] names = shape == pv_circle_fence ? new int[]{pv_fence_name, pv_edit_coordinates, pv_radius_metres}
                : shape == pv_polygon_fence ? new int[]{pv_fence_name, pv_vertices}
                : shape == pv_district_fence ? new int[]{pv_fence_name, pv_name_district}
                : shape == pv_city_fence ? new int[]{pv_fence_name, pv_keyword_input, pv_category_input, pv_city_input, pv_count_input}
                : new int[]{pv_fence_name, pv_keyword_input, pv_category_input, pv_edit_coordinates, pv_radius_metres, pv_count_input};
        String[] initial = new String[names.length];
        for (int i = 0; i < names.length; i++) initial[i] = names[i] == pv_edit_coordinates ? coordinateText() : names[i] == pv_count_input ? "1" : "";
        LinearLayout panel = layout.panel();
        fenceInputs = new android.widget.EditText[names.length];
        for (int i = 0; i < names.length; i++) {
            android.widget.EditText field = new android.widget.EditText(host.ui.context);
            field.setHint(s(names[i]));
            field.setText(initial[i]);
            field.setSingleLine(names[i] != pv_vertices);
            field.setTag("puntivia.fenceInput." + i);
            field.setMinHeight(host.ui.dp(48));
            field.setTextSize(15);
            panel.addView(field);
            fenceInputs[i] = field;
        }
        output = layout.note("");
        output.setTag("puntivia.serviceEvents");
        layout.button(host.ui.shelf, pv_fence_create, "submitFence", R.drawable.pv_pin,
                ()
                        -> invoke(() -> {
                    String[] v = new String[fenceInputs.length];
                    for (int i = 0; i < v.length; i++) v[i] = fenceInputs[i].getText().toString().trim();
                    CoordinateSystem crs = host.runtime.coordinateSystem;
                    if (shape == pv_circle_fence)
                        fenceRequest = fences.circle(v[0], parse(v[1], crs), Float.parseFloat(v[2]));
                    else if (shape == pv_polygon_fence) {
                        List<GeoPoint> points = new ArrayList<>();
                        for (String line : v[1].split("\n")) points.add(parse(line, crs));
                        fenceRequest = fences.polygon(v[0], points);
                    } else if (shape == pv_district_fence)
                        fenceRequest = fences.district(v[0], v[1]);
                    else if (shape == pv_city_fence)
                        fenceRequest = fences.placesInCity(v[0], v[1], v[2], v[3], Integer.parseInt(v[4]));
                    else
                        fenceRequest = fences.nearbyPlaces(
                                v[0], v[1], v[2], parse(v[3], crs), Float.parseFloat(v[4]), Integer.parseInt(v[5]));
                    record
                    (s(pv_request_pending) + " · " + fenceRequest);
                }),
                false);
    }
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
        output = null; registered = null;
        if (fences != null) { fences.close(); fences = null; }
        stopServices(); events.clear(); input = null;
    }
    void clear() {
        boolean visible = isOpen && handles(tools.page);
        leave();
        sample = null;
        if (visible) tools.open(tools.page);
    }
}

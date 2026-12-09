package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

import android.widget.LinearLayout;
import com.sandrox.puntivia.location.*;
import java.util.*;

/** Active-client services for reference samples and read-only location details. */
final class InspectorLocationServices {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private LocationFix sample;
    private Subscription watch, readiness, reminder;
    private int generation;
    private java.util.function.Consumer<String> failureSink;
    InspectorLocationServices(
        PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
    }
    boolean handles(Page page) {
        return page == Page.ATTACHED || page == Page.COMPONENTS;
    }
    int title(Page page) {
        return page == Page.ATTACHED   ? pv_attached_result
                                       : pv_runtime_components;
    }
    private String s(int id) {
        return host.ui.s(id);
    }
    void render() {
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
    }
    private void invoke(Runnable action) {
        if (!host.ready()) {
            host.accessAction();
            return;
        }
        try {
            action.run();
        } catch (LocationProblem ex) {
            String error = host.fmt.problem(ex);
            if (failureSink != null)
                failureSink.accept(error);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            String error = ex.getMessage();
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
                }
                public void onError(LocationProblem problem) {
                    if (session != generation)
                        return;
                    releaseForeground();
                    String error = host.fmt.problem(problem);
                    if (failureSink != null)
                        failureSink.accept(error);
                }
            });
            boolean[] activated = {false};
            Runnable activate = () -> {
                if (activated[0] || session != generation || watch == null
                    || watch.configuration() == null)
                    return;
                activated[0] = true;
                if (readiness != null) {
                    readiness.close();
                    readiness = null;
                }
                invoke(() -> {
                    if (ready != null)
                        ready.run();
                });
            };
            readiness = host.runtime.observeDiagnostics(activate);
            activate.run();
        } catch (LocationProblem ex) {
            String error = host.fmt.problem(ex);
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
        if (reminder != null)
            reminder.close();
        if (watch != null)
            watch.close();
        readiness = reminder = watch = null;
    }
    void leave() {
        releaseForeground();
    }
    void clear() {
        leave();
        sample = null;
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
        layout.section(pv_location_details);
        LinearLayout details = layout.panel();
        layout.row(details, "attached.floor", s(pv_device_floor), "", 0, null).value(fix.details.floor == null ? s(pv_field_absent) : fix.details.floor);
        String building = fix.details.buildingName() == null ? fix.details.buildingId() : fix.details.buildingName();
        layout.row(details, "attached.building", s(pv_capability_building), building == null ? s(pv_field_absent) : building, 0, null);
        layout.row(details, "attached.risk", s(pv_location_mock_risk), "mockGnssProbability", 0, null)
            .value(extra.providerFields.getOrDefault("mockGnssProbability", s(pv_field_absent)));
        layout.gap(layout.page, 8);
        layout.note(s(pv_location_risk_hint));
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
        Map<String, String> providerFields = new LinkedHashMap<>(extra.providerFields);
        providerFields.remove("mockGnssProbability");
        fields(pv_vendor_fields, providerFields);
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

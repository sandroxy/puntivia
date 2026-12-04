package com.sandrox.puntivia.inspector;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** One map configuration page; settings operate on the existing shared map surface. */
final class InspectorMapSettings {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private TextView error;
    private LinearLayout indoor;
    private static final int[] LAYERS = {pv_map_scroll, pv_map_zoom, pv_map_rotate, pv_map_tilt, pv_map_compass,
        pv_map_scale, pv_map_buildings, pv_map_traffic, pv_map_places, pv_map_indoor};
    InspectorMapSettings(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    private String s(int key) { return layout.u.s(key); }
    private InspectorMapPreferences preferences() { return host.mapPreferences; }
    void render() {
        layout.secondary(pv_restore_preferred, "resetMapPreferences", this::restorePreferred);
        error = layout.note(""); error.setTextColor(host.ui.bad); error.setVisibility(View.GONE);
        layout.section(pv_map_startup);
        LinearLayout startup = layout.panel();
        editRow(startup, InspectorMapSettingsEditor.Field.ZOOM, pv_default_zoom, zoomLabel());
        editRow(startup, InspectorMapSettingsEditor.Field.CENTER, pv_initial_center, centerLabel());
        layout.section(pv_map_display);
        LinearLayout display = layout.panel();
        editRow(display, InspectorMapSettingsEditor.Field.BASEMAP, pv_basemap_choice, s(preferences().satellite() ? pv_base_satellite : pv_base_standard));
        toggles(display, MapLayers.Option.BUILDINGS, MapLayers.Option.PLACES, MapLayers.Option.TRAFFIC);
        layout.section(pv_map_gestures);
        toggles(layout.panel(), MapLayers.Option.SCROLL, MapLayers.Option.ZOOM, MapLayers.Option.ROTATE, MapLayers.Option.TILT);
        layout.section(pv_map_controls);
        toggles(layout.panel(), MapLayers.Option.SCALE, MapLayers.Option.COMPASS);
        layout.section(pv_map_indoor);
        indoor = layout.panel(); run(this::renderIndoor);
    }
    private String zoomLabel() { return new java.text.DecimalFormat("0.##").format(preferences().zoom()); }
    private void restorePreferred() {
        boolean unchanged = preferences().matchesPreferred();
        if (run(() -> { preferences().restore(host.currentMap()); host.mapPreferencesDidChange(); })) {
            tools.refresh();
            host.notification.show(layout.surface.navigation, unchanged ? InspectorNotification.Kind.INFO : InspectorNotification.Kind.SUCCESS,
                s(unchanged ? pv_preferences_unchanged : pv_preferences_restored));
        } else host.notification.show(layout.surface.navigation, InspectorNotification.Kind.ERROR, s(pv_preferences_restore_failed));
    }
    private String centerLabel() {
        try { GeoPoint point = preferences().center(); return point == null ? s(pv_center_unspecified) : host.fmt.point(point); }
        catch (LocationProblem problem) { return s(pv_invalid_viewport); }
    }
    private void editRow(LinearLayout group, InspectorMapSettingsEditor.Field field, int title, String value) {
        InspectorToolLayout.Row row = layout.row(group, "map." + field.id, s(title), "", R.drawable.pv_down, () -> {
            new InspectorMapSettingsEditor(host, layout, field, () -> {
                InspectorToolLayout.Row changed = rows.get(field);
                if (field == InspectorMapSettingsEditor.Field.ZOOM) changed.value(zoomLabel());
                else if (field == InspectorMapSettingsEditor.Field.CENTER) changed.value(centerLabel());
                else if (field == InspectorMapSettingsEditor.Field.BASEMAP) changed.value(s(preferences().satellite() ? pv_base_satellite : pv_base_standard));
                else run(this::renderIndoor);
            }).show();
        });
        row.value(value); rows.put(field, row);
    }
    private final java.util.EnumMap<InspectorMapSettingsEditor.Field, InspectorToolLayout.Row> rows =
        new java.util.EnumMap<>(InspectorMapSettingsEditor.Field.class);
    private void toggles(LinearLayout group, MapLayers.Option... options) {
        for (MapLayers.Option option : options) {
            String hint = option == MapLayers.Option.COMPASS ? s(pv_native_compass_hint) : "";
            android.widget.Switch[] control = new android.widget.Switch[1];
            boolean[] restoring = {false};
            // These are submitted preferences, not invented readback for SDK options without getters.
            control[0] = layout.toggle(group, s(option == MapLayers.Option.INDOOR ? pv_show_indoor_map : LAYERS[option.ordinal()]), hint,
                "map_" + option.name().toLowerCase(java.util.Locale.ROOT), preferences().enabled(option), next -> {
                if (restoring[0]) return;
                if (!run(() -> {
                    preferences().setLayer(option, next, host.currentMap());
                    if (option == MapLayers.Option.INDOOR) renderIndoor();
                })) {
                    restoring[0] = true; control[0].setChecked(preferences().enabled(option)); restoring[0] = false;
                }
            });
        }
    }
    private void renderIndoor() {
        indoor.removeAllViews(); toggles(indoor, MapLayers.Option.INDOOR);
        if (!preferences().enabled(MapLayers.Option.INDOOR)) return;
        MapLayers.IndoorFloor floor = host.currentMap() == null ? null : host.currentMap().layers.indoorFloor();
        if (floor != null && !floor.availableFloors.isEmpty())
            editRow(indoor, InspectorMapSettingsEditor.Field.FLOOR, pv_shown_floor, floor.displayedFloor == null ? s(pv_unknown) : floor.displayedFloor);
        else layout.row(indoor, "map.noFloor", s(pv_indoor_no_floor), s(pv_indoor_map_hint), 0, null);
    }
    private boolean run(Runnable action) {
        try { action.run(); error.setVisibility(View.GONE); return true; }
        catch (LocationProblem problem) { error.setText(host.fmt.problem(problem)); error.setVisibility(View.VISIBLE); return false; }
    }
}

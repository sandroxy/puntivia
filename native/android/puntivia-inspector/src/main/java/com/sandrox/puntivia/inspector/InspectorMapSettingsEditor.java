package com.sandrox.puntivia.inspector;

import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Each sheet edits a local value and persists only after successful validation and confirmation. */
final class InspectorMapSettingsEditor {
    enum Field {
        ZOOM("zoom"), CENTER("center"), BASEMAP("basemap"), FLOOR("floor");
        final String id; Field(String id) { this.id = id; }
    }
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final Field field;
    private final InspectorSheet sheet;
    private final Runnable confirmed;
    private final TextView error;
    private InspectorInputField zoom, latitude, longitude;
    private boolean specified, satellite;
    private String selectedFloor;
    private MapLayers.IndoorFloor floor;
    InspectorMapSettingsEditor(PuntiviaInspectorActivity host, InspectorToolLayout layout, Field field, Runnable confirmed) {
        this.host = host; this.layout = layout; this.field = field; this.confirmed = confirmed;
        int title = field == Field.ZOOM ? pv_default_zoom : field == Field.CENTER ? pv_initial_center : field == Field.BASEMAP ? pv_basemap_choice : pv_shown_floor;
        sheet = new InspectorSheet(host.ui, s(title));
        if (field == Field.ZOOM) {
            zoom = input(sheet.content, pv_camera_zoom, "map.zoomInput", Float.toString(host.mapPreferences.zoom()));
            zoom.withoutLabel(); note(pv_default_zoom_hint);
        } else if (field == Field.CENTER) {
            specified = host.mapPreferences.hasCenter();
            LinearLayout coordinates = host.ui.column(); coordinates.setPadding(0, host.ui.dp(12), 0, 0);
            sheet.content.addView(new InspectorChoiceOptions(layout, new String[]{s(pv_center_unspecified), s(pv_specify_center)},
                new String[]{"map.center.none", "map.center.specified"}, null, specified ? 1 : 0, index -> {
                    specified = index == 1; coordinates.setVisibility(specified ? View.VISIBLE : View.GONE);
                }));
            GeoPoint point = null; String warning = "";
            try {
                point = host.mapPreferences.startupCenter(host.runtime);
            } catch (LocationProblem problem) { warning = s(pv_startup_center_context); }
            latitude = input(coordinates, pv_latitude, "map.latitude", point == null ? "" : Double.toString(point.latitude));
            longitude = input(coordinates, pv_longitude, "map.longitude", point == null ? "" : Double.toString(point.longitude));
            TextView coordinateHint = layout.text(s(pv_center_coordinate_hint) + " " + host.runtime.coordinateSystem.name(), 12, host.ui.sub, false);
            coordinates.addView(coordinateHint);
            coordinates.setVisibility(specified ? View.VISIBLE : View.GONE); sheet.content.addView(coordinates);
            if (!warning.isEmpty()) sheet.content.addView(layout.text(warning, 12, host.ui.bad, false));
            note(pv_startup_center_hint);
        } else if (field == Field.BASEMAP) {
            satellite = host.mapPreferences.satellite();
            sheet.content.addView(new InspectorChoiceOptions(layout, new String[]{s(pv_base_standard), s(pv_base_satellite)},
                new String[]{"basemap.standard", "basemap.satellite"}, null, satellite ? 1 : 0, index -> satellite = index == 1));
        } else {
            floor = host.currentMap() == null ? null : host.currentMap().layers.indoorFloor();
            if (floor == null || floor.availableFloors.isEmpty()) note(pv_indoor_no_floor);
            else {
                selectedFloor = floor.displayedFloor;
                String[] names = floor.availableFloors.toArray(new String[0]); String[] ids = new String[names.length];
                for (int i = 0; i < names.length; i++) ids[i] = "floor." + names[i];
                sheet.content.addView(new InspectorChoiceOptions(layout, names, ids, null, floor.availableFloors.indexOf(selectedFloor), index -> selectedFloor = names[index]));
            }
        }
        error = layout.text("", 12, host.ui.bad, false); error.setVisibility(View.GONE); sheet.content.addView(error);
        sheet.confirmAction(this::confirm);
    }
    void show() { sheet.show(); }
    private String s(int key) { return host.ui.s(key); }
    private InspectorInputField input(LinearLayout group, int title, String id, String value) {
        if (group.getChildCount() > 0) layout.gap(group, 12);
        InspectorInputField input = InspectorInputField.named(host.ui, title);
        input.edit.setTag("puntivia." + id); input.edit.setText(value); group.addView(input);
        return input;
    }
    private void note(int key) {
        TextView text = layout.text(s(key), 12, host.ui.sub, false);
        text.setPadding(0, host.ui.dp(8), 0, host.ui.dp(8)); sheet.content.addView(text);
    }
    private String raw(InspectorInputField input) { return input.edit.getText().toString().trim(); }
    private void confirm() {
        try {
            if (field == Field.ZOOM) {
                if (!zoom.validate()) return;
                host.mapPreferences.setZoom(Float.parseFloat(raw(zoom)));
            } else if (field == Field.CENTER) {
                if (specified) {
                    if (!(latitude.validate() & longitude.validate())) return;
                    host.mapPreferences.setCenter(host.runtime.mapPoint(Double.parseDouble(raw(latitude)), Double.parseDouble(raw(longitude))));
                } else host.mapPreferences.setCenter(null);
            } else if (field == Field.BASEMAP) host.mapPreferences.setSatellite(satellite, host.currentMap());
            else {
                if (host.currentMap() == null || floor == null || selectedFloor == null) { fail(s(pv_indoor_no_floor)); return; }
                String result = host.currentMap().layers.switchFloor(floor.buildingId, selectedFloor);
                if (!result.equals("SWITCH_OK")) {
                    int message = result.equals("FOCUSED_ID_ERROR") ? pv_floor_not_focused
                        : result.equals("FLOOR_OVERLFLOW") ? pv_floor_not_found : pv_floor_switch_failed;
                    fail(s(message) + " · " + result); return;
                }
            }
            host.mapPreferencesDidChange(); confirmed.run(); sheet.dialog.dismiss();
        } catch (LocationProblem problem) { fail(host.fmt.problem(problem)); }
        catch (IllegalArgumentException problem) { fail(s(pv_invalid_viewport)); }
    }
    private void fail(String message) { error.setText(message); error.setVisibility(View.VISIBLE); }
}

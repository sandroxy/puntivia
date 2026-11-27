package com.sandrox.puntivia.inspector;

import android.text.InputType;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorPolicies {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private GeoPoint center;
    private Float zoom;
    private boolean customCenter, customZoom, customRadius;
    private final String[] fields = {"", "", "", ""};

    InspectorPolicies(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
    }
    void clear() {
        center = null;
        zoom = null;
        customCenter = customZoom = customRadius = false;
        java.util.Arrays.fill(fields, "");
    }
    private String s(int key) {
        return layout.u.s(key);
    }
    private void fact(LinearLayout group, int key, String value) {
        layout.row(group, "policy." + key, s(key), "", 0, null).value(value);
    }
    private LinearLayout choice(int key, int off, int on, boolean selected, String id, Consumer<Boolean> changed) {
        layout.section(key);
        LinearLayout box = layout.panel();
        Spinner menu = new Spinner(layout.u.context);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                layout.u.context, android.R.layout.simple_spinner_dropdown_item, new String[] {s(off), s(on)});
        menu.setAdapter(adapter);
        menu.setSelection(selected ? 1 : 0);
        menu.setTag("puntivia." + id);
        menu.setMinimumHeight(layout.u.dp(48));
        box.addView(menu);
        LinearLayout detail = layout.u.column();
        box.addView(detail);
        detail.setVisibility(selected ? View.VISIBLE : View.GONE);
        menu.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int index, long item) {
                detail.setVisibility(index == 0 ? View.GONE : View.VISIBLE);
                changed.accept(index != 0);
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        return detail;
    }
    private EditText number(LinearLayout group, int label, String initial, String id) {
        EditText field = new EditText(layout.u.context);
        field.setTextSize(15);
        field.setSingleLine();
        field.setInputType(
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        field.setMinimumHeight(layout.u.dp(48));
        field.setHint(s(label));
        field.setContentDescription(s(label));
        field.setTag("puntivia." + id);
        field.setText(initial);
        group.addView(field);
        return field;
    }
    void viewport() {
        layout.section(pv_applied_map);
        LinearLayout prior = layout.panel();
        fact(prior, pv_initial_center, center == null ? s(pv_center_unspecified) : host.fmt.point(center));
        fact(prior, pv_camera_zoom, zoom == null ? s(pv_keep_zoom) : zoom.toString());
        fact(prior, pv_ring_policy, host.referenceArea ? host.radiusLabel() : s(pv_off_label));
        fact(prior, pv_map_actual, host.viewportReadback());
        layout.section(pv_edit_viewport);
        LinearLayout coordinates = choice(pv_initial_center, pv_center_unspecified, pv_host_center, customCenter,
                "centerMode", v -> customCenter = v);
        EditText lat = number(coordinates, pv_latitude, fields[0], "viewport.0");
        EditText lon = number(coordinates, pv_longitude, fields[1], "viewport.1");
        LinearLayout zoomMode =
                choice(pv_camera_zoom, pv_keep_zoom, pv_custom_zoom, customZoom, "zoomMode", v -> customZoom = v);
        EditText level = number(zoomMode, pv_camera_zoom, fields[2], "viewport.2");
        LinearLayout ring =
                choice(pv_ring_policy, pv_off_label, pv_on_label, customRadius, "ringMode", v -> customRadius = v);
        EditText radius = number(ring, pv_target_range, fields[3], "viewport.3");
        TextView error = layout.note("");
        layout.primary(layout.page, pv_apply_map, "saveViewport", () -> {
            try {
                String[] next = {text(lat), text(lon), text(level), text(radius)};
                GeoPoint target = customCenter ? new GeoPoint(Double.parseDouble(next[0]), Double.parseDouble(next[1]),
                                                         host.runtime.coordinateSystem)
                                               : null;
                Float z = customZoom ? Float.valueOf(next[2]) : null;
                Integer meters = customRadius ? Integer.valueOf(next[3]) : null;
                if ((z != null && (!Float.isFinite(z) || z < 4 || z > 21)) || (meters != null && meters <= 0))
                    throw new IllegalArgumentException();
                System.arraycopy(next, 0, fields, 0, 4);
                center = target;
                zoom = z;
                host.applyReferenceRing(meters);
                tools.replace(InspectorTools.Page.MAP_SETTINGS);
            } catch (IllegalArgumentException | LocationProblem ex) {
                error.setText(pv_invalid_viewport);
            }
        });
        LinearLayout actions = layout.panel();
        layout.row(actions, "resetViewport", s(pv_reset_map), "", R.drawable.pv_back, () -> {
            center = null;
            zoom = null;
            customCenter = customZoom = customRadius = false;
            java.util.Arrays.fill(fields, "");
            host.applyReferenceRing(null);
            tools.replace(InspectorTools.Page.MAP_SETTINGS);
        });
        layout.row(actions, "applyViewport", s(pv_show_viewport), "", R.drawable.pv_map,
                () -> host.showViewport(center, zoom));
    }
    private static String text(EditText field) {
        return field.getText().toString().trim();
    }
    private static long millis(EditText field) {
        long value = new java.math.BigDecimal(text(field)).movePointRight(3).longValueExact();
        if (value <= 0 || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException();
        return value;
    }
    void timing(long deadline, Long stale) {
        layout.section(pv_new_fix_deadline);
        EditText first = number(layout.panel(), pv_seconds_unit, seconds(deadline), "firstDeadline");
        boolean[] custom = {stale != null};
        LinearLayout group = choice(
                pv_stale_interval, pv_unset_value, pv_explicit_write, custom[0], "staleMode", v -> custom[0] = v);
        EditText silence = number(group, pv_seconds_unit, stale == null ? "" : seconds(stale), "staleSeconds");
        layout.section(pv_recovery);
        if (host.standaloneMap()) {
            TextView[] actions = layout.segments(new String[] {s(pv_passive), s(pv_legacy_recovery)},
                    new String[] {"passive", "legacyRecovery"}, index -> {
                        host.runtime.setRecoveryPolicy(index == 0
                                        ? PuntiviaLocation.RecoveryPolicy.PASSIVE
                                        : PuntiviaLocation.RecoveryPolicy.REQUEST_AND_RESTART);
                        tools.replace(InspectorTools.Page.TIMING);
                    });
            layout.selected(actions, host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? 0 : 1);
        } else
            layout.note(s(pv_read_only_host));
        layout.note(s(pv_recovery_explain));
        TextView error = layout.note("");
        layout.button(layout.page, pv_save_timing, "saveTiming", R.drawable.pv_pulse, () -> {
            try {
                tools.setTiming(millis(first), custom[0] ? millis(silence) : null);
                tools.open(InspectorTools.Page.REQUESTS);
            } catch (IllegalArgumentException | ArithmeticException ex) {
                error.setText(pv_apply_error);
            }
        }, false);
    }
    private String seconds(long ms) {
        return java.math.BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString();
    }
}

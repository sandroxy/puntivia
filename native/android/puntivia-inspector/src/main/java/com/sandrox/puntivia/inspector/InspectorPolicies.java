package com.sandrox.puntivia.inspector;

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
        layout.gap(layout.page, 10);
        LinearLayout box = layout.panel();
        LinearLayout detail = layout.u.column(); layout.pad(detail, 12, 8);
        layout.toggle(box, s(key), s(off), s(on), id, selected, enabled -> {
            detail.setVisibility(enabled ? View.VISIBLE : View.GONE);
            changed.accept(enabled);
        });
        box.addView(detail);
        detail.setVisibility(selected ? View.VISIBLE : View.GONE);
        return detail;
    }
    private EditText number(LinearLayout group, int label, String initial, String id) {
        InspectorInputField input = InspectorInputField.named(layout.u, label);
        if (group.getParent() != layout.page) input.embedded();
        else { group.setBackground(null); group.setClipToOutline(false); }
        EditText field = input.edit;
        field.setTag("puntivia." + id);
        field.setText(initial);
        if (group.getChildCount() > 0) layout.gap(group, 8);
        group.addView(input);
        return field;
    }
    void viewport() {
        layout.section(pv_immediate_map_settings);
        layout.choice(pv_basemap_choice, "basemap", new String[]{s(pv_base_standard), s(pv_base_satellite)},
            new String[]{"basemap.standard", "basemap.satellite"}, host.satellite ? 1 : 0, index -> {
                if (host.satellite != (index == 1)) host.toggleBasemap();
            });
        layout.row(layout.panel(), "map_layers", s(pv_map_layers), "", R.drawable.pv_chevron,
            () -> tools.open(InspectorTools.Page.MAP_LAYERS));

        layout.section(pv_applied_map);
        LinearLayout prior = layout.panel();
        fact(prior, pv_initial_center, center == null ? s(pv_center_unspecified) : host.fmt.point(center));
        fact(prior, pv_camera_zoom, zoom == null ? s(pv_keep_zoom) : zoom.toString());
        fact(prior, pv_ring_policy, host.referenceArea ? host.radiusLabel() : s(pv_off_label));
        layout.row(prior, "viewportReadback", s(pv_map_actual), "", 0, null).value(host.viewportReadback());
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
        layout.submit(pv_apply, "saveViewport", () -> {
            boolean valid = true;
            if (customCenter) valid = InspectorInputField.validate(lat) & InspectorInputField.validate(lon);
            if (customZoom) valid &= InspectorInputField.validate(level);
            if (customRadius) valid &= InspectorInputField.validate(radius);
            if (!valid) return;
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
        layout.command(actions, "resetViewport", s(pv_reset_map), "", R.drawable.pv_back, false, () -> {
            center = null;
            zoom = null;
            customCenter = customZoom = customRadius = false;
            java.util.Arrays.fill(fields, "");
            host.applyReferenceRing(null);
            tools.replace(InspectorTools.Page.MAP_SETTINGS);
        });
        layout.command(actions, "applyViewport", s(pv_show_viewport), "", R.drawable.pv_map, false,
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
        layout.section(pv_applied_timing);
        LinearLayout applied = layout.panel(); applied.setTag("puntivia.appliedTiming");
        fact(applied, pv_new_fix_deadline, deadline + " ms");
        fact(applied, pv_stale_interval, stale == null ? s(pv_off_label) : stale + " ms");
        layout.note(s(pv_timing_scope));
        layout.section(pv_new_fix_deadline);
        EditText first = number(layout.panel(), pv_seconds_unit, seconds(deadline), "firstDeadline");
        boolean[] custom = {stale != null};
        LinearLayout group = choice(
                pv_stale_interval, pv_unset_value, pv_explicit_write, custom[0], "staleMode", v -> custom[0] = v);
        EditText silence = number(group, pv_seconds_unit, stale == null ? "" : seconds(stale), "staleSeconds");
        layout.gap(layout.page, 16);
        if (host.standaloneMap()) {
            layout.choice(pv_recovery, "recoveryChoice", new String[] {s(pv_passive), s(pv_legacy_recovery)},
                    new String[] {"passive", "legacyRecovery"}, host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? 0 : 1, index -> {
                        host.runtime.setRecoveryPolicy(index == 0
                                        ? PuntiviaLocation.RecoveryPolicy.PASSIVE
                                        : PuntiviaLocation.RecoveryPolicy.REQUEST_AND_RESTART);
                        tools.replace(InspectorTools.Page.TIMING);
                    });
        } else
            layout.note(s(pv_read_only_host));
        layout.note(s(pv_recovery_explain));
        TextView error = layout.note("");
        layout.submit(pv_apply, "saveTiming", () -> {
            boolean valid = InspectorInputField.validate(first);
            if (custom[0]) valid &= InspectorInputField.validate(silence);
            if (!valid) return;
            try {
                tools.setTiming(millis(first), custom[0] ? millis(silence) : null);
                tools.replace(InspectorTools.Page.TIMING);
            } catch (IllegalArgumentException | ArithmeticException ex) {
                error.setText(pv_apply_error);
            }
        });
    }
    private String seconds(long ms) {
        return java.math.BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString();
    }
}

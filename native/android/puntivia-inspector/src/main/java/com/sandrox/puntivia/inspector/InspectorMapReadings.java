package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.util.Pair;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.location.GeoPoint;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Natural-height facts with optional observations and provider evidence behind stable disclosures. */
final class InspectorMapReadings {
    final LinearLayout content, coordinates, words;
    final ImageView copy;
    final TextView address, nearby, axesCaption;
    final LinearLayout addressRow, rangeActions;
    final TextView radius, range;
    Runnable onLayout;
    private final InspectorViews u;
    private final TextView empty, observationToggle, technicalToggle;
    private final Facts essentials, observations, technical;
    private boolean showObservations, showTechnical;
    private final TextView[] axes = new TextView[2], values = new TextView[2];
    InspectorMapReadings(InspectorViews ui) {
        u = ui; content = u.column(); content.setPadding(0, 0, 0, u.dp(8));
        View line = new View(u.context); line.setBackgroundColor(u.outline);
        content.addView(line, new LinearLayout.LayoutParams(MATCH_PARENT, u.dp(1)));
        coordinates = u.row(); coordinates.setPadding(0, u.dp(10), 0, 0);
        words = u.column(); axesCaption = u.text(11, u.sub, true); words.addView(axesCaption);
        for (int i = 0; i < 2; i++) {
            LinearLayout row = u.row(); axes[i] = u.text(14, u.accent, false); axes[i].setTypeface(u.italic);
            row.addView(axes[i], new LinearLayout.LayoutParams(u.dp(24), WRAP_CONTENT));
            values[i] = u.text(17, u.ink, true); values[i].setTypeface(Typeface.MONOSPACE); values[i].setLetterSpacing(-.035f);
            row.addView(values[i]); words.addView(row);
        }
        coordinates.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        copy = u.icon(R.drawable.pv_copy, u.ink); copy.setPadding(u.dp(14), u.dp(14), u.dp(14), u.dp(14));
        copy.setBackground(u.shape(u.pane, 13, true)); copy.setFocusable(true);
        copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        coordinates.addView(copy, u.square(48)); content.addView(coordinates);
        empty = u.text(13, u.muted, false); empty.setText(pv_no_fix); add(empty);
        addressRow = u.column();
        TextView addressLabel = u.text(11, u.sub, false); addressLabel.setText(pv_address); addressRow.addView(addressLabel);
        address = u.text(13, u.ink, false); addressRow.addView(address); add(addressRow);
        essentials = new Facts(); observations = new Facts(); technical = new Facts(); add(essentials.group);
        rangeActions = u.row(); range = button(pv_area_action, "rangeToggle"); radius = button(pv_target_range, "radiusValue");
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1); left.rightMargin = u.dp(8);
        rangeActions.addView(range, left); rangeActions.addView(radius, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1)); add(rangeActions);
        nearby = button(pv_reverse_pick, "nearby"); add(nearby);
        observationToggle = button(pv_map_observations, "mapObservations"); add(observationToggle); add(observations.group);
        technicalToggle = button(pv_history_technical, "mapTechnical"); add(technicalToggle); add(technical.group);
        observationToggle.setOnClickListener(v -> { showObservations = !showObservations; disclosure(); if (onLayout != null) onLayout.run(); });
        technicalToggle.setOnClickListener(v -> { showTechnical = !showTechnical; disclosure(); if (onLayout != null) onLayout.run(); });
    }
    private TextView button(int text, String tag) {
        TextView button = u.text(12, u.ink, true); button.setText(text); button.setTag("puntivia." + tag);
        button.setGravity(Gravity.CENTER); button.setMinHeight(u.dp(44)); button.setFocusable(true);
        button.setPadding(u.dp(10), u.dp(9), u.dp(10), u.dp(9)); button.setBackground(u.shape(u.wash, 12, true));
        return button;
    }
    private void add(View view) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT); lp.topMargin = u.dp(10); content.addView(view, lp);
    }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields) { update(point, picked, spoken, fields, Collections.emptyList()); }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields, List<Pair<Integer, String>> extra) {
        nearby.setVisibility(point == null ? View.GONE : View.VISIBLE);
        rangeActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(point == null ? View.GONE : View.VISIBLE); empty.setVisibility(point == null ? View.VISIBLE : View.GONE);
        if (point != null) {
            axesCaption.setText(u.s(pv_geo_axes) + "   ·   " + point.coordinateSystem.identifier.toUpperCase(Locale.ROOT));
            double[] pair = {point.latitude, point.longitude};
            for (int i = 0; i < 2; i++) {
                double v = pair[i]; axes[i].setText(i == 0 ? (v < 0 ? "S" : "N") : (v < 0 ? "W" : "E"));
                values[i].setText(String.format(Locale.ROOT, "%.6f°", Math.abs(v)));
            }
        }
        words.setTag("puntivia." + (picked ? "selection" : "sample")); words.setContentDescription(spoken);
        copy.setTag("puntivia." + (picked ? "copyPick" : "copy")); copy.setContentDescription(u.s(picked ? pv_copy_pick : pv_copy));
        address.setTag("puntivia." + (picked ? "pickedAddress" : "deviceAddress"));
        Set<Integer> primary = new HashSet<>(Arrays.asList(pv_sampled, pv_received, pv_accuracy, pv_history_sampled, pv_history_received,
                pv_history_accuracy, pv_history_result, pv_target_distance, pv_device_fix, pv_device_time));
        List<Pair<Integer,String>> main = new ArrayList<>(), more = new ArrayList<>(), raw = new ArrayList<>();
        for (Pair<Integer,String> field : fields) {
            if (primary.contains(field.first)) main.add(field);
            else if (field.first == pv_source) raw.add(field);
            else more.add(field);
        }
        raw.addAll(extra); essentials.render(main); observations.render(more); technical.render(raw); disclosure();
    }
    void resetDisclosures() { showObservations = false; showTechnical = false; disclosure(); }
    private void disclosure() {
        observationToggle.setVisibility(observations.count == 0 ? View.GONE : View.VISIBLE);
        technicalToggle.setVisibility(technical.count == 0 ? View.GONE : View.VISIBLE);
        observations.group.setVisibility(showObservations && observations.count > 0 ? View.VISIBLE : View.GONE);
        technical.group.setVisibility(showTechnical && technical.count > 0 ? View.VISIBLE : View.GONE);
        disclosureIcon(observationToggle, showObservations); disclosureIcon(technicalToggle, showTechnical);
    }
    private void disclosureIcon(TextView button, boolean expanded) {
        android.graphics.drawable.Drawable icon = u.context.getDrawable(expanded ? R.drawable.pv_up : R.drawable.pv_down).mutate();
        icon.setTint(u.sub); icon.setBounds(0, 0, u.dp(12), u.dp(12));
        button.setCompoundDrawablePadding(u.dp(8)); button.setCompoundDrawablesRelative(null, null, icon, null);
    }
    private final class Facts {
        final LinearLayout group = u.column();
        final List<LinearLayout> rows = new ArrayList<>(); int count;
        void render(List<Pair<Integer,String>> fields) {
            count = fields.size(); group.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
            while (rows.size() < count) {
                LinearLayout row = u.row(); row.setGravity(Gravity.TOP); row.setPadding(0, u.dp(3), 0, u.dp(3));
                TextView name = u.text(12, u.sub, false), value = u.text(12, u.ink, true);
                name.setPadding(0, 0, u.dp(12), 0); value.setGravity(Gravity.END);
                row.addView(name, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
                row.addView(value, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1)); group.addView(row); rows.add(row);
            }
            for (int i = 0; i < rows.size(); i++) {
                LinearLayout row = rows.get(i); row.setVisibility(i < count ? View.VISIBLE : View.GONE);
                if (i < count) { ((TextView)row.getChildAt(0)).setText(fields.get(i).first); ((TextView)row.getChildAt(1)).setText(fields.get(i).second); }
            }
        }
    }
}

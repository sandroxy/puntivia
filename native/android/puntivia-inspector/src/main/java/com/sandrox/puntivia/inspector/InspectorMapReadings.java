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

/** Short observations remain readable inside the expanded map card without nested disclosures. */
final class InspectorMapReadings {
    final LinearLayout content, coordinates, words;
    final ImageView copy;
    final TextView address, nearby, star, axesCaption;
    final LinearLayout addressRow, rangeActions;
    final TextView radius, range;
    private final InspectorViews u;
    private final TextView empty, observationTitle, technicalTitle;
    private final Facts essentials, observations, technical;
    private final TextView[] axes = new TextView[2], values = new TextView[2];
    private int starLabel;
    private boolean starred;
    InspectorMapReadings(InspectorViews ui) {
        u = ui; content = u.column(); content.setPadding(0, 0, 0, u.dp(8));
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
        InspectorActionButton.cardIcon(copy, u); copy.setFocusable(true);
        copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        coordinates.addView(copy, u.square(44)); content.addView(coordinates);
        empty = u.text(13, u.muted, false); empty.setText(pv_no_fix); add(empty);
        addressRow = u.column();
        TextView addressLabel = u.text(11, u.sub, false); addressLabel.setText(pv_address); addressRow.addView(addressLabel);
        address = u.text(13, u.ink, false); addressRow.addView(address); add(addressRow);
        essentials = new Facts(); observations = new Facts(); technical = new Facts(); add(essentials.group);
        rangeActions = u.row(); range = button(pv_area_action, "rangeToggle"); radius = button(pv_target_range, "radiusValue");
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1); right.leftMargin = u.dp(8);
        rangeActions.addView(range, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1)); rangeActions.addView(radius, right); add(rangeActions);
        for (LinearLayout group : new LinearLayout[]{content, coordinates, rangeActions}) {
            group.setClipChildren(false);
            group.setClipToPadding(false);
        }
        nearby = new InspectorActionButton(u); nearby.setText(pv_reverse_pick); nearby.setTag("puntivia.nearby"); InspectorActionButton.style(nearby, u, true, false, 12, InspectorActionButton.Elevation.EMBEDDED); add(nearby);
        star = u.button(pv_star_point, "starPoint", () -> {}); InspectorActionButton.style(star, u, false, false, 12, InspectorActionButton.Elevation.EMBEDDED); add(star);
        observationTitle = heading(pv_map_observations, "mapObservations"); add(observationTitle); add(observations.group);
        technicalTitle = heading(pv_history_technical, "mapTechnical"); add(technicalTitle); add(technical.group);
    }
    private TextView heading(int label, String id) {
        TextView title = u.text(11, u.sub, true); title.setText(label); title.setTag("puntivia." + id);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }
    private TextView button(int text, String tag) {
        TextView button = u.text(12, u.ink, true); button.setText(text); button.setTag("puntivia." + tag);
        button.setGravity(Gravity.CENTER); button.setMinHeight(u.dp(44)); button.setFocusable(true);
        button.setPadding(u.dp(10), u.dp(9), u.dp(10), u.dp(9));
        InspectorActionButton.style(button, u, false, false, 10, InspectorActionButton.Elevation.EMBEDDED);
        return button;
    }
    private void add(View view) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT); lp.topMargin = u.dp(10); content.addView(view, lp);
    }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields) { update(point, picked, spoken, fields, Collections.emptyList()); }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields, List<Pair<Integer, String>> extra) {
        nearby.setVisibility(point == null ? View.GONE : View.VISIBLE); star.setVisibility(point == null ? View.GONE : View.VISIBLE);
        rangeActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(point == null ? View.GONE : View.VISIBLE); empty.setVisibility(point == null ? View.VISIBLE : View.GONE);
        if (point != null) {
            axesCaption.setText(u.s(pv_geo_axes) + "   ·   " + InspectorCoordinateText.systemName(point.coordinateSystem));
            double[] pair = {point.longitude, point.latitude};
            for (int i = 0; i < 2; i++) {
                double v = pair[i]; axes[i].setText(i == 0 ? (v < 0 ? "W" : "E") : (v < 0 ? "S" : "N"));
                values[i].setText(String.format(Locale.ROOT, "%.6f°", Math.abs(v)));
            }
        }
        words.setTag("puntivia." + (picked ? "selection" : "sample")); words.setContentDescription(spoken);
        copy.setTag("puntivia." + (picked ? "copyPick" : "copy")); copy.setContentDescription(u.s(picked ? pv_copy_pick : pv_copy));
        address.setTag("puntivia." + (picked ? "pickedAddress" : "deviceAddress"));
        Set<Integer> primary = new HashSet<>(Arrays.asList(pv_region_area, pv_sampled, pv_received, pv_accuracy, pv_history_sampled, pv_history_received,
                pv_history_accuracy, pv_history_result, pv_target_distance, pv_device_fix, pv_device_time));
        List<Pair<Integer,String>> main = new ArrayList<>(), more = new ArrayList<>(), raw = new ArrayList<>();
        for (Pair<Integer,String> field : fields) {
            if (primary.contains(field.first)) main.add(field);
            else more.add(field);
        }
        raw.addAll(extra); essentials.render(main); observations.render(more); technical.render(raw); updateGroups();
    }
    void showGeometry(boolean geometry) {
        content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), geometry ? 0 : u.dp(8));
        if (geometry) { empty.setVisibility(View.GONE); star.setVisibility(View.VISIBLE); nearby.setVisibility(View.GONE); }
    }
    void starLabel(int label, boolean saved) {
        if (starLabel == label && starred == saved) return;
        starLabel = label; starred = saved;
        android.graphics.drawable.Drawable icon = u.context.getDrawable(saved ? R.drawable.pv_star_filled : R.drawable.pv_star).mutate();
        icon.setBounds(0, 0, u.dp(18), u.dp(18));
        android.text.SpannableString title = new android.text.SpannableString("\uFFFC " + u.s(label));
        title.setSpan(new android.text.style.ImageSpan(icon, android.text.style.ImageSpan.ALIGN_BOTTOM) {
            @Override public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end,
                float x, int top, int y, int bottom, android.graphics.Paint paint) {
                icon.setTint(star.getCurrentTextColor());
                super.draw(canvas, text, start, end, x, top, y, bottom, paint);
            }
        }, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        star.setText(title); star.setContentDescription(u.s(label));
    }
    private void updateGroups() {
        observationTitle.setVisibility(observations.count == 0 ? View.GONE : View.VISIBLE);
        technicalTitle.setVisibility(technical.count == 0 ? View.GONE : View.VISIBLE);
        observations.group.setVisibility(observations.count > 0 ? View.VISIBLE : View.GONE);
        technical.group.setVisibility(technical.count > 0 ? View.VISIBLE : View.GONE);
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

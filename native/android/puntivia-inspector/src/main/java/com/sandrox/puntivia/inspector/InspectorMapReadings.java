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

final class InspectorMapReadings {
    final LinearLayout content, coordinates, words, metadata;
    final ImageView copy;
    final TextView address, nearby, axesCaption;
    final LinearLayout addressRow, rangeActions;
    final TextView radius, range;
    private final InspectorViews u;
    private final View before, after;
    private final TextView empty;
    private final TextView[] axes = new TextView[2], values = new TextView[2];
    private final List<LinearLayout> rows = new ArrayList<>();
    InspectorMapReadings(InspectorViews ui) {
        u = ui;
        content = u.column();
        content.setPadding(0, 0, 0, u.dp(7));
        View line = new View(u.context);
        line.setBackgroundColor(u.outline);
        content.addView(line, new LinearLayout.LayoutParams(MATCH_PARENT, u.dp(1)));
        before = new View(u.context);
        after = new View(u.context);
        content.addView(before, new LinearLayout.LayoutParams(1, 0, 1));
        coordinates = u.row();
        coordinates.setPadding(0, u.dp(10), 0, u.dp(9));
        words = u.column();
        axesCaption = u.text(11, u.sub, true);
        words.addView(axesCaption);
        for (int i = 0; i < 2; i++) {
            LinearLayout row = u.row();
            axes[i] = u.text(15, u.accent, false);
            axes[i].setTypeface(u.italic);
            row.addView(axes[i], new LinearLayout.LayoutParams(u.dp(24), WRAP_CONTENT));
            values[i] = u.text(17, u.ink, false);
            values[i].setTypeface(Typeface.MONOSPACE);
            values[i].setLetterSpacing(-.035f);
            row.addView(values[i]);
            words.addView(row);
        }
        coordinates.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        copy = u.icon(R.drawable.pv_copy, u.ink);
        copy.setPadding(u.dp(14), u.dp(14), u.dp(14), u.dp(14));
        copy.setBackground(u.shape(u.pane, 13, true));
        copy.setFocusable(true);
        copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        coordinates.addView(copy, u.square(48));
        content.addView(coordinates);
        empty = u.text(12, u.muted, false);
        empty.setText(pv_no_fix);
        content.addView(empty);
        content.addView(after, new LinearLayout.LayoutParams(1, 0, 1));
        rangeActions = u.row();
        range = u.text(12, u.accent, true); radius = u.text(12, u.accent, true);
        range.setTag("puntivia.rangeToggle"); radius.setTag("puntivia.radiusValue");
        for (TextView control : new TextView[]{range, radius}) {
            control.setGravity(Gravity.CENTER); control.setMinHeight(u.dp(44)); control.setFocusable(true);
            rangeActions.addView(control, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        }
        content.addView(rangeActions);
        metadata = u.column();
        content.addView(metadata);
        addressRow = field();
        TextView addressLabel = (TextView) addressRow.getChildAt(0);
        addressLabel.setText(pv_address);
        address = (TextView) addressRow.getChildAt(1);
        metadata.addView(addressRow);
        nearby = u.text(13, u.accent, true);
        nearby.setMinHeight(u.dp(48));
        nearby.setGravity(Gravity.CENTER_VERTICAL);
        nearby.setText(pv_reverse_pick);
        nearby.setTag("puntivia.nearby");
        content.addView(nearby);
    }
    private LinearLayout field() {
        LinearLayout row = u.row();
        row.setGravity(Gravity.TOP);
        row.setPadding(0, u.dp(4), 0, u.dp(3));
        TextView name = u.text(11, u.muted, false), value = u.text(11, u.ink, false);
        name.setPadding(0, 0, u.dp(12), 0);
        row.addView(name);
        value.setGravity(Gravity.END);
        row.addView(value, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        return row;
    }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields) {
        nearby.setVisibility(point != null ? View.VISIBLE : View.GONE);
        if (point != null)
            axesCaption.setText(
                    u.s(pv_geo_axes) + "   ·   " + point.coordinateSystem.identifier.toUpperCase(Locale.ROOT));
        rangeActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(point == null ? View.GONE : View.VISIBLE);
        empty.setVisibility(point == null ? View.VISIBLE : View.GONE);
        before.setVisibility(picked ? View.VISIBLE : View.GONE);
        after.setVisibility(picked ? View.VISIBLE : View.GONE);
        if (point != null) {
            double[] pair = {point.latitude, point.longitude};
            for (int i = 0; i < 2; i++) {
                double v = pair[i];
                axes[i].setText(i == 0 ? (v < 0 ? "S" : "N") : (v < 0 ? "W" : "E"));
                values[i].setTextSize(picked ? 22 : 17);
                values[i].setText(String.format(Locale.ROOT, "%.6f°", Math.abs(v)));
            }
        }
        words.setTag("puntivia." + (picked ? "selection" : "sample"));
        words.setContentDescription(spoken);
        copy.setTag("puntivia." + (picked ? "copyPick" : "copy"));
        copy.setContentDescription(u.s(picked ? pv_copy_pick : pv_copy));
        address.setTag("puntivia." + (picked ? "pickedAddress" : "deviceAddress"));
        while (rows.size() < fields.size()) {
            LinearLayout row = field();
            metadata.addView(row, rows.isEmpty() ? 0 : metadata.getChildCount());
            rows.add(row);
        }
        for (int i = 0; i < rows.size(); i++) {
            LinearLayout row = rows.get(i);
            row.setVisibility(i < fields.size() ? View.VISIBLE : View.GONE);
            if (i < fields.size()) {
                Pair<Integer, String> item = fields.get(i);
                ((TextView) row.getChildAt(0)).setText(item.first);
                ((TextView) row.getChildAt(1)).setText(item.second);
            }
        }
    }
}

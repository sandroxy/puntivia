package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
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
    final TextView address, addressLink, nearby, route, star, axesCaption;
    private String fullAddress = "", addressRegion;
    private boolean showingStatus;
    final LinearLayout addressRow, rangeActions, placeActions;
    final TextView radius, rangeVisibility;
    final Switch range;
    private final InspectorViews u;
    private final TextView empty, observationLabel, addressLabel;
    private String coordinateSystem;
    private boolean retryAddress;
    private final LinearLayout observationTitle, timingTitle, technicalTitle;
    private final InspectorMapTimeline timing;
    private final View coordinateRule;
    private final Facts essentials, observations, technical;
    private final TextView[] axes = new TextView[2], values = new TextView[2];
    private int starLabel;
    private boolean starred;
    private String arrangement = "";
    InspectorMapReadings(InspectorViews ui) {
        u = ui; content = u.column(); content.setPadding(0, 0, 0, u.dp(8));
        coordinates = u.column();
        coordinateRule = new View(u.context);
        coordinateRule.setBackgroundColor(u.outline);
        LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(MATCH_PARENT, Math.max(1, u.dp(1) / 2));
        rule.bottomMargin = u.dp(12);
        coordinates.addView(coordinateRule, rule);
        LinearLayout coordinateHeading = u.row();
        axesCaption = caption(pv_geo_axes);
        coordinateHeading.addView(axesCaption, new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        addressLink = caption(pv_map_address_details);
        addressLink.setGravity(Gravity.CENTER_VERTICAL); addressLink.setMinHeight(u.dp(48));
        addressLink.setPadding(u.dp(4),0,0,0);
        addressIcon(addressLink, false);
        u.makeAction(addressLink,"addressDetailsLink",0,android.graphics.Color.TRANSPARENT);
        addressLink.setVisibility(View.GONE); coordinateHeading.addView(addressLink); coordinates.addView(coordinateHeading);
        LinearLayout coordinateValues = u.row();
        coordinateValues.setPadding(0, u.dp(7), 0, 0);
        words = u.column();
        words.setPadding(0, 0, u.dp(8), 0);
        for (int i = 0; i < 2; i++) {
            LinearLayout row = u.row(); axes[i] = u.text(12, u.sub, false); axes[i].setSingleLine(true);
            if (i > 0) row.setPadding(0, u.dp(7), 0, 0);
            row.addView(axes[i], new LinearLayout.LayoutParams(u.dp(38), WRAP_CONTENT));
            values[i] = u.text(20, u.ink, true); values[i].setTypeface(Typeface.MONOSPACE); values[i].setSingleLine(true);
            values[i].addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob) -> fitCoordinate((TextView)view));
            row.addView(values[i],new LinearLayout.LayoutParams(0,WRAP_CONTENT,1)); words.addView(row);
        }
        coordinateValues.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        copy = u.icon(R.drawable.pv_copy, u.ink); copy.setPadding(u.dp(14), u.dp(14), u.dp(14), u.dp(14));
        InspectorActionButton.style(copy,u,false,false,10,InspectorActionButton.Elevation.ON_FACE); copy.setFocusable(true);
        copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        coordinateValues.addView(copy, u.square(48)); coordinates.addView(coordinateValues);
        empty = u.text(13, u.muted, false); empty.setText(pv_no_fix);
        addressRow = u.column();
        addressLabel = caption(pv_map_address_details);
        addressIcon(addressLabel, false);
        addressRow.addView(addressLabel, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        address = u.text(16, u.ink, false);
        address.setBreakStrategy(InspectorAddressLines.BREAK_STRATEGY);
        address.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) wrapAddress();
        });
        address.setPadding(0, u.dp(5), 0, 0);
        address.setLineSpacing(u.dp(2), 1);
        addressRow.addView(address, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addressRow.setMinimumHeight(u.dp(48)); addressRow.setGravity(Gravity.CENTER_VERTICAL);
        u.makeAction(addressRow, "addressDetails", 0, android.graphics.Color.TRANSPARENT);
        essentials = new Facts(false); observations = new Facts(false); technical = new Facts(true);
        rangeActions = u.row(); rangeActions.setGravity(Gravity.CENTER_VERTICAL); rangeActions.setMinimumHeight(u.dp(48));
        rangeActions.setTag("puntivia.referenceRange");
        TextView rangeLabel = u.text(14,u.ink,false); rangeLabel.setText(pv_map_reference_range);
        LinearLayout rangeCaption = u.column();
        rangeCaption.addView(rangeLabel);
        rangeVisibility = u.text(12, u.sub, false);
        rangeVisibility.setTag("puntivia.rangeVisibility");
        rangeVisibility.setText(pv_range_visibility_note);
        rangeVisibility.setVisibility(View.GONE);
        rangeCaption.addView(rangeVisibility);
        rangeActions.addView(rangeCaption, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        radius = u.text(13,u.accent,true); radius.setGravity(Gravity.CENTER); radius.setMinHeight(u.dp(48)); radius.setPadding(u.dp(8),0,u.dp(8),0);
        u.makeAction(radius,"radiusValue",10,android.graphics.Color.TRANSPARENT);
        InspectorActionButton.style(radius,u,false,false,10,InspectorActionButton.Elevation.ON_FACE); rangeActions.addView(radius);
        range = new InspectorSwitch(u); range.setTag("puntivia.rangeToggle"); range.setContentDescription(u.s(pv_map_reference_range));
        LinearLayout.LayoutParams switchBounds = new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT); switchBounds.leftMargin = u.dp(12);
        rangeActions.addView(range,switchBounds);
        for (LinearLayout group : new LinearLayout[]{content, coordinates, rangeActions}) {
            group.setClipChildren(false);
            group.setClipToPadding(false);
        }
        nearby = button(pv_map_search_nearby, "nearby");
        route = button(pv_map_point_route, "routeFromPoint");
        InspectorActionButton.style(route, u, true, false, 10, InspectorActionButton.Elevation.ON_FACE);
        star = button(pv_star_point, "starPoint");
        placeActions = u.row();
        for (TextView action : new TextView[]{route, nearby, star}) {
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
            if (action != route) bounds.leftMargin = u.dp(8);
            placeActions.addView(action, bounds);
        }
        observationLabel = heading(pv_map_observations, "mapObservations");
        observationTitle = u.sectionHeading(observationLabel, false);
        technicalTitle = u.sectionHeading(heading(pv_history_technical, "mapTechnical"), false);
        timingTitle = u.sectionHeading(heading(pv_map_timing, "mapTiming"), false);
        timing = new InspectorMapTimeline(u);
    }
    private TextView caption(int title) {
        TextView label = u.text(12, InspectorOptics.etch(u), true);
        label.setLetterSpacing(InspectorOptics.chinese(u) ? .08f : .025f);
        label.setText(title);
        return label;
    }
    private void addressIcon(TextView label, boolean retry) {
        android.graphics.drawable.Drawable icon = u.context.getDrawable(retry ? R.drawable.pv_refresh : R.drawable.pv_arrow_right).mutate();
        icon.setTint(label.getCurrentTextColor());
        icon.setBounds(0, 0, u.dp(14), u.dp(14));
        label.setCompoundDrawablesRelative(null, null, icon, null);
        label.setCompoundDrawablePadding(u.dp(5));
    }
    private void showCoordinateSystem(String system) {
        if (system.equals(coordinateSystem)) return;
        coordinateSystem = system;
        String title = u.s(pv_geo_axes);
        SpannableStringBuilder label = new SpannableStringBuilder(title).append("\u2002—\u2002");
        int start = label.length();
        label.append(system);
        label.setSpan(new TypefaceSpan("monospace"), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(u.sub), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        axesCaption.setText(label);
        axesCaption.setContentDescription(title + " " + system);
    }
    private TextView heading(int label, String id) {
        TextView title = InspectorOptics.title(u, u.s(label), 19); title.setTag("puntivia." + id);
        if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }
    private TextView button(int text, String tag) {
        TextView button = u.text(13, u.ink, true); button.setText(text); button.setTag("puntivia." + tag);
        button.setGravity(Gravity.CENTER); button.setMinHeight(u.dp(48)); button.setFocusable(true);
        button.setPadding(u.dp(10), u.dp(9), u.dp(10), u.dp(9));
        InspectorActionButton.style(button, u, false, false, 10, InspectorActionButton.Elevation.ON_FACE);
        return button;
    }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields,
                List<Pair<Integer, String>> extra, InspectorFormat.MapSample sample) {
        nearby.setVisibility(point == null ? View.GONE : View.VISIBLE); star.setVisibility(point == null ? View.GONE : View.VISIBLE);
        route.setVisibility(point == null || !picked ? View.GONE : View.VISIBLE);
        placeActions.setVisibility(point == null ? View.GONE : View.VISIBLE);
        rangeActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(point == null ? View.GONE : View.VISIBLE); empty.setVisibility(point == null ? View.VISIBLE : View.GONE);
        if (point != null) {
            showCoordinateSystem(InspectorCoordinateText.systemName(point.coordinateSystem));
            double[] pair = {point.longitude, point.latitude};
            for (int i = 0; i < 2; i++) {
                double v = pair[i]; axes[i].setText(i == 0 ? pv_longitude : pv_latitude);
                values[i].setText(String.format(Locale.ROOT, "%.6f°", v));
                fitCoordinate(values[i]);
            }
            int axisWidth = (int)Math.ceil(Math.max(axes[0].getPaint().measureText(axes[0].getText().toString()),axes[1].getPaint().measureText(axes[1].getText().toString()))) + u.dp(10);
            for (TextView axis : axes) {
                LinearLayout.LayoutParams width = (LinearLayout.LayoutParams)axis.getLayoutParams();
                if (width.width != axisWidth) { width.width = axisWidth; axis.setLayoutParams(width); }
            }
        }
        words.setTag("puntivia." + (picked ? "selection" : "sample")); words.setContentDescription(spoken);
        copy.setTag("puntivia." + (picked ? "copyPick" : "copy")); copy.setContentDescription(u.s(picked ? pv_copy_pick : pv_copy));
        address.setTag("puntivia." + (picked ? "pickedAddress" : "deviceAddress"));
        Set<Integer> primary = new HashSet<>(Arrays.asList(pv_region_area, pv_geometry_length));
        List<Pair<Integer,String>> main = new ArrayList<>(), more = new ArrayList<>();
        for (Pair<Integer,String> field : fields) {
            if (primary.contains(field.first)) main.add(field);
            else more.add(field);
        }
        essentials.render(main, Collections.emptySet());
        observations.render(sample == null ? more : sample.observations,
                sample == null ? Collections.emptySet() : sample.unavailable);
        timing.render(sample);
        timingTitle.setVisibility(timing.getVisibility());
        technical.render(extra, Collections.emptySet());
    }
    void setAddress(String addressLine, String status, String region, String summary, boolean retry) {
        String value = addressLine != null ? addressLine : status;
        boolean compact = addressLine != null && addressLine.equals(summary);
        addressRow.setVisibility(value == null || compact ? View.GONE : View.VISIBLE);
        addressLink.setVisibility(compact ? View.VISIBLE : View.GONE);
        String line = value == null ? "" : value;
        if (showingStatus != (addressLine == null) || !line.equals(fullAddress) || !Objects.equals(region, addressRegion)) {
            fullAddress = line;
            addressRegion = region;
            showingStatus = addressLine == null;
            address.setTextSize(showingStatus ? 14 : 16);
            address.setTypeface(showingStatus ? Typeface.DEFAULT : Typeface.create("sans-serif-medium", Typeface.NORMAL));
            address.setContentDescription(value == null ? "" : u.s(pv_address) + " " + value);
            wrapAddress();
        }
        if (retry != retryAddress) {
            retryAddress = retry;
            addressIcon(addressLabel, retry);
            addressIcon(addressLink, retry);
        }
    }
    private void wrapAddress() {
        int width = address.getWidth() - address.getCompoundPaddingLeft() - address.getCompoundPaddingRight();
        String display = fullAddress;
        android.text.TextPaint paint = address.getPaint();
        if (width > 0 && addressRegion != null && fullAddress.startsWith(addressRegion)
                && paint.measureText(fullAddress) > width && paint.measureText(addressRegion) <= width) {
            String street = fullAddress.substring(addressRegion.length());
            if (paint.measureText(street) <= width) display = addressRegion + "\n" + street;
        }
        if (!display.contentEquals(address.getText())) address.setText(display);
    }
    void showGeometry(boolean geometry) {
        content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), geometry ? 0 : u.dp(8));
        if (geometry) { empty.setVisibility(View.GONE); star.setVisibility(View.VISIBLE); nearby.setVisibility(View.GONE); route.setVisibility(View.GONE); placeActions.setVisibility(View.VISIBLE); }
        boolean first = true;
        for (TextView action : new TextView[]{route, nearby, star}) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)action.getLayoutParams();
            int margin = !first && action.getVisibility() == View.VISIBLE ? u.dp(8) : 0;
            if (lp.leftMargin != margin) {
                lp.leftMargin = margin;
                action.setLayoutParams(lp);
            }
            if (action.getVisibility() == View.VISIBLE) first = false;
        }
    }
    private void fitCoordinate(TextView value) {
        float available = value.getWidth() - value.getCompoundPaddingLeft() - value.getCompoundPaddingRight();
        float measured = value.getPaint().measureText(value.getText().toString());
        if (available <= 0 || measured <= 0) return;
        float scale = value.getResources().getDisplayMetrics().scaledDensity;
        float size = Math.max(10 * scale, Math.min(20 * scale, value.getTextSize() * available / measured));
        if (Math.abs(size - value.getTextSize()) > .1f) value.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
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
    void arrange(boolean picked, boolean recorded, boolean geometry) {
        observationLabel.setText(recorded ? pv_map_record_details : picked ? pv_map_reference_location : pv_map_observations);
        String key = recorded ? "record" : geometry ? "geometry" : picked ? "place" : "device";
        coordinateRule.setVisibility(key.equals("device") && addressRow.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        if (!arrangement.equals(key)) {
            arrangement = key;
            View[] order;
            if (key.equals("device")) order = new View[]{addressRow, coordinates, empty, essentials.group, observationTitle,
                    observations.group, timingTitle, timing, placeActions, rangeActions, technicalTitle, technical.group};
            else if (key.equals("record")) order = new View[]{coordinates, observationTitle, observations.group, placeActions, addressRow, essentials.group, empty, rangeActions, technicalTitle, technical.group};
            else if (key.equals("geometry")) order = new View[]{essentials.group, addressRow, placeActions, coordinates, empty, rangeActions, observationTitle, observations.group, technicalTitle, technical.group};
            else order = new View[]{addressRow, placeActions, coordinates, empty, essentials.group, rangeActions, observationTitle, observations.group, technicalTitle, technical.group};
            content.removeAllViews();
            for (View view : order) content.addView(view, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        updateGroups();
    }
    void placeStar(LinearLayout objectActions) {
        LinearLayout target = objectActions == null ? placeActions : objectActions;
        if (star.getParent() != target) {
            ((LinearLayout)star.getParent()).removeView(star);
            target.addView(star, objectActions == null ? target.getChildCount() : 0, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        }
        if (objectActions != null) ((LinearLayout.LayoutParams)star.getLayoutParams()).leftMargin = 0;
        boolean first = true;
        for (int i = 0; i < placeActions.getChildCount(); i++) {
            View child = placeActions.getChildAt(i);
            ((LinearLayout.LayoutParams)child.getLayoutParams()).leftMargin = first ? 0 : u.dp(8);
            if (child.getVisibility() == View.VISIBLE) first = false;
        }
        placeActions.setVisibility(first ? View.GONE : View.VISIBLE);
    }
    /** Stop at a complete control or fact when the first viewport would split the next one.
     * The scroll child retains its full measured height, including any fields below the fold. */
    int readingHeight(int limit) {
        if (content.getVisibility() != View.VISIBLE || content.getMeasuredHeight() <= limit) return limit;
        int y = content.getPaddingTop();
        int boundary = 0;
        for (int i = 0; i < content.getChildCount(); i++) {
            View item = content.getChildAt(i);
            if (item.getVisibility() == View.GONE) continue;
            y += ((LinearLayout.LayoutParams) item.getLayoutParams()).topMargin;
            if (item == observations.group || item == technical.group || item == essentials.group) {
                LinearLayout group = (LinearLayout) item;
                for (int j = 0; j < group.getChildCount(); j++) {
                    View row = group.getChildAt(j);
                    if (row.getVisibility() == View.GONE) continue;
                    y += row.getMeasuredHeight();
                    if (y > limit) break;
                    boundary = y;
                }
            } else {
                y += item.getMeasuredHeight();
                if (y <= limit && item != observationTitle && item != timingTitle && item != technicalTitle) boundary = y;
            }
            if (y > limit) break;
        }
        // Keep a heading with its first reading unless the preceding group
        // would leave less than half the available scrolling space.
        return boundary == 0 || boundary * 2 < limit ? limit : boundary;
    }
    private void updateGroups() {
        observationTitle.setVisibility(observations.group.getVisibility());
        technicalTitle.setVisibility(technical.group.getVisibility());
        View previous = null;
        for (int i = 0; i < content.getChildCount(); i++) {
            View view = content.getChildAt(i);
            if (view.getVisibility() == View.GONE) continue;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)view.getLayoutParams();
            int gap = 12;
            if (previous == null) gap = 0;
            else if (previous == observationTitle || previous == technicalTitle) gap = 6;
            else if (previous == timingTitle) gap = 8;
            else if (previous == coordinates || (previous == observations.group && view == timingTitle)) gap = 20;
            else if (previous == addressRow && view == coordinates) gap = 8;
            else if (previous == timing) gap = 18;
            if (lp.topMargin != u.dp(gap)) {
                lp.topMargin = u.dp(gap);
                view.requestLayout();
            }
            previous = view;
        }
    }
    private final class Facts {
        private final boolean secondary;
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        Facts(boolean secondary) { this.secondary = secondary; }
        final LinearLayout group = u.column();
        final List<LinearLayout> rows = new ArrayList<>();
        void render(List<Pair<Integer,String>> fields, Set<Integer> unavailable) {
            int count = fields.size();
            group.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
            while (rows.size() < count) {
                LinearLayout row = u.row();
                row.setPadding(0, u.dp(6), 0, u.dp(6));
                row.setMinimumHeight(u.dp(36));
                TextView name = u.text(13, u.sub, false), value = u.text(14, u.ink, false);
                name.setTypeface(medium);
                name.setPadding(0, 0, u.dp(12), 0); value.setGravity(Gravity.END);
                row.addView(name, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                row.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob) -> {
                    int maximum = Math.round((r-l) * .52f);
                    if (maximum > 0 && name.getMaxWidth() != maximum) name.setMaxWidth(maximum);
                });
                row.addView(value, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1)); group.addView(row); rows.add(row);
            }
            for (int i = 0; i < rows.size(); i++) {
                LinearLayout row = rows.get(i); row.setVisibility(i < count ? View.VISIBLE : View.GONE);
                if (i >= count) continue;
                if (i == count - 1) row.setForeground(null);
                else if (row.getForeground() == null) {
                    android.graphics.drawable.Drawable rule = InspectorOptics.rule(u.outline, Math.max(1, u.dp(1) / 2));
                    rule.setAlpha(192);
                    row.setForeground(rule);
                }
                Pair<Integer,String> field = fields.get(i);
                boolean missing = unavailable.contains(field.first);
                TextView value = (TextView)row.getChildAt(1);
                ((TextView)row.getChildAt(0)).setText(field.first);
                value.setText(field.second);
                value.setTextSize(secondary ? 12 : missing ? 13 : 14);
                value.setTypeface(secondary ? Typeface.MONOSPACE : missing ? Typeface.DEFAULT : medium);
                value.setTextColor(secondary ? u.sub : missing ? u.muted : u.ink);
                value.setTag("puntivia.mapFact." + u.context.getResources().getResourceEntryName(field.first).replace("pv_", ""));
            }
        }
    }
}

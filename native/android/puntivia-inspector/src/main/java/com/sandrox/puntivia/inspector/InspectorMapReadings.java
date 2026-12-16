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
    final TextView address, addressLink, nearby, route, star, axesCaption;
    final LinearLayout addressRow, rangeActions, placeActions;
    final TextView radius;
    final Switch range;
    private final InspectorViews u;
    private final TextView empty, observationTitle, technicalTitle;
    private final Facts essentials, observations, technical;
    private final TextView[] axes = new TextView[2], values = new TextView[2];
    private int starLabel;
    private boolean starred;
    private String arrangement = "";
    InspectorMapReadings(InspectorViews ui) {
        u = ui; content = u.column(); content.setPadding(0, 0, 0, u.dp(8));
        coordinates = u.column();
        LinearLayout coordinateHeading = u.row();
        axesCaption = u.text(11, u.sub, true);
        coordinateHeading.addView(axesCaption, new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        addressLink = u.text(12,u.accent,false); addressLink.setText(pv_map_address_details);
        addressLink.setGravity(Gravity.CENTER_VERTICAL); addressLink.setMinHeight(u.dp(48));
        addressLink.setPadding(u.dp(4),0,0,0);
        android.graphics.drawable.Drawable arrow = u.context.getDrawable(R.drawable.pv_chevron).mutate();
        arrow.setTint(u.accent); arrow.setBounds(0,0,u.dp(10),u.dp(10));
        addressLink.setCompoundDrawables(null,null,arrow,null); addressLink.setCompoundDrawablePadding(u.dp(6));
        u.makeAction(addressLink,"addressDetailsLink",0,android.graphics.Color.TRANSPARENT);
        addressLink.setVisibility(View.GONE); coordinateHeading.addView(addressLink); coordinates.addView(coordinateHeading);
        LinearLayout coordinateValues = u.row();
        words = u.column();
        for (int i = 0; i < 2; i++) {
            LinearLayout row = u.row(); axes[i] = u.text(12, u.sub, false); axes[i].setSingleLine(true);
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
        addressRow = u.row();
        TextView addressLabel = u.text(12, u.sub, false); addressLabel.setText(pv_map_address_details);
        LinearLayout addressText = u.column(); addressText.addView(addressLabel);
        address = u.text(14, u.ink, false); addressText.addView(address);
        addressRow.addView(addressText,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        LinearLayout.LayoutParams addressArrow = u.square(12); addressArrow.leftMargin = u.dp(8);
        addressRow.addView(u.icon(R.drawable.pv_chevron,u.sub),addressArrow);
        addressRow.setMinimumHeight(u.dp(48)); addressRow.setGravity(Gravity.CENTER_VERTICAL);
        u.makeAction(addressRow, "addressDetails", 0, android.graphics.Color.TRANSPARENT);
        essentials = new Facts(false); observations = new Facts(false); technical = new Facts(true);
        rangeActions = u.row(); rangeActions.setGravity(Gravity.CENTER_VERTICAL); rangeActions.setMinimumHeight(u.dp(48));
        rangeActions.setTag("puntivia.referenceRange");
        TextView rangeLabel = u.text(14,u.ink,false); rangeLabel.setText(pv_map_reference_range);
        rangeActions.addView(rangeLabel,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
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
        add(essentials.group); add(placeActions); add(addressRow); add(coordinates); add(empty); add(rangeActions);
        observationTitle = heading(pv_map_observations, "mapObservations"); add(observationTitle); add(observations.group);
        technicalTitle = heading(pv_history_technical, "mapTechnical"); add(technicalTitle); add(technical.group);
    }
    private TextView heading(int label, String id) {
        TextView title = u.text(12, u.sub, true); title.setText(label); title.setTag("puntivia." + id);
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
    private void add(View view) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT); lp.topMargin = u.dp(12); content.addView(view, lp);
    }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields) { update(point, picked, spoken, fields, Collections.emptyList()); }
    void update(GeoPoint point, boolean picked, String spoken, List<Pair<Integer, String>> fields, List<Pair<Integer, String>> extra) {
        nearby.setVisibility(point == null ? View.GONE : View.VISIBLE); star.setVisibility(point == null ? View.GONE : View.VISIBLE);
        route.setVisibility(point == null || !picked ? View.GONE : View.VISIBLE);
        placeActions.setVisibility(point == null ? View.GONE : View.VISIBLE);
        rangeActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        coordinates.setVisibility(point == null ? View.GONE : View.VISIBLE); empty.setVisibility(point == null ? View.VISIBLE : View.GONE);
        if (point != null) {
            axesCaption.setText(u.s(pv_geo_axes) + "   ·   " + InspectorCoordinateText.systemName(point.coordinateSystem));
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
        List<Pair<Integer,String>> main = new ArrayList<>(), more = new ArrayList<>(), raw = new ArrayList<>();
        for (Pair<Integer,String> field : fields) {
            if (primary.contains(field.first)) main.add(field);
            else more.add(field);
        }
        raw.addAll(extra); essentials.render(main); observations.render(more); technical.render(raw); updateGroups();
    }
    void setAddress(String value, String summary, boolean retry) {
        boolean compact = value != null && value.equals(summary);
        addressRow.setVisibility(value == null || compact ? View.GONE : View.VISIBLE);
        addressLink.setVisibility(compact ? View.VISIBLE : View.GONE);
        address.setVisibility(View.VISIBLE);
        address.setText(value == null ? "" : value);
        address.setContentDescription(value == null ? "" : u.s(pv_address) + " " + value);
        ((ImageView)addressRow.getChildAt(1)).setImageResource(retry ? R.drawable.pv_refresh : R.drawable.pv_chevron);
    }
    void showGeometry(boolean geometry) {
        content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), geometry ? 0 : u.dp(8));
        if (geometry) { empty.setVisibility(View.GONE); star.setVisibility(View.VISIBLE); nearby.setVisibility(View.GONE); route.setVisibility(View.GONE); placeActions.setVisibility(View.VISIBLE); }
        boolean first = true;
        for (TextView action : new TextView[]{route, nearby, star}) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)action.getLayoutParams();
            lp.leftMargin = !first && action.getVisibility() == View.VISIBLE ? u.dp(8) : 0;
            action.setLayoutParams(lp);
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
        observationTitle.setText(recorded ? pv_map_record_details : picked ? pv_map_reference_location : pv_map_observations);
        String key = recorded ? "record" : geometry ? "geometry" : picked ? "place" : "device";
        if (!arrangement.equals(key)) {
            arrangement = key;
            View[] order;
            if (key.equals("device")) order = new View[]{addressRow, coordinates, empty, essentials.group, observationTitle, observations.group, placeActions, rangeActions, technicalTitle, technical.group};
            else if (key.equals("record")) order = new View[]{coordinates, observationTitle, observations.group, placeActions, addressRow, essentials.group, empty, rangeActions, technicalTitle, technical.group};
            else if (key.equals("geometry")) order = new View[]{essentials.group, addressRow, placeActions, coordinates, empty, rangeActions, observationTitle, observations.group, technicalTitle, technical.group};
            else order = new View[]{addressRow, placeActions, coordinates, empty, essentials.group, rangeActions, observationTitle, observations.group, technicalTitle, technical.group};
            content.removeAllViews();
            for (View view : order) content.addView(view);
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
                if (y <= limit && item != observationTitle && item != technicalTitle) boundary = y;
            }
            if (y > limit) break;
        }
        // On short screens, preserving scrolling space takes priority over snapping a row.
        return boundary == 0 || limit - boundary > u.dp(56) ? limit : Math.min(limit, boundary + u.dp(4));
    }
    private void updateGroups() {
        observationTitle.setVisibility(observations.count == 0 ? View.GONE : View.VISIBLE);
        technicalTitle.setVisibility(technical.count == 0 ? View.GONE : View.VISIBLE);
        observations.group.setVisibility(observations.count > 0 ? View.VISIBLE : View.GONE);
        technical.group.setVisibility(technical.count > 0 ? View.VISIBLE : View.GONE);
        for (Facts facts : new Facts[]{observations, technical}) ((LinearLayout.LayoutParams)facts.group.getLayoutParams()).topMargin = u.dp(4);
        boolean first = true;
        for (int i = 0; i < content.getChildCount(); i++) {
            View view = content.getChildAt(i);
            if (view.getVisibility() == View.GONE) continue;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams)view.getLayoutParams();
            lp.topMargin = first ? 0 : view == observations.group || view == technical.group ? u.dp(4) : u.dp(12);
            first = false;
        }
    }
    private final class Facts {
        private final boolean secondary;
        Facts(boolean secondary) { this.secondary = secondary; }
        final LinearLayout group = u.column();
        final List<LinearLayout> rows = new ArrayList<>(); int count;
        void render(List<Pair<Integer,String>> fields) {
            count = fields.size(); group.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
            while (rows.size() < count) {
                LinearLayout row = u.row(); row.setGravity(Gravity.TOP); row.setPadding(0, u.dp(3), 0, u.dp(3));
                TextView name = u.text(12, u.sub, false), value = u.text(secondary ? 12 : 14, secondary ? u.sub : u.ink, !secondary);
                if (secondary) value.setTypeface(Typeface.MONOSPACE);
                else value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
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
                if (i < count) { ((TextView)row.getChildAt(0)).setText(fields.get(i).first); ((TextView)row.getChildAt(1)).setText(fields.get(i).second); row.getChildAt(1).setTag("puntivia.mapFact." + u.context.getResources().getResourceEntryName(fields.get(i).first).replace("pv_", "")); }
            }
        }
    }
}

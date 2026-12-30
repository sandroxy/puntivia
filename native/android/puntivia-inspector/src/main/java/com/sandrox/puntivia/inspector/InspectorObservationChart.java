package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.ObservationChartFace.*;

import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Native buttons above one continuous drawing keep scrolling, keyboard and TalkBack hit testing in sync. */
final class InspectorObservationChart extends ViewGroup {
    private final InspectorHistoryQuery query;
    private final ObservationChartFace face;
    private final Map<String, View> controls = new HashMap<>();
    private final Set<String> visible = new HashSet<>();
    private final Map<View, Integer> items = new HashMap<>();

    InspectorObservationChart(InspectorViews ui, InspectorHistoryQuery query) {
        super(ui.context);
        this.query = query;
        setTag("puntivia.observationChart");
        face = new ObservationChartFace(ui, query);
        addView(face);
    }

    String selectionLabel() {
        return face.selectionLabel();
    }

    void renderScope() {
        if (face.page == query.page)
            return;
        face.renderScope();
        syncActions();
    }

    private void navigate(int mode) {
        face.navigate(mode);
        syncActions();
    }

    private class Target extends Button {
        Target() {
            super(InspectorObservationChart.this.getContext(), null, 0);
            setBackground(null);
            setFocusable(true);
            setStateListAnimator(null);
        }
        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            Integer item = items.get(this);
            if (item == null)
                return;
            if (isPressed() || isFocused())
                face.pressed = item;
            else if (face.pressed == item)
                face.pressed = -1;
            face.invalidate();
        }
    }

    private void bind(int item, String id, String label, boolean selected, boolean enabled, Runnable action) {
        visible.add(id);
        View v = controls.get(id);
        if (v == null) {
            v = action == null ? new View(getContext()) : new Target();
            v.setTag("puntivia.overview." + id);
            v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            controls.put(id, v);
            addView(v);
        }
        items.put(v, item);
        v.setContentDescription(label);
        v.setSelected(selected);
        v.setEnabled(enabled);
        if (action != null)
            v.setOnClickListener(view -> {
                if (query.loading || query.page != face.page || !view.isEnabled() || controls.get(id) != view)
                    return;
                action.run();
            });
    }

    private void syncActions() {
        visible.clear();
        face.pressed = -1;
        ObservationDistribution d = face.data;
        boolean populated = d != null && d.total > 0;
        setVisibility(populated ? VISIBLE : GONE);
        if (populated)
            buildActions(d);
        controls.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey()))
                return false;
            items.remove(entry.getValue());
            removeView(entry.getValue());
            return true;
        });
        requestLayout();
    }

    private void buildActions(ObservationDistribution d) {
        InspectorViews u = face.u;
        if (face.mode == OVERVIEW) {
            if (d.hasFlow)
                bind(HEADER, "relations", u.s(R.string.pv_overview_flows), false, true, () -> navigate(RELATIONS));
            bind(EXPAND, "time", u.s(R.string.pv_overview_receipt), false, true, () -> navigate(TIME));
        } else {
            bind(HEADER, "overview", u.s(R.string.pv_overview_home), false, true, () -> {
                if (query.selection != null)
                    query.focus(query.category, query.outcome, null);
                navigate(OVERVIEW);
            });
        }
        bind(RESET, "total",
                u.s(R.string.pv_overview_all) + " " + face.num(d.total) + ", " + u.s(R.string.pv_overview_reset), false,
                true, () -> query.focus(null, null, null));
        for (int i = 0; i < 3; i++) {
            String kind = ObservationDistribution.kinds.get(i);
            int count = face.detail.counts[i];
            boolean selected = face.active == i;
            bind(i, kind, face.name(i) + " " + face.num(count), selected, count > 0 || selected,
                    () -> query.focus(selected ? null : kind, null, query.selection));
        }
        if (face.mode == TIME) {
            for (int i = 0; i < d.days.length; i++) {
                int count = amount(d.days[i]);
                boolean selected = i == face.period;
                ObservationDistribution.Focus interval =
                        new ObservationDistribution.Focus(d.boundaries.get(i), d.boundaries.get(i + 1));
                bind(DAY + i, "period." + i, d.periods.get(i) + " " + face.num(count), selected, count > 0 || selected,
                        () -> query.focus(query.category, null, selected ? null : interval));
            }
        } else if (face.mode == RELATIONS) {
            for (int i = 0; i < d.origins.size(); i++) {
                String key = d.origins.get(i);
                int count = amount(d.flows.get(key));
                boolean selected = i == face.origin;
                bind(SOURCE + i, "source." + key, face.reason(key) + " " + face.num(count), selected,
                        count > 0 || selected,
                        ()
                                -> query.focus(query.category, null,
                                        selected ? null : new ObservationDistribution.Focus(key)));
            }
        }
        for (int i = 0; i < face.keys.size(); i++) {
            String key = face.keys.get(i);
            boolean selected = Objects.equals(key, query.outcome);
            bind(REASON + i, face.breakdown == 1 ? key : "sourceSummary." + key,
                    face.reason(key) + " " + face.num(face.parts().get(key)), selected, true,
                    face.breakdown == 1 ? () -> query.focus("discarded", selected ? null : key, query.selection) : null);
        }
    }
    private int amount(int[] counts) {
        return face.active < 0 ? sum(counts) : counts[face.active];
    }

    // Geometry is in the drawing's logical units. Enlarge taps to the cell, never into a neighboring cell.
    private RectF bounds(int item, float w) {
        int mode = face.mode;
        float bottom = mode == RELATIONS ? face.extent : BASE;
        if (item == HEADER) {
            float span = mode == OVERVIEW ? (face.zh ? 136 : Math.min(164, w * .49f + 8)) : 98;
            return new RectF(w - span - 8, 4, w - 8, 50);
        }
        if (item == EXPAND)
            return new RectF(8, 216, w - 8, 290);
        if (item == RESET) {
            if (mode == TIME)
                return new RectF(4, 51, w - 4, 99);
            if (mode == RELATIONS)
                return new RectF(7, bottom - 34, w - 7, bottom);
            return new RectF(0, 54, w * .51f, 212);
        }
        if (item >= SOURCE) {
            float center = face.centers(true)[item - SOURCE];
            return new RectF(3, center - 25, w * .3f + 3, center + 25);
        }
        if (item >= DAY) {
            float step = (w - 28) / face.data.days.length;
            float x = 14 + step * (item - DAY);
            return new RectF(x, 100, 14 + step * (item - DAY + 1), 224);
        }
        if (item >= REASON) {
            float y = bottom + 48 + (item - REASON) * 44;
            return new RectF(0, y, w, y + 44);
        }
        if (mode == TIME) {
            float step = (w - 24) / 3, x = 12 + step * item;
            return new RectF(x, 225, 12 + step * (item + 1), 288);
        }
        if (mode == RELATIONS) {
            float center = face.centers(false)[item];
            return new RectF(w * .7f, center - 25, w, center + 25);
        }
        return new RectF(w * .511f, 56 + 52 * item, w, 108 + 52 * item);
    }

    @Override
    protected void onMeasure(int width, int height) {
        face.measure(width, height);
        setMeasuredDimension(face.getMeasuredWidth(), face.getMeasuredHeight());
        for (View child : controls.values()) {
            RectF r = bounds(items.get(child), getMeasuredWidth() / face.density);
            // Round shared edges once. Rounding a cell width independently can overlap its neighbor by a pixel.
            int w = Math.round(r.right*face.density) - Math.round(r.left*face.density);
            int h = Math.round(r.bottom*face.density) - Math.round(r.top*face.density);
            child.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }
    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        face.layout(0, 0, r - l, b - t);
        for (View child : controls.values()) {
            RectF rect = bounds(items.get(child), (r - l) / face.density);
            int x = Math.round(rect.left * face.density), y = Math.round(rect.top * face.density);
            child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
        }
    }
}

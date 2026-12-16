package com.sandrox.puntivia.inspector;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Map controls have opaque optical backing. The map itself is never a recording source. */
final class InspectorMapActions {
    final LinearLayout search, zoom;
    final ImageView settings;
    final TextView plus, minus;
    private final InspectorViews ui;
    private final View compassSpace;
    private final FrameLayout.LayoutParams bounds;
    private boolean ready;

    InspectorMapActions(InspectorViews ui) {
        this.ui = ui;
        search = ui.row();
        search.setPadding(ui.dp(14), 0, ui.dp(12), 0);
        search.addView(ui.icon(R.drawable.pv_input_search, ui.ink), ui.square(18));
        TextView prompt = ui.text(14, ui.ink, false);
        prompt.setText(pv_map_search_action);
        prompt.setPadding(ui.dp(9), 0, 0, 0);
        prompt.setMaxLines(1);
        prompt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        search.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        ui.makeAction(search, "mapSearch", 24, ui.dock);
        search.setContentDescription(ui.s(pv_map_search_action));
        surface(ui, search);
        ui.toolbar.addView(search, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        settings = ui.icon(R.drawable.pv_settings, ui.ink);
        settings.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13));
        settings.setContentDescription(ui.s(pv_map_settings));
        ui.makeAction(settings, "mapOptions", 24, ui.dock);
        surface(ui, settings);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        size.leftMargin = ui.dp(8);
        ui.toolbar.addView(settings, size);
        compassSpace = new View(ui.context);
        ui.toolbar.addView(compassSpace, new LinearLayout.LayoutParams(ui.dp(57), 1));
        zoom = ui.column();
        surface(ui, zoom);
        plus = step("+", pv_map_zoom_in, "mapZoomIn");
        View divider = new View(ui.context);
        divider.setBackgroundColor(ui.outline);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, 1);
        line.leftMargin = line.rightMargin = ui.dp(9);
        zoom.addView(divider, line);
        minus = step("−", pv_map_zoom_out, "mapZoomOut");
        bounds = new FrameLayout.LayoutParams(ui.dp(48), -2, Gravity.END | Gravity.TOP);
        bounds.rightMargin = ui.dp(16);
        zoom.setVisibility(View.GONE);
        ui.mapPage.addView(zoom, bounds);
    }

    static void surface(InspectorViews ui, View item) {
        surface(ui, item, InspectorOptics.material(ui, InspectorOptics.Material.GLASS, 24));
    }

    static void drawingAction(InspectorViews ui, TextView item) {
        InspectorActionButton.style(item, ui, false, false, 24, InspectorActionButton.Elevation.NAVIGATION);
        // Only enabled actions use the map material. Keep the shared disabled fill and outline.
        Drawable action = item.getBackground();
        item.setBackground(null);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, action);
        states.addState(android.util.StateSet.WILD_CARD, InspectorOptics.material(ui, InspectorOptics.Material.GLASS, 24));
        surface(ui, item, states);
    }

    private static void surface(InspectorViews ui, View item, Drawable background) {
        item.setForeground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ui.dark ? 0x28ffffff : 0x14000000),
                null, ui.shape(android.graphics.Color.WHITE, 24, false)));
        item.setBackground(background);
        item.setClipToOutline(true);
        item.setElevation(ui.dp(2));
    }

    private TextView step(String symbol, int label, String tag) {
        TextView button = ui.text(23, ui.ink, false);
        button.setText(symbol);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(ui.s(label));
        ui.makeAction(button, tag, 24, android.graphics.Color.TRANSPARENT);
        zoom.addView(button, ui.square(48));
        return button;
    }

    void editing(boolean active) {
        int visible = active ? View.GONE : View.VISIBLE;
        search.setVisibility(visible);
        settings.setVisibility(visible);
        compassSpace.setVisibility(visible);
        if (active) zoom.setVisibility(View.GONE);
    }

    void camera(boolean available, float level) {
        ready = available;
        plus.setEnabled(available && level < 22);
        minus.setEnabled(available && level > 4);
        plus.setAlpha(plus.isEnabled() ? 1 : .38f);
        minus.setAlpha(minus.isEnabled() ? 1 : .38f);
        position();
    }

    void position() {
        int top = ui.toolbar.getBottom() + ui.dp(12);
        int bottom = Math.min(ui.card.getTop(), ui.recenter.getTop());
        boolean fits = ready && search.getVisibility() == View.VISIBLE
                && bottom >= top + ui.dp(109) && ui.mapPage.getHeight() > ui.mapPage.getWidth();
        if (fits && bounds.topMargin != top) {
            bounds.topMargin = top;
            zoom.setLayoutParams(bounds);
        }
        zoom.setVisibility(fits ? View.VISIBLE : View.GONE);
    }
}

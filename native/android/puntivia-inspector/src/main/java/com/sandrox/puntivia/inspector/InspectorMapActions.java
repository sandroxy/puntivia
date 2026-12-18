package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Physical buttons and accessibility stay on the same target in both rendering modes. */
final class InspectorMapActions {
    final View search, zoom, settings;
    final TextView plus, minus;
    private final InspectorViews ui;
    private final View compassSpace;
    private final FrameLayout.LayoutParams bounds;
    private boolean ready;

    InspectorMapActions(InspectorViews ui) {
        this.ui = ui;
        LinearLayout field = ui.row();
        field.setBaselineAligned(false);
        field.setPadding(ui.dp(14), 0, ui.dp(12), 0);
        field.addView(ui.icon(R.drawable.pv_input_search, ui.ink), ui.square(18));
        TextView prompt = new TextView(ui.context) {
            private final String full = ui.s(pv_map_search_prompt);
            private final String compact = ui.s(pv_search_action);

            // Measure the full prompt even after a narrower window has selected the compact copy.
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
                boolean fits = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                        || Math.ceil(getPaint().measureText(full)) <= width;
                String label = fits ? full : compact;
                if (!label.contentEquals(getText())) setText(label);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        prompt.setTextSize(14);
        prompt.setTextColor(ui.ink);
        prompt.setIncludeFontPadding(false);
        prompt.setPadding(ui.dp(9), 0, 0, 0);
        prompt.setMaxLines(1);
        prompt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        field.addView(prompt, new LinearLayout.LayoutParams(0, -2, 1));
        search = surface(ui, field, "mapSearch");
        search.setContentDescription(ui.s(pv_map_search_action));
        ui.toolbar.addView(search, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        ImageView layers = ui.icon(R.drawable.pv_layer, ui.ink);
        layers.setPadding(ui.dp(11), ui.dp(11), ui.dp(11), ui.dp(11));
        settings = surface(ui, layers, "mapOptions");
        settings.setContentDescription(ui.s(pv_map_settings));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        size.leftMargin = ui.dp(8);
        ui.toolbar.addView(settings, size);
        compassSpace = new View(ui.context);
        ui.toolbar.addView(compassSpace, new LinearLayout.LayoutParams(ui.dp(57), 1));
        // Both buttons retain their own click semantics. Only the shared surface
        // reacts to pressure, using the children's native drawable states.
        LinearLayout steps = new LinearLayout(ui.context) {
            @Override public void childDrawableStateChanged(View child) {
                super.childDrawableStateChanged(child);
                if (!(getParent() instanceof View) || (child != plus && child != minus)) return;
                View surface = (View) getParent();
                boolean pressed = plus.isPressed() || minus.isPressed();
                if (pressed != surface.isPressed()) surface.setPressed(pressed);
            }
        };
        steps.setOrientation(LinearLayout.VERTICAL);
        plus = step(steps, "+", pv_map_zoom_in, "mapZoomIn");
        View divider = new View(ui.context);
        divider.setBackgroundColor(ui.outline);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, 1);
        line.leftMargin = line.rightMargin = ui.dp(9);
        steps.addView(divider, line);
        minus = step(steps, "−", pv_map_zoom_out, "mapZoomOut");
        zoom = surface(ui, steps, null);
        bounds = new FrameLayout.LayoutParams(ui.dp(48), -2, Gravity.END | Gravity.TOP);
        bounds.rightMargin = ui.dp(16);
        zoom.setVisibility(View.GONE);
        ui.mapPage.addView(zoom, bounds);
    }

    static View surface(InspectorViews ui, View content, String action) {
        FrameLayout plate = ui.glassOwner == null ? new FrameLayout(ui.context) : ui.glassOwner.mapSurface(ui);
        plate.addView(content, new FrameLayout.LayoutParams(-1, -1));
        if (action != null) {
            content.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            ui.makeAction(plate, action, 24, ui.dock);
        } else {
            // The zoom pair owns two distinct action targets in one non-clickable surface.
            plate.setBackground(ui.actionBackground(24, ui.dock));
        }
        return plate;
    }

    static void installDrawingToolbar(InspectorViews ui, TextView cancel, TextView undo, TextView save) {
        // Only visible actions take space. Editing a point omits Undo entirely.
        for (TextView button : new TextView[]{cancel, undo, save}) {
            button.setTextSize(13);
            button.setMaxLines(1);
            button.setPadding(ui.dp(6), 0, ui.dp(6), 0);
            InspectorActionButton.style(button, ui, button == save, false, 24, InspectorActionButton.Elevation.NAVIGATION);
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
            if (button != cancel) bounds.setMarginStart(ui.dp(8));
            ui.toolbar.addView(button, bounds);
        }
        InspectorActionButton.leadingIcon(undo, ui, R.drawable.pv_undo, 18, 6);
    }

    private TextView step(LinearLayout steps, String symbol, int label, String tag) {
        TextView button = ui.text(23, ui.ink, false);
        button.setText(symbol);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(ui.s(label));
        ui.markAction(button, tag);
        steps.addView(button, ui.square(48));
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

package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** A choice entry shows the current value; the shared sheet owns every selectable option. */
final class InspectorChoiceField {
    private final InspectorToolLayout layout;
    private final String title;
    private final String[] names, ids, hints;
    private final IntConsumer changed;
    private final InspectorToolLayout.Row row;
    private int selected;
    private int[] swatches;
    void swatches(int[] colors) {
        swatches = colors.clone();
        select(selected);
    }
    InspectorChoiceField(InspectorToolLayout layout, LinearLayout parent, String title, String id,
            String[] names, String[] ids, int selected, String hint, String[] hints, IntConsumer changed) {
        this.layout = layout; this.title = title; this.names = names; this.ids = ids;
        this.hints = hints; this.changed = changed;
        LinearLayout entry = layout.u.column();
        // A choice inside an existing group is a row, not another rounded card.
        if (parent.getBackground() == null) entry.setBackground(InspectorOptics.rule(layout.u.outline, 1));
        entry.setClipToOutline(true);
        entry.setTag(R.id.pv_group_surface,true);
        row = layout.row(entry, id, title, hint, R.drawable.pv_down, this::show);
        parent.addView(entry);
        select(selected);
    }
    void select(int index) {
        selected = index;
        if (swatches != null && index >= 0 && index < swatches.length) {
            android.graphics.drawable.GradientDrawable swatch = layout.u.shape(swatches[index], 8, true);
            swatch.setBounds(0, 0, layout.u.dp(16), layout.u.dp(16));
            row.value.setCompoundDrawablePadding(layout.u.dp(8));
            row.value.setCompoundDrawablesRelative(swatch, null, null, null);
        }
        row.value(index >= 0 && index < names.length ? names[index] : layout.u.s(R.string.pv_unset_value));
    }
    private void show() {
        InspectorViews ui = layout.u;
        InspectorSheet sheet = new InspectorSheet(ui, title);
        sheet.content.addView(new InspectorChoiceOptions(layout, names, ids, hints, selected, null, swatches, index -> {
            sheet.dialog.dismiss(); select(index); changed.accept(index);
        }));
        sheet.show();
    }
}

/** Choice rows can remain open while a draft is edited or be used by a dismissing menu. */
final class InspectorChoiceOptions extends LinearLayout {
    private final InspectorToolLayout layout;
    private final java.util.List<InspectorToolLayout.Row> rows = new java.util.ArrayList<>();
    private final java.util.List<TextView> marks = new java.util.ArrayList<>();
    InspectorChoiceOptions(InspectorToolLayout layout, String[] names, String[] ids, String[] hints,
            int selected, IntConsumer changed) {
        this(layout, names, ids, hints, selected, null, changed);
    }
    InspectorChoiceOptions(InspectorToolLayout layout, String[] names, String[] ids, String[] hints,
            int selected, boolean[] navigation, IntConsumer changed) {
        this(layout, names, ids, hints, selected, navigation, null, changed);
    }
    InspectorChoiceOptions(InspectorToolLayout layout, String[] names, String[] ids, String[] hints,
            int selected, boolean[] navigation, int[] swatches, IntConsumer changed) {
        super(layout.u.context); this.layout = layout; setOrientation(VERTICAL);
        setTag(R.id.pv_row_container,true);
        InspectorViews ui = layout.u;
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            InspectorToolLayout.Row row = layout.row(this, ids[i], names[i],
                    hints != null && i < hints.length ? hints[i] : "", 0, 0, () -> { select(index); changed.accept(index); });
            row.view.setPadding(0, ui.dp(14), 0, ui.dp(14));
            if (swatches != null && i < swatches.length) {
                android.view.View swatch = new android.view.View(ui.context);
                swatch.setBackground(ui.shape(swatches[i], 12, false));
                swatch.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24));
                bounds.rightMargin = ui.dp(12); row.view.addView(swatch, 0, bounds);
            }
            TextView mark = ui.text(18, ui.dark ? ui.ink : ui.accent, true);
            mark.setGravity(Gravity.CENTER); mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (navigation != null && navigation[i]) {
                android.widget.ImageView arrow = ui.icon(R.drawable.pv_chevron, ui.sub);
                arrow.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
                arrow.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                row.view.addView(arrow, ui.square(24));
            } else row.view.addView(mark, ui.square(24));
            rows.add(row); marks.add(mark);
        }
        select(selected);
    }
    void reading(int index, String value) {
        InspectorToolLayout.Row row = rows.get(index);
        row.value(value);
        row.value.setTextColor(layout.u.ink);
        row.value.setTextSize(14);
        row.value.setPadding(layout.u.dp(10),0,layout.u.dp(10),0);
        row.value.setFontFeatureSettings("tnum");
    }
    private void select(int selected) {
        for (int i = 0; i < rows.size(); i++) {
            InspectorToolLayout.Row row = rows.get(i);
            row.view.setSelected(i == selected);
            row.name.setTextColor(i == selected && !layout.u.dark ? layout.u.accent : layout.u.ink);
            row.name.setTypeface(null, i == selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            marks.get(i).setText(i == selected ? "✓" : "");
        }
    }
}

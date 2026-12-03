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
    InspectorChoiceField(InspectorToolLayout layout, LinearLayout parent, String title, String id,
            String[] names, String[] ids, int selected, String hint, String[] hints, IntConsumer changed) {
        this.layout = layout; this.title = title; this.names = names; this.ids = ids;
        this.hints = hints; this.changed = changed;
        LinearLayout entry = layout.u.column();
        // A choice inside an existing group is a row, not another rounded card.
        if (parent.getBackground() == null) entry.setBackground(layout.u.shape(layout.u.surface, 16, false));
        entry.setClipToOutline(true);
        row = layout.row(entry, id, title, hint, R.drawable.pv_down, this::show);
        parent.addView(entry);
        select(selected);
    }
    void select(int index) {
        selected = index;
        row.value(index >= 0 && index < names.length ? names[index] : layout.u.s(R.string.pv_unset_value));
    }
    private void show() {
        InspectorViews ui = layout.u;
        InspectorSheet sheet = new InspectorSheet(ui, title);
        LinearLayout options = ui.column(); sheet.content.addView(options);
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            InspectorToolLayout.Row item = layout.row(options, ids[i], names[i],
                    hints != null && i < hints.length ? hints[i] : "", 0, 0, () -> {
                        sheet.dialog.dismiss(); select(index); changed.accept(index);
                    });
            item.view.setSelected(i == selected);
            item.view.setPadding(0, ui.dp(14), 0, ui.dp(14));
            item.name.setTextColor(i == selected && !ui.dark ? ui.accent : ui.ink);
            if (i == selected) item.name.setTypeface(item.name.getTypeface(), android.graphics.Typeface.BOLD);
            TextView mark = ui.text(18, ui.dark ? ui.ink : ui.accent, true);
            mark.setText(i == selected ? "✓" : ""); mark.setGravity(Gravity.CENTER);
            mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.view.addView(mark, ui.square(24));
        }
        sheet.show();
    }
}

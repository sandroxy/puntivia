package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.inspector.InspectorDisplay.Field;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorPreferences {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorDisplay prefs;
    InspectorPreferences(PuntiviaInspectorActivity host, InspectorToolLayout layout) {
        this.host = host;
        this.layout = layout;
        ui = host.ui;
        prefs = host.display;
    }
    void show() {
        boolean embedded = !host.standaloneMap();
        String follow = ui.s(embedded ? pv_follow_host : pv_follow_system);
        layout.note(ui.s(embedded ? pv_display_host_scope : pv_display_scope));
        layout.section(pv_display_language);
        LinearLayout languages = layout.panel();
        for (String code : new String[] {"auto", "zh-Hans", "en"}) {
            boolean selected = prefs.choice(Field.LANGUAGE).equals(code);
            String title = code.equals("auto") ? follow : code.equals("en") ? "English" : "简体中文";
            String hint = code.equals("auto")
                    ? (prefs.inheritedLanguage().getLanguage().equals("zh") ? "简体中文" : "English")
                    : "";
            InspectorToolLayout.Row row = layout.row(languages, "display.language." + code, title, "", 0, null);
            row.value(hint);
            TextView mark = layout.text(selected ? "✓" : "", 11, ui.surface, true);
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(ui.shape(selected ? ui.accent : ui.surface, 10, true));
            LinearLayout.LayoutParams size = layout.lp(17, 17);
            size.leftMargin = ui.dp(10);
            row.view.addView(mark, size);
            layout.tap(row.view, "display.language." + code, () -> prefs.choose(Field.LANGUAGE, code));
            row.view.setSelected(selected);
        }
        layout.section(pv_display_appearance);
        LinearLayout modes = strip(ui.wash);
        for (String code : new String[] {"auto", "light", "dark"}) {
            boolean selected = prefs.choice(Field.APPEARANCE).equals(code);
            String label = code.equals("auto") ? follow + "\n" + ui.s(prefs.inheritedDark() ? pv_dark : pv_light)
                                               : ui.s(code.equals("dark") ? pv_dark : pv_light);
            TextView option = layout.text(label, 13, selected ? ui.accent : ui.ink, selected);
            option.setGravity(Gravity.CENTER);
            if (selected)
                option.setBackground(ui.shape(ui.surface, 10, false));
            choice(modes, option, Field.APPEARANCE, code, selected, label);
        }
        layout.section(pv_display_color);
        LinearLayout colors = strip(ui.surface);
        String[] palette =
                embedded ? new String[] {"auto", "clay", "pine", "lake"} : new String[] {"clay", "pine", "lake"};
        for (String color : palette) {
            String value = !embedded && color.equals("clay") ? "auto" : color;
            boolean selected = prefs.choice(Field.ACCENT).equals(value);
            String label = color.equals("auto") ? follow
                                                : ui.s(color.equals("pine")              ? pv_pine
                                                                  : color.equals("lake") ? pv_lake
                                                                                         : pv_clay);
            LinearLayout option = ui.row();
            option.setGravity(Gravity.CENTER);
            TextView swatch = layout.text(selected ? "✓" : "", 10, ui.surface, true);
            swatch.setGravity(Gravity.CENTER);
            int paint = color.equals("auto") && host.inspectorAccentColor() != null
                    ? host.inspectorAccentColor()
                    : InspectorDisplay.swatch(color, ui.dark);
            swatch.setBackground(ui.shape(paint, 8, false));
            option.addView(swatch, ui.square(15));
            TextView name = layout.text(label, 12, ui.ink, selected);
            name.setPadding(ui.dp(4), 0, 0, 0);
            option.addView(name);
            if (selected) {
                android.graphics.drawable.GradientDrawable border = ui.shape(ui.surface, 10, false);
                border.setStroke(ui.dp(1), ui.accent);
                option.setBackground(border);
            }
            choice(colors, option, Field.ACCENT, value, selected, label);
        }
        if (prefs.changed())
            layout.button(layout.page, embedded ? pv_reset_host : pv_reset_display, "display.reset", R.drawable.pv_back,
                    prefs::reset, false);
    }
    private LinearLayout strip(int color) {
        LinearLayout row = ui.row();
        row.setBackground(ui.shape(color, 15, true));
        layout.pad(row, 4, 4);
        layout.page.addView(row);
        return row;
    }
    private void choice(LinearLayout group, View item, Field field, String value, boolean selected, String label) {
        item.setMinimumHeight(ui.dp(48));
        item.setSelected(selected);
        item.setContentDescription(label);
        group.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        layout.tap(item, "display." + field.name().toLowerCase(java.util.Locale.ROOT) + "." + value,
                () -> prefs.choose(field, value));
    }
}

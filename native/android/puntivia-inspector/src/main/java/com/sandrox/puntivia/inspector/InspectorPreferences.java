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
        layout.secondary(embedded ? pv_reset_host : pv_reset_display, "display.reset", () -> {
            boolean changed = prefs.changed();
            prefs.reset();
            host.notification.show(layout.surface, changed ? InspectorNotification.Kind.SUCCESS : InspectorNotification.Kind.INFO,
                    host.ui.s(changed ? pv_display_restored : pv_display_unchanged));
        });
        layout.section(pv_language_section);
        choice(Field.LANGUAGE, pv_display_language, new String[]{"auto", "zh-Hans", "en"},
                new String[]{follow, "简体中文", "English"},
                new String[]{prefs.inheritedLanguage().getLanguage().equals("zh") ? "简体中文" : "English", "", ""});
        layout.section(pv_appearance_section);
        choice(Field.APPEARANCE, pv_display_appearance, new String[]{"auto", "light", "dark"},
                new String[]{follow, ui.s(pv_light), ui.s(pv_dark)},
                new String[]{ui.s(prefs.inheritedDark() ? pv_dark : pv_light), "", ""});
        InspectorChoiceField accent = choice(Field.ACCENT, pv_display_color,
                embedded ? new String[]{"auto", "gold", "blue", "silver"} : new String[]{"auto", "blue", "silver"},
                embedded ? new String[]{follow, ui.s(pv_gold), ui.s(pv_blue), ui.s(pv_silver)} : new String[]{ui.s(pv_gold), ui.s(pv_blue), ui.s(pv_silver)}, null);
        int gold = InspectorDisplay.swatch("gold", ui.dark), blue = InspectorDisplay.swatch("blue", ui.dark), silver = InspectorDisplay.swatch("silver", ui.dark);
        Integer inherited = host.inspectorAccentColor();
        accent.swatches(embedded ? new int[]{inherited == null ? gold : inherited, gold, blue, silver} : new int[]{gold, blue, silver});
        layout.gap(layout.page, 20);
        layout.receipt(ui.s(embedded ? pv_display_host_scope : pv_display_scope), "display.scope");
    }
    private InspectorChoiceField choice(Field field, int title, String[] values, String[] names, String[] hints) {
        if (field == Field.ACCENT) layout.line(layout.page, 0);
        String id = "display." + field.name().toLowerCase(java.util.Locale.ROOT);
        String[] ids = new String[values.length]; int current = 0;
        for (int i = 0; i < values.length; i++) {
            ids[i] = id + "." + values[i];
            if (values[i].equals(prefs.choice(field))) current = i;
        }
        return new InspectorChoiceField(layout, layout.page, ui.s(title), id, names, ids, current,
                "", hints, index -> prefs.choose(field, values[index]));
    }
}

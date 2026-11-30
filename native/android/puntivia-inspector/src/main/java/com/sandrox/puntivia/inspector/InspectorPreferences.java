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
        layout.note(ui.s(embedded ? pv_display_host_scope : pv_display_scope) + " " + ui.s(pv_applies_immediately));
        choice(Field.LANGUAGE, pv_display_language, new String[]{"auto", "zh-Hans", "en"},
                new String[]{follow, "简体中文", "English"},
                new String[]{prefs.inheritedLanguage().getLanguage().equals("zh") ? "简体中文" : "English", "", ""});
        choice(Field.APPEARANCE, pv_display_appearance, new String[]{"auto", "light", "dark"},
                new String[]{follow, ui.s(pv_light), ui.s(pv_dark)},
                new String[]{ui.s(prefs.inheritedDark() ? pv_dark : pv_light), "", ""});
        choice(Field.ACCENT, pv_display_color,
                embedded ? new String[]{"auto", "clay", "pine", "lake"} : new String[]{"auto", "pine", "lake"},
                embedded ? new String[]{follow, ui.s(pv_clay), ui.s(pv_pine), ui.s(pv_lake)} : new String[]{ui.s(pv_clay), ui.s(pv_pine), ui.s(pv_lake)}, null);
        if (prefs.changed()) {
            layout.gap(layout.page, 12);
            layout.button(layout.page, embedded ? pv_reset_host : pv_reset_display, "display.reset", R.drawable.pv_back, prefs::reset, false);
        }
    }
    private void choice(Field field, int title, String[] values, String[] names, String[] hints) {
        layout.gap(layout.page, 12);
        String id = "display." + field.name().toLowerCase(java.util.Locale.ROOT);
        String[] ids = new String[values.length]; int current = 0;
        for (int i = 0; i < values.length; i++) {
            ids[i] = id + "." + values[i];
            if (values[i].equals(prefs.choice(field))) current = i;
        }
        new InspectorChoiceField(layout, layout.page, ui.s(title), id, names, ids, current,
                "", hints, index -> prefs.choose(field, values[index]));
    }
}

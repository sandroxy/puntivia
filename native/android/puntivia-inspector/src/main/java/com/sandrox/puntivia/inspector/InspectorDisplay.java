package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.ContextThemeWrapper;
import java.util.Locale;

/** Display overrides belong to this panel. Only the standalone inspector persists its choices. */
final class InspectorDisplay {
    enum Field { LANGUAGE, APPEARANCE, ACCENT }
    private final PuntiviaInspectorActivity host;
    private final SharedPreferences storage;
    private final java.util.EnumMap<Field, String> choices = new java.util.EnumMap<>(Field.class);

    InspectorDisplay(PuntiviaInspectorActivity host) {
        this.host = host;
        storage = host.standaloneMap() ? host.getSharedPreferences("puntivia.inspector.display", Context.MODE_PRIVATE)
                                       : null;
        if (storage != null)
            for (Field field : Field.values()) setLocal(field, storage.getString(field.name(), "auto"));
    }
    private void setLocal(Field field, String value) {
        if ("auto".equals(value) || value == null)
            choices.remove(field);
        else
            choices.put(field, value);
    }
    String choice(Field field) {
        return choices.getOrDefault(field, "auto");
    }
    boolean changed() {
        return !choices.isEmpty();
    }
    void choose(Field field, String value) {
        setLocal(field, value);
        if (storage != null)
            storage.edit().putString(field.name(), value).apply();
        host.refreshDisplay();
    }
    void reset() {
        choices.clear();
        if (storage != null)
            storage.edit().clear().apply();
        host.refreshDisplay();
    }
    Locale inheritedLanguage() {
        Locale supplied = host.inspectorLanguage();
        return supplied == null ? host.getResources().getConfiguration().getLocales().get(0) : supplied;
    }
    boolean inheritedDark() {
        Boolean supplied = host.inspectorDarkAppearance();
        return supplied != null ? supplied
                                : (host.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES;
    }
    boolean dark() {
        String mode = choice(Field.APPEARANCE);
        return mode.equals("auto") ? inheritedDark() : mode.equals("dark");
    }
    static int swatch(String name, boolean night) {
        switch (name) {
            case "pine":
                return 0xff35614c;
            case "lake":
                return 0xff286080;
            default:
                return 0xff42180b;
        }
    }
    int accent() {
        Integer provided = host.inspectorAccentColor();
        return choice(Field.ACCENT).equals("auto") && provided != null ? provided
                                                                       : swatch(choice(Field.ACCENT), dark());
    }
    Context context() {
        String language = choice(Field.LANGUAGE);
        Configuration override = new Configuration();
        override.fontScale = Math.min(1.3f, host.getResources().getConfiguration().fontScale);
        override.setLocale(language.equals("auto") ? inheritedLanguage() : Locale.forLanguageTag(language));
        override.uiMode = (host.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (dark() ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        ContextThemeWrapper context = new ContextThemeWrapper(host,
                dark() ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        context.applyOverrideConfiguration(override);
        return context;
    }
}

package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** Official industry tags are search preferences; the picker never claims strict filtering. */
final class InspectorPlaceCategory {
    private final InspectorToolLayout layout;
    private final InspectorPlaceSearch search;
    private final JSONArray groups;
    private final boolean chinese;
    private final Runnable changed;
    InspectorPlaceCategory(InspectorToolLayout layout, InspectorPlaceSearch search, Runnable changed) {
        this.changed = changed;
        this.layout = layout; this.search = search;
        chinese = layout.u.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        try (InputStream input = layout.u.context.getAssets().open("place-categories.json")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
            groups = new JSONArray(bytes.toString(StandardCharsets.UTF_8.name()));
        } catch (Exception error) { throw new IllegalStateException("Invalid POI categories", error); }
    }
    private String name(JSONObject value) { return value.optString(chinese ? "tag" : "en"); }
    private String label() {
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            if (group.optString("tag").equals(search.categoryTag)) return name(group);
            JSONArray children = group.optJSONArray("children");
            for (int j = 0; j < children.length(); j++) {
                JSONObject child = children.optJSONObject(j);
                if (child.optString("tag").equals(search.categoryTag)) return name(group) + " · " + name(child);
            }
        }
        return layout.u.s(pv_category_all);
    }
    void render() {
        InspectorToolLayout.Row entry = layout.row(layout.panel(), "placeCategory", layout.u.s(pv_place_category), "", R.drawable.pv_down, () -> show());
        entry.value(label());
    }
    private void show() {
        InspectorSheet sheet = new InspectorSheet(layout.u, layout.u.s(pv_place_category));
        root(sheet); sheet.show();
    }
    private void select(InspectorSheet sheet, String tag) {
        search.categoryTag = tag; search.edited(false); sheet.dialog.dismiss();
        changed.run();
    }
    private void root(InspectorSheet sheet) {
        sheet.content.removeAllViews();
        sheet.content.addView(layout.text(layout.u.s(pv_category_preference_hint), 12, layout.u.sub, false));
        layout.gap(sheet.content, 8);
        String[] names = new String[groups.length()+1], ids = new String[names.length];
        boolean[] navigation = new boolean[names.length];
        names[0] = layout.u.s(pv_category_all); ids[0] = "category.all";
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            names[i+1] = name(group); ids[i+1] = "category." + group.optString("tag"); navigation[i+1] = true;
        }
        sheet.content.addView(new InspectorChoiceOptions(layout, names, ids, null,
            search.categoryTag.isEmpty() ? 0 : -1, navigation, index -> {
                if (index == 0) select(sheet, "");
                else children(sheet, groups.optJSONObject(index-1));
            }));
    }
    private void children(InspectorSheet sheet, JSONObject group) {
        sheet.content.removeAllViews();
        InspectorToolLayout.Row back = layout.command(sheet.content, "categoryBack", layout.u.s(pv_category_back), "", R.drawable.pv_back, false, () -> root(sheet));
        back.view.setPadding(0, layout.u.dp(14), 0, layout.u.dp(14));
        back.view.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        layout.gap(sheet.content, 8);
        JSONArray children = group.optJSONArray("children");
        String[] names = new String[children.length()+1], ids = new String[names.length], tags = new String[names.length];
        tags[0] = group.optString("tag"); names[0] = layout.u.s(pv_category_entire) + " · " + name(group);
        int selected = -1;
        for (int i = 0; i < names.length; i++) {
            if (i > 0) { JSONObject child = children.optJSONObject(i-1); tags[i] = child.optString("tag"); names[i] = name(child); }
            ids[i] = "category." + tags[i]; if (tags[i].equals(search.categoryTag)) selected = i;
        }
        sheet.content.addView(new InspectorChoiceOptions(layout, names, ids, null, selected, index -> select(sheet, tags[index])));
    }
}

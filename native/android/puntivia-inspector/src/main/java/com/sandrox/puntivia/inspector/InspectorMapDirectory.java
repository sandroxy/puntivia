package com.sandrox.puntivia.inspector;

import android.content.Intent;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorTools.Page;

final class InspectorMapDirectory {
    private static final int[] GROUPS = {pv_layer_group, pv_controls_group, pv_drawing_group, pv_search_group,
            pv_route_group, pv_navigation_group, pv_utilities_group};
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final List<JSONObject> entries = new ArrayList<>();
    private final Set<Integer> expanded = new HashSet<>();
    private final Runnable showMap;
    private String search = "";
    private LinearLayout results;
    private JSONObject selected;
    InspectorMapDirectory(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        showMap = host::projectMap;
        this.tools = tools;
        this.layout = layout;
        try (InputStream input = layout.u.context.getAssets().open("map-guides.json");
                java.util.Scanner scanner = new java.util.Scanner(input, "UTF-8")) {
            JSONArray json = new JSONArray(scanner.useDelimiter("\\A").next());
            for (int i = 0; i < json.length(); i++) entries.add(json.getJSONObject(i));
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Invalid map guide resource", error);
        }
    }
    String title() {
        return selected == null ? layout.u.s(pv_map_feature) : label(selected);
    }
    private String label(JSONObject item) {
        boolean zh = layout.u.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        return item.optString(zh ? "name" : "en");
    }
    void show() {
        layout.section(layout.u.s(pv_map_catalog), Integer.toString(entries.size()));
        InspectorInputField field = new InspectorInputField(layout.u, layout.u.s(pv_directory_search), layout.u.s(pv_directory_search)).search();
        EditText input = field.edit;
        input.setText(search); input.setTag("puntivia.mapDirectorySearch");
        layout.page.addView(field);
        layout.gap(layout.page, 14);
        results = layout.panel();
        filter();
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(Editable value) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                search = value.toString();
                filter();
            }
        });
    }
    private void task(LinearLayout group, String id, int name, Page page) {
        layout.row(group, id, layout.u.s(name),
                page == Page.MAP_SEARCH       ? layout.u.s(pv_hint_places)
                        : page == Page.ROUTES ? layout.u.s(pv_hint_routes)
                                              : "",
                R.drawable.pv_chevron, () -> tools.open(page));
    }
    private void filter() {
        results.removeAllViews();
        String query = search.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < GROUPS.length; i++) {
            final int group = i;
            List<JSONObject> matches = new ArrayList<>();
            for (JSONObject item : entries)
                if (item.optInt("group") == group
                        && (item.optString("id") + " " + item.optString("name") + " " + item.optString("en"))
                                .toLowerCase(Locale.ROOT)
                                .contains(query))
                    matches.add(item);
            if (matches.isEmpty())
                continue;
            InspectorToolLayout.Row row =
                    layout.row(results, "mapGroup." + i, layout.u.s(GROUPS[i]), "",
                            !query.isEmpty() || expanded.contains(i) ? R.drawable.pv_up : R.drawable.pv_down, () -> {
                        if (!expanded.add(group))
                            expanded.remove(group);
                        filter();
                    });
            row.value(Integer.toString(matches.size()));
            if (!query.isEmpty() || expanded.contains(i))
                for (JSONObject item : matches) {
                    String id = item.optString("id");
                    layout.row(results, "guide." + id, label(item), "", R.drawable.pv_chevron, () -> {
                              selected = item;
                              tools.open(Page.GUIDE);
                          }).value(id);
                }
        }
        if (results.getChildCount() == 0)
            layout.row(results, "noMatches", layout.u.s(pv_no_matches), "", 0, null);
    }
    void detail() {
        if (selected == null)
            return;
        layout.section(GROUPS[selected.optInt("group")]);
        String task = selected.optString("task");
        layout.row(layout.panel(), "feature", label(selected),
                      layout.u.s(task.equals("navigation") ? pv_nav_notice : pv_component_conditions), 0, null)
                .value(selected.optString("id"));
        String preset = selected.optString("preset");
        if (task.equals("search") && !preset.equals("suggest"))
            destination("guide.open", pv_sample_query, () -> tools.samples.openQuery(preset, label(selected)));
        Page target;
        switch (task) {
            case "mapfloor": target = Page.MAP_SETTINGS; break;
            case "packs":
                target = Page.OFFLINE_MAPS;
                break;
            case "places":
                target = preset.equals("reverse") ? null : Page.MAP_SEARCH;
                break;
            case "search":
                target = null;
                break;
            case "routes":
                target = Page.ROUTES;
                break;
            case "condition":
                layout.note(layout.u.s(pv_map_rights));
                target = null;
                break;
            case "navigation":
                target = Page.NAV_CONDITIONS;
                break;
            case "advanced":
                target = preset.equals("cluster") ? Page.SAMPLE_CLUSTER : preset.equals("heat") ? Page.SAMPLE_HEAT : Arrays.asList("track","trail","motion").contains(preset) ? Page.SAMPLE_TRACE : null;
                if (target == null)
                    layout.note(layout.u.s(pv_advanced_resources));
                break;
            case "utilities":
                target = preset.equals("measure") ? Page.TWO_POINT_DISTANCE : preset.equals("favorite") ? Page.SAMPLE_FAVORITES : preset.equals("contain") ? Page.MAP_LAB : null;
                break;
            default:
                target = (task.equals("canvas") && preset.equals("normal"))
                    || (task.equals("controls") && (preset.equals("gesture") || preset.equals("traffic"))) ? Page.MAP_SETTINGS : Page.MAP_LAB;
        }
        if (selected.optString("id").equals("A01"))
            destination("guide.open", pv_map, showMap);
        else if (target != null)
            destination("guide.open", tools.samples.titleResource(target) != 0 ? tools.samples.titleResource(target) : tools.title(target), () -> tools.open(target));
        destination("guide.provider", pv_guide_entry, () -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(selected.optString("url")));
            if (intent.resolveActivity(layout.u.context.getPackageManager()) != null)
                layout.u.context.startActivity(intent);
        });
    }
    private void destination(String id, int title, Runnable action) {
        layout.gap(layout.page, 12);
        layout.row(layout.panel(), id, layout.u.s(title), "", R.drawable.pv_chevron, action);
    }
}

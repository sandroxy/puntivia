package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.widget.*;
import com.baidu.mapapi.favorite.FavoritePoiInfo;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.MapUtilities;
import java.util.*;
import org.json.*;

/** Reference samples own their inputs and SDK resources; map overlays survive tab changes until ended. */
final class InspectorCapabilitySamples {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorGuideSearch query;
    private MapUtilities utilities;
    private final EnumMap<Page, InspectorPlace> points = new EnumMap<>(Page.class);
    private final EnumMap<Page, String> results = new EnumMap<>(Page.class);
    private TextView output, endButton;
    private TextView reminderStart, reminderStop;
    private InspectorToolLayout.Row renderResult, easting, northing;
    private BaiduMercator.Point projection;
    private LinearLayout favorites;
    private LinearLayout projectionBlock;
    private InspectorToolLayout.Row pointRow;
    private String preset = "", queryTitle = "";
    private EditText radius;
    private String radiusText = "";
    private boolean reminding;
    private InspectorDrawing.Shape geometry;
    void selectRegion(InspectorDrawing.Shape shape) {
        geometry = shape;
        results.remove(Page.REGION_GEOMETRY);
    }
    InspectorCapabilitySamples(
        PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        query = new InspectorGuideSearch(host, layout);
    }
    boolean handles(Page page) {
        return titleResource(page) != 0;
    }
    int titleResource(Page page) {
        switch (page) {
            case SAMPLE_CLUSTER:
                return pv_sample_cluster;
            case SAMPLE_HEAT:
                return pv_sample_heat;
            case SAMPLE_TRACE:
                return pv_sample_trace;
            case SAMPLE_PROJECTION:
                return pv_sample_projection;
            case SAMPLE_FAVORITES:
                return pv_sample_favorites;
            case SAMPLE_QUERY:
                return pv_sample_query;
            case SAMPLE_REMINDER:
                return pv_sample_reminder;
            case SAMPLE_WEB:
                return pv_sample_web;
            case REGION_GEOMETRY:
                return pv_region_geometry;
            default:
                return 0;
        }
    }
    String title() {
        return tools.page == Page.SAMPLE_QUERY ? queryTitle : s(titleResource(tools.page));
    }
    private String s(int key) {
        return host.ui.s(key);
    }
    private void link(LinearLayout group, Page page) {
        layout.row(group, host.getResources().getResourceEntryName(titleResource(page)).substring(3),
            s(titleResource(page)), "", R.drawable.pv_chevron, () -> tools.open(page));
    }
    void menu() {
        layout.section(pv_sample_rendering);
        LinearLayout render = layout.panel();
        link(render, Page.SAMPLE_CLUSTER);
        link(render, Page.SAMPLE_HEAT);
        link(render, Page.SAMPLE_TRACE);
        layout.section(pv_sample_coordinates);
        link(layout.panel(), Page.SAMPLE_PROJECTION);
        layout.section(pv_sample_host);
        LinearLayout hosts = layout.panel();
        link(hosts, Page.SAMPLE_FAVORITES);
        link(hosts, Page.SAMPLE_REMINDER);
        link(hosts, Page.SAMPLE_WEB);
        if (!host.standaloneMap())
            layout.row(hosts, "requests", s(pv_requests), s(pv_embedded_request_hint), R.drawable.pv_chevron,
                () -> tools.open(Page.REQUESTS));
        layout.section(pv_sample_queries);
        LinearLayout queries = layout.panel();
        try (java.io.InputStream input = host.getAssets().open("map-guides.json");
            java.util.Scanner scanner = new java.util.Scanner(input, "UTF-8")) {
            JSONArray entries = new JSONArray(scanner.useDelimiter("\\A").next());
            boolean zh =
                host.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject item = entries.getJSONObject(i);
                String type = item.getString("preset"), name = item.getString(zh ? "name" : "en");
                if (!item.getString("task").equals("search") || type.equals("suggest"))
                    continue;
                layout.row(queries, "sample.query." + type, name, "", R.drawable.pv_chevron,
                    () -> openQuery(type, name));
            }
        } catch (java.io.IOException | JSONException ex) {
            throw new IllegalStateException("Invalid map guide resource", ex);
        }
    }
    void openQuery(String preset, String title) {
        this.preset = preset;
        queryTitle = title;
        tools.open(Page.SAMPLE_QUERY);
    }
    private MapUtilities utilities() {
        if (utilities == null)
            utilities = new MapUtilities(host, host.runtime);
        return utilities;
    }
    private void run(Runnable action) {
        if (!host.runtime.hasConsent()) {
            host.accessAction();
            return;
        }
        try {
            action.run();
        } catch (LocationProblem ex) {
            status(ex.code.equals("coordinateSystemUnavailable") ? s(pv_coordinate_region_unavailable)
                                                                 : host.fmt.problem(ex));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            status(ex.getMessage());
        }
    }
    private void status(String message) {
        results.put(tools.page, message);
        if (output != null) {
            output.setText(message);
            output.setVisibility(
                message == null || message.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        }
        if (renderResult != null) {
            renderResult.hint(message);
        }
    }
    void renderStatus(String message) {
        if (rendering(tools.page)) {
            status(message);
            if (endButton != null) {
                String active = tools.maps.examples().activeOperation;
                endButton.setEnabled(operation().equals(active));
                renderResult.name.setText(s(active == null ? pv_sample_none
                        : operation().equals(active)       ? pv_sample_active
                                                           : pv_sample_replaced));
            }
        }
    }
    private boolean rendering(Page page) {
        return page == Page.SAMPLE_CLUSTER || page == Page.SAMPLE_HEAT || page == Page.SAMPLE_TRACE;
    }
    private String operation() {
        return tools.page == Page.SAMPLE_CLUSTER ? "cluster"
            : tools.page == Page.SAMPLE_HEAT     ? "heat"
                                                 : "trace";
    }
    private void pick() {
        Page page = tools.page;
        pointRow = layout.row(layout.panel(), "sample.point", s(pv_sample_point),
            points.containsKey(page) ? points.get(page).title() : s(pv_endpoint_missing),
            R.drawable.pv_chevron,
            () -> tools.places.pick("sample." + page, s(pv_sample_point), points.get(page), place -> {
                points.put(page, place);
                results.remove(page);
                if (page == Page.SAMPLE_PROJECTION)
                    projection = null;
            }));
    }
    void show() {
        output = null;
        endButton = null;
        pointRow = null;
        renderResult = null;
        easting = northing = null;
        Page page = tools.page;
        if (page == Page.SAMPLE_QUERY) {
            query.show(preset);
            return;
        }
        if (rendering(page)) {
            layout.note(s(pv_sample_render_hint));
            layout.gap(layout.page, 16);
            layout.primary(layout.page, pv_sample_start, "sample.start", () -> run(() -> {
                tools.maps.examples().run(operation());
                endButton.setEnabled(true);
                renderResult.name.setText(s(pv_sample_active));
            }));
            layout.section(pv_query_result);
            renderResult = layout.row(
                layout.panel(), "sample.result", s(pv_sample_none), results.getOrDefault(page, ""), 0, null);
            layout.gap(layout.page, 12);
            endButton = layout.button(layout.page, pv_sample_end, "sample.end", 0,
                ()
                    -> run(() -> {
                    tools.maps.examples().run("end");
                    endButton.setEnabled(false);
                    renderResult.name.setText(s(pv_sample_ended));
                }),
                false);
            run(() -> {
                String active = tools.maps.examples().activeOperation;
                endButton.setEnabled(operation().equals(active));
                renderResult.name.setText(s(active == null ? pv_sample_none
                        : operation().equals(active)       ? pv_sample_active
                                                           : pv_sample_replaced));
            });
            return;
        }
        if (page == Page.SAMPLE_WEB) {
            layout.note(s(pv_sample_web_hint));
            layout.gap(layout.page, 12);
            layout.primary(layout.page, pv_web_assistant, "web_assistant",
                ()
                    -> run(()
                               -> tools.services.start(()
                                                           -> InspectorWebLocation.show(
                                                               host, host.runtime.operations, this::status),
                                   this::status)));
            output = layout.receipt("", "sample.result");
            return;
        }
        if (page == Page.REGION_GEOMETRY) {
            region();
            return;
        }
        if (page == Page.SAMPLE_FAVORITES) {
            layout.note(s(pv_favorites_hint));
            layout.gap(layout.page, 12);
        }
        pick();
        layout.gap(layout.page, 12);
        if (page == Page.SAMPLE_PROJECTION) {
            layout.note(s(pv_projection_hint));
            layout.gap(layout.page, 12);
            TextView button =
                layout.primary(layout.page, pv_projection_run, "projection.run", () -> run(() -> {
                    GeoPoint point = points.get(page).point;
                    BaiduMercator.Point projected =
                        BaiduMercator.project(CoordinateTransforms.convert(point, CoordinateSystem.BD09LL,
                            host.runtime.operations.covers(point) ? CoordinateTransforms.Region.DOMESTIC
                                                                  : CoordinateTransforms.Region.OVERSEAS));
                    projection = projected;
                    showProjection();
                }));
            button.setEnabled(points.containsKey(page));
            projectionBlock = layout.u.column();
            layout.page.addView(projectionBlock);
            layout.section(projectionBlock, "BD-09MC", "");
            LinearLayout values = layout.panel(projectionBlock);
            easting = layout.row(values, "projection.easting", s(pv_projection_easting), "", 0, null);
            northing = layout.row(values, "projection.northing", s(pv_projection_northing), "", 0, null);
            values.setTag("puntivia.projection.result");
            showProjection();
        } else if (page == Page.SAMPLE_FAVORITES) {
            TextView button = layout.primary(
                layout.page, pv_favorite_add, "favorite.add", () -> run(() -> addFavorite(points.get(page))));
            button.setEnabled(points.containsKey(page));
            layout.section(pv_sample_favorites);
            favorites = layout.panel();
            layout.gap(layout.page, 12);
            layout.button(
                layout.page, pv_sample_refresh, "favorite.refresh", 0, () -> run(this::loadFavorites), false);
        } else if (page == Page.SAMPLE_REMINDER) {
            layout.note(s(pv_reminder_hint));
            layout.gap(layout.page, 12);
            InspectorInputField field = InspectorInputField.named(host.ui, pv_radius_metres);
            radius = field.edit;
            radius.setTag("puntivia.reminder.radius");
            radius.setText(radiusText);
            layout.page.addView(field);
            layout.gap(layout.page, 12);
            reminderStart = layout.primary(layout.page, pv_reminder_start, "reminder.start", () -> run(() -> {
                if (!points.containsKey(page)) {
                    status(s(pv_endpoint_missing));
                    return;
                }
                if (!field.validate())
                    return;
                radiusText = radius.getText().toString().trim();
                float metres = Float.parseFloat(radiusText);
                if (!Float.isFinite(metres) || metres <= 0) {
                    radius.setError(s(pv_input_required));
                    return;
                }
                tools.services.remind(points.get(page).mapPoint(host.runtime), metres,
                    distance
                    -> status(s(pv_alert_location) + " · " + Math.round(distance) + " m"),
                    ()
                        -> {
                        reminding = true;
                        reminderStart.setEnabled(false);
                        reminderStop.setEnabled(true);
                        status(s(pv_reminder_running));
                    },
                    error -> {
                        reminding = false;
                        reminderStart.setEnabled(true);
                        reminderStop.setEnabled(false);
                        status(error);
                    });
            }));
            reminderStart.setEnabled(points.containsKey(page));
            layout.gap(layout.page, 12);
            reminderStop = layout.button(layout.page, pv_reminder_stop, "reminder.stop", 0, () -> {
                tools.services.releaseForeground();
                reminding = false;
                reminderStart.setEnabled(true);
                reminderStop.setEnabled(false);
                status(s(pv_stop));
            }, false);
            reminderStop.setEnabled(false);
        }
        output = layout.receipt(results.getOrDefault(page, ""), "sample.result");
        if (page == Page.SAMPLE_FAVORITES)
            run(this::loadFavorites);
    }
    private void showProjection() {
        if (easting == null)
            return;
        projectionBlock.setVisibility(
            projection == null ? android.view.View.GONE : android.view.View.VISIBLE);
        easting.value(
            projection == null ? s(pv_field_absent) : String.format(Locale.ROOT, "%.3f", projection.easting));
        northing.value(projection == null ? s(pv_field_absent)
                                          : String.format(Locale.ROOT, "%.3f", projection.northing));
    }
    private SharedPreferences ledger() {
        return host.getSharedPreferences("puntivia.sample.favorites", Context.MODE_PRIVATE);
    }
    private Set<String> owned() {
        return new HashSet<>(ledger().getStringSet("ids", Collections.emptySet()));
    }
    private void loadFavorites() {
        List<FavoritePoiInfo> list = utilities().favorites();
        favorites.removeAllViews();
        Set<String> existing = new HashSet<>();
        for (FavoritePoiInfo item : list) existing.add(item.getID());
        Set<String> ids = owned();
        ids.retainAll(existing);
        ledger().edit().putStringSet("ids", ids).apply();
        if (list.isEmpty())
            layout.row(favorites, "favorite.empty", s(pv_favorite_empty), "", 0, null);
        for (FavoritePoiInfo item : list) {
            boolean mine = ids.contains(item.getID());
            InspectorToolLayout.Row row = layout.row(favorites, "favorite." + item.getID(), item.getPoiName(),
                String.format(Locale.ROOT, "%.6f,%.6f", item.getPt().longitude, item.getPt().latitude) + "\n"
                    + s(mine ? pv_favorite_owned : pv_favorite_external),
                0, null);
            if (mine)
                layout.rowAction(row, R.drawable.pv_trash, pv_sample_delete,
                    "favorite.delete." + item.getID(), true, () -> {
                        InspectorDialog dialog = new InspectorDialog(host.ui);
                        dialog.setTitle(pv_sample_delete);
                        dialog.setMessage(item.getPoiName());
                        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, s(pv_cancel), false, null);
                        dialog.setButton(
                            DialogInterface.BUTTON_POSITIVE, s(pv_sample_delete), true, (d, w) -> run(() -> {
                                if (!utilities().removeFavorite(item.getID()))
                                    throw new IllegalStateException(s(pv_favorite_remove_failed));
                                Set<String> remain = owned();
                                remain.remove(item.getID());
                                ledger().edit().putStringSet("ids", remain).apply();
                                loadFavorites();
                            }));
                        dialog.show();
                    });
        }
    }
    private void addFavorite(InspectorPlace place) {
        GeoPoint point = place.mapPoint(host.runtime);
        String name = "Puntivia · " + UUID.randomUUID();
        int code = utilities().addFavorite(
            new FavoritePoiInfo().poiName(name).pt(new LatLng(point.latitude, point.longitude)));
        FavoritePoiInfo created = null;
        for (FavoritePoiInfo item : utilities().favorites())
            if (name.equals(item.getPoiName()))
                created = item;
        if (created == null)
            throw new IllegalStateException(s(pv_favorite_add_failed) + " · " + code);
        Set<String> ids = owned();
        ids.add(created.getID());
        ledger().edit().putStringSet("ids", ids).apply();
        if (!utilities().updateFavorite(created.getID(), created.poiName(place.title())))
            throw new IllegalStateException("SDK favorite update failed");
        loadFavorites();
        status(s(pv_favorite_add));
    }
    private void region() {
        if (geometry == null)
            return;
        LinearLayout area = layout.panel();
        layout.row(area, "region.name", geometry.name, "", 0, null);
        run(()
                -> layout.row(area, "region.area", s(pv_region_area), "", 0, null)
                    .value(InspectorRegionGeometry.area(host, geometry)));
        layout.gap(layout.page, 12);
        layout.note(s(pv_region_geometry_hint));
        layout.gap(layout.page, 12);
        pick();
        layout.gap(layout.page, 12);
        TextView test = layout.primary(layout.page, pv_region_test, "region.test", () -> run(() -> {
            InspectorPlace place = points.get(Page.REGION_GEOMETRY);
            if (place == null) {
                status(s(pv_endpoint_missing));
                return;
            }
            status(s(InspectorRegionGeometry.contains(host, geometry, place) ? pv_region_inside
                                                                             : pv_region_outside));
        }));
        test.setEnabled(points.containsKey(Page.REGION_GEOMETRY));
        layout.gap(layout.page, 12);
        output = layout.receipt(results.getOrDefault(Page.REGION_GEOMETRY, ""), "region.result");
    }
    void pause() {
        if (tools.page == Page.SAMPLE_REMINDER || tools.page == Page.SAMPLE_WEB) {
            tools.services.releaseForeground();
            if (reminding)
                results.put(Page.SAMPLE_REMINDER, s(pv_stop));
            reminding = false;
        }
        query.clear();
    }
    void leave() {
        pause();
        output = null;
        endButton = null;
        pointRow = null;
        renderResult = null;
        easting = northing = null;
        if (utilities != null) {
            utilities.close();
            utilities = null;
        }
    }
}

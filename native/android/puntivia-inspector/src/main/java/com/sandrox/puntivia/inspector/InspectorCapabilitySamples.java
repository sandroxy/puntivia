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
    private LinearLayout resultPanel;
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
    private final Map<String, InspectorPlace> regionPoints = new HashMap<>();
    private final Map<String, String> regionResults = new HashMap<>(), regionSignatures = new HashMap<>();
    private String pickerID(Page page) { return page == Page.REGION_GEOMETRY ? "regionPoint." + geometry.regionId : "sample." + page; }
    void selectRegion(InspectorDrawing.Shape shape) {
        geometry = shape;
        String signature = InspectorRegionGeometry.signature(shape);
        if (!signature.equals(regionSignatures.put(shape.regionId, signature))) regionResults.remove(shape.regionId);
        if (regionPoints.containsKey(shape.regionId)) points.put(Page.REGION_GEOMETRY, regionPoints.get(shape.regionId));
        else points.remove(Page.REGION_GEOMETRY);
        results.put(Page.REGION_GEOMETRY, regionResults.getOrDefault(shape.regionId, ""));
    }
    InspectorCapabilitySamples(
        PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        query = new InspectorGuideSearch(host, tools, layout);
    }
    boolean handles(Page page) {
        return titleResource(page) != 0;
    }
    int titleResource(Page page) {
        switch (page) {
            case SAMPLE_STARTUP:
                return pv_sample_startup;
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
    private String menuSearch = "";
    private LinearLayout menuContent;
    private static final class Entry {
        final Page page;
        final int title, hint;
        final String preset;
        Entry(Page page, int title, int hint, String preset) {
            this.page = page; this.title = title; this.hint = hint; this.preset = preset;
        }
    }
    private Entry entry(Page page, int hint) {
        int title = page == Page.REQUESTS ? pv_requests
            : InspectorLocationSamples.handles(page) ? InspectorLocationSamples.title(page) : titleResource(page);
        return new Entry(page, title, hint, "");
    }
    private Entry query(String preset, int title, int hint) {
        return new Entry(Page.SAMPLE_QUERY, title, hint, preset);
    }
    private void group(int title, Entry... entries) {
        List<Entry> matches = new ArrayList<>();
        String search = menuSearch.trim().toLowerCase(Locale.ROOT);
        for (Entry item : entries)
            if ((s(item.title) + " " + s(item.hint)).toLowerCase(Locale.ROOT).contains(search)) matches.add(item);
        if (matches.isEmpty()) return;
        layout.section(menuContent, s(title), "");
        LinearLayout panel = layout.panel(menuContent);
        for (Entry item : matches) {
            String id = item.preset.isEmpty()
                ? host.getResources().getResourceEntryName(item.title).substring(3) : "sample.query." + item.preset;
            layout.row(panel, id, s(item.title), s(item.hint), R.drawable.pv_chevron, () -> {
                if (item.preset.isEmpty()) tools.open(item.page);
                else openQuery(item.preset, s(item.title));
            });
        }
    }
    void menu() {
        InspectorInputField search = new InspectorInputField(host.ui, s(pv_samples_search), s(pv_samples_search)).search();
        search.edit.setTag("puntivia.samplesSearch");
        search.edit.setText(menuSearch);
        layout.page.addView(search);
        menuContent = layout.u.column(); layout.page.addView(menuContent);
        renderMenu();
        search.edit.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                menuSearch = value.toString(); renderMenu();
            }
            public void afterTextChanged(android.text.Editable value) {}
        });
    }
    private void renderMenu() {
        menuContent.removeAllViews();
        group(pv_sample_rendering, entry(Page.SAMPLE_CLUSTER, pv_sample_cluster_hint),
            entry(Page.SAMPLE_HEAT, pv_sample_heat_hint), entry(Page.SAMPLE_TRACE, pv_sample_trace_hint));
        group(pv_sample_coordinates, entry(Page.SAMPLE_PROJECTION, pv_sample_projection_hint));
        group(pv_sample_location, entry(Page.REQUESTS, pv_requests_hint), entry(Page.SAMPLE_HOTSPOT, pv_sample_hotspot_hint),
            entry(Page.SAMPLE_STORED_POSITION, pv_sample_stored_position_hint),
            entry(Page.SAMPLE_OFFLINE_LOCATION, pv_sample_offline_location_hint),
            entry(Page.SAMPLE_REMINDER, pv_sample_reminder_hint), entry(Page.SAMPLE_WEB, pv_sample_web_hint));
        group(pv_sample_queries,
            query("aoi", pv_sample_query_aoi, pv_sample_query_aoi_hint),
            query("bus", pv_sample_query_bus, pv_sample_query_bus_hint),
            query("weather", pv_sample_query_weather, pv_sample_query_weather_hint),
            query("pickup", pv_sample_query_pickup, pv_sample_query_pickup_hint),
            query("district", pv_sample_query_district, pv_sample_query_district_hint),
            query("indoorPoi", pv_sample_query_indoorPoi, pv_sample_query_indoorPoi_hint),
            query("building", pv_sample_query_building, pv_sample_query_building_hint));
        Entry favorites = entry(Page.SAMPLE_FAVORITES, pv_sample_favorites_hint);
        if (host.standaloneMap()) group(pv_sample_host, favorites, entry(Page.SAMPLE_STARTUP, pv_sample_startup_hint));
        else group(pv_sample_host, favorites);
        if (menuContent.getChildCount() == 0) {
            layout.gap(menuContent, 16); layout.row(menuContent, "samples.empty", s(pv_no_matches), "", 0, null);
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
        if (tools.page == Page.REGION_GEOMETRY && geometry != null) regionResults.put(geometry.regionId, message);
        if (output != null) {
            output.setText(message);
            resultPanel.setVisibility(
                message == null || message.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        }
        if (renderResult != null) {
            renderResult.hint(message);
        }
    }
    void renderStatus(String message) {
        if (rendering(tools.page)) {
            if (endButton != null) {
                String active = tools.maps.examples().activeOperation;
                endButton.setEnabled(operation().equals(active));
                renderResult.hint(operation().equals(active) ? message : "");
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
            points.containsKey(page) ? points.get(page).title() : s(pv_place_choose),
            R.drawable.pv_chevron,
            () -> tools.places.pick(pickerID(page), s(pv_sample_point), points.get(page), place -> {
                points.put(page, place);
                if (page == Page.REGION_GEOMETRY) { regionPoints.put(geometry.regionId, place); regionResults.remove(geometry.regionId); }
                results.remove(page);
                if (page == Page.SAMPLE_PROJECTION)
                    projection = null;
            }));
    }
    private void startup() {
        if (!host.standaloneMap()) return;
        layout.toggle(layout.panel(), s(pv_cold), "", "cold", host.coldLaunchScheduled(), enabled -> {
            host.scheduleColdLaunch(enabled);
            host.notification.show(layout.surface, InspectorNotification.Kind.INFO,
                s(host.coldLaunchScheduled() ? pv_startup_scheduled : pv_startup_cancelled));
        });
        layout.gap(layout.page, 8); layout.note(s(pv_cold_hint));
    }
    void show() {
        if (tools.page == Page.SAMPLE_STARTUP) { startup(); return; }
        output = null;
        resultPanel = null;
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
                renderResult.hint(tools.maps.examples().message);
            }));
            layout.section(pv_sample_status);
            renderResult = layout.taskStatus("sample.result", s(pv_sample_none), "");
            layout.gap(layout.page, 12);
            endButton = layout.button(layout.page, pv_sample_end, "sample.end", 0,
                ()
                    -> run(() -> {
                    tools.maps.examples().run("end");
                    endButton.setEnabled(false);
                    renderResult.name.setText(s(pv_sample_none));
                    renderResult.hint("");
                }),
                false);
            endButton.setEnabled(false);
            // Browsing a sample must not open a map or ask for privacy consent.
            if (!host.runtime.hasConsent()) {
                renderResult.hint(s(pv_map_consent_gate));
                return;
            }
            run(() -> {
                String active = tools.maps.examples().activeOperation;
                endButton.setEnabled(operation().equals(active));
                renderResult.name.setText(s(active == null ? pv_sample_none
                        : operation().equals(active)       ? pv_sample_active
                                                           : pv_sample_replaced));
                renderResult.hint(operation().equals(active) ? tools.maps.examples().message : "");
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
            output = result("", "sample.result");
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
                    projection = null; showProjection();
                    GeoPoint point = tools.places.resolved("sample." + page, points.get(page)).point;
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
            layout.readingFace(values);
            easting.value.setTypeface(android.graphics.Typeface.MONOSPACE);
            northing.value.setTypeface(android.graphics.Typeface.MONOSPACE);
            values.setTag("puntivia.projection.result");
            showProjection();
        } else if (page == Page.SAMPLE_FAVORITES) {
            TextView button = layout.primary(
                layout.page, pv_favorite_add, "favorite.add", () -> run(() -> addFavorite(tools.places.resolved("sample." + page, points.get(page)))));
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
                tools.services.remind(tools.places.resolved("sample." + page, points.get(page)).mapPoint(host.runtime), metres,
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
        output = result(results.getOrDefault(page, ""), "sample.result");
        if (page == Page.SAMPLE_FAVORITES) {
            if (host.runtime.hasConsent()) run(this::loadFavorites);
            else layout.row(favorites, "favorite.consent", s(pv_map_consent_gate), "", 0, null);
        }
    }
    private TextView result(String message, String id) {
        resultPanel = layout.u.column();
        resultPanel.setPadding(0, layout.u.dp(12), 0, 0);
        layout.page.addView(resultPanel);
        TextView text = layout.row(layout.panel(resultPanel), id, message, "", 0, null).name;
        resultPanel.setVisibility(message.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
        return text;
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
    private String favoriteHint(FavoritePoiInfo item, boolean mine) {
        String ownership = s(mine ? pv_favorite_owned : pv_favorite_external);
        String name = item.getPoiName();
        if (name != null) {
            try {
                GeoPoint named = InspectorCoordinateText.parse(name, host.runtime.coordinateSystem);
                if (Math.abs(named.longitude - item.getPt().longitude) < .000001
                    && Math.abs(named.latitude - item.getPt().latitude) < .000001) return ownership;
            } catch (IllegalArgumentException error) {
                // A user-provided name need not be a coordinate pair.
            }
        }
        return String.format(Locale.ROOT, "%.6f,%.6f", item.getPt().longitude, item.getPt().latitude) + "\n" + ownership;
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
                favoriteHint(item, mine),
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
                                status("");
                                host.notification.show(layout.surface, InspectorNotification.Kind.SUCCESS, s(pv_favorite_removed));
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
        status("");
        host.notification.show(layout.surface, InspectorNotification.Kind.SUCCESS, s(pv_favorite_added));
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
            InspectorPlace place = tools.places.resolved(pickerID(Page.REGION_GEOMETRY), points.get(Page.REGION_GEOMETRY));
            if (place == null) {
                status(s(pv_endpoint_missing));
                return;
            }
            status(s(InspectorRegionGeometry.contains(host, geometry, place) ? pv_region_inside
                                                                             : pv_region_outside));
        }));
        test.setEnabled(points.containsKey(Page.REGION_GEOMETRY));
        output = result(results.getOrDefault(Page.REGION_GEOMETRY, ""), "region.result");
    }
    void pause() {
        if (tools.page == Page.SAMPLE_REMINDER && radius != null) radiusText = radius.getText().toString();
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
        resultPanel = null;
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

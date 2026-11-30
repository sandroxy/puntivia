package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.baidu.mapapi.map.offline.MKOLSearchRecord;
import com.baidu.mapapi.map.offline.MKOLUpdateElement;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.core.*;
import com.baidu.mapapi.search.poi.*;
import com.baidu.mapapi.search.route.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import java.util.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorTools.Page;

final class InspectorMapLab {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private PuntiviaMap map;
    private final List<View> awaitingMap = new ArrayList<>();
    private PuntiviaSearch search;
    private OfflineMaps offline;
    private InspectorMapExamples examples;
    private Subscription request;
    private TextView state, readiness;
    private LinearLayout results;
    private boolean indoorRequested;
    private final InspectorDrawing drawings;
    private List<? extends RouteLine<?>> routeLines = Collections.emptyList();
    private int chosenRoute = -1;
    private String routeSummary;
    private List<GeoPoint> routePath = Collections.emptyList();
    private Boolean massTransitSameCity;
    private String term = "公园", city = "北京", routeFrom, routeTo;
    private static final Page[] PAGES = {Page.MAP_LAB, Page.MAP_SEARCH, Page.ROUTES, Page.OFFLINE_MAPS};
    private static final int[] TITLES = {pv_map_lab, pv_map_search, pv_route_preview, pv_offline_maps};
    private static final int[] LAYERS = {pv_map_scroll, pv_map_zoom, pv_map_rotate, pv_map_tilt, pv_map_compass,
            pv_map_scale, pv_map_buildings, pv_map_traffic, pv_map_places, pv_map_indoor};

    InspectorMapLab(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        drawings = new InspectorDrawing(tools, layout);
    }
    boolean handles(Page page) {
        return Arrays.asList(PAGES).contains(page) || page == Page.DRAW || page == Page.ROUTE_DETAIL
                || page == Page.NAV_CONDITIONS;
    }
    int title(Page page) {
        return page == Page.DRAW              ? pv_edit_geometry
                : page == Page.ROUTE_DETAIL   ? pv_route_result
                : page == Page.NAV_CONDITIONS ? pv_nav_conditions
                                              : TITLES[Arrays.asList(PAGES).indexOf(page)];
    }
    private String s(int key) { return host.ui.s(key); }
    void menu() {
        layout.section(pv_maps_section);
        LinearLayout group = layout.panel();
        for (Page page : PAGES)
            layout.row(group, id(title(page)), s(title(page)), "", R.drawable.pv_chevron, () -> tools.open(page));
    }
    private String id(int key) { return host.getResources().getResourceEntryName(key).substring(3); }
    void action(LinearLayout group, int key, Runnable command) {
        layout.row(group, id(key), s(key), "", R.drawable.pv_chevron, () -> invoke(command));
    }
    void drawingAction(LinearLayout group, int key, Runnable command) {
        InspectorToolLayout.Row row = layout.row(group, id(key), s(key), "", R.drawable.pv_chevron, () -> invoke(command));
        if (!map.isReady()) {
            row.view.setEnabled(false);
            awaitingMap.add(row.view);
        }
    }

    private void invoke(Runnable action) {
        if (!host.runtime.hasConsent()) { host.accessAction(); return; }
        try { action.run(); }
        catch (LocationProblem error) { status(host.fmt.problem(error)); }
        catch (IllegalArgumentException error) { status(error.getMessage()); }
    }
    void status(String value) { if (state != null) state.setText(value); }
    void show() {
        awaitingMap.clear();
        state = layout.note("");
        state.setTag("puntivia.mapOutcome");
        if (!host.runtime.hasConsent()) { action(layout.panel(), pv_grant, host::accessAction); return; }
        invoke(() -> {
            if (tools.page == Page.NAV_CONDITIONS) {
                layout.note(s(pv_nav_notice));
                if (routeSummary != null)
                    layout.note(routeSummary);
                return;
            }
            if (tools.page == Page.OFFLINE_MAPS) {
                offlinePage();
                return;
            }
            readiness = layout.note(s(pv_awaiting_map));
            readiness.setTag("puntivia.labReady");
            if (map == null)
                map = new PuntiviaMap(host, host.runtime, new PuntiviaMap.Listener() {
                    public void onReady() {
                        for (View row : awaitingMap) row.setEnabled(true);
                        awaitingMap.clear();
                        if (readiness != null)
                            readiness.setText(pv_sdk_ready);
                    }
                    public void onTap(GeoPoint point) {
                        if (tools.page == Page.DRAW) {
                            drawings.add(map, point);
                            return;
                        }
                        status(s(pv_map_tap_coordinate) + " · " + host.fmt.point(point));
                    }
                    public void onPlace(PuntiviaMap.BasemapPlace place) {
                        if (tools.page == Page.DRAW) {
                            drawings.add(map, place.coordinate);
                            return;
                        }
                        status(s(pv_map_place) + " · " + (place.name == null ? "—" : place.name)
                                + (place.id == null ? "" : " · " + place.id) + "\n" + host.fmt.point(place.coordinate));
                    }
                    public void onCameraChanged() {
                        if (examples != null)
                            examples.cameraChanged();
                    }
                    public void onObject(String name) {
                        status(s(pv_object_id) + " · " + name);
                    }
                    public void onError(LocationProblem error) {
                        status(host.fmt.problem(error));
                    }
                });
            map.setZoomControlsVisible(false);
            map.setDarkAppearance(host.ui.dark);
            map.setLabelLanguage(
                    host.ui.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh")
                            ? PuntiviaMap.LabelLanguage.CHINESE
                            : PuntiviaMap.LabelLanguage.ENGLISH);
            if (map.view().getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup) map.view().getParent()).removeView(map.view());
            layout.page.addView(map.view(),
                    new LinearLayout.LayoutParams(
                            -1, host.ui.dp(tools.page == Page.DRAW || tools.page == Page.ROUTE_DETAIL ? 270 : 206)));
            map.onResume();
            readiness.setText(map.isReady() ? pv_sdk_ready : pv_awaiting_map);
            if (tools.page == Page.DRAW) {
                drawings.editor(map);
                return;
            }
            if (tools.page == Page.ROUTE_DETAIL) {
                if (routePath.size() >= 2) {
                    PuntiviaMap surface = map;
                    surface.objects.line("route", routePath, host.ui.accent, 4, 5);
                    surface.view().addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
                        public void onLayoutChange(android.view.View view, int left, int top, int right, int bottom,
                                int ol, int ot, int oright, int ob) {
                            if (right - left <= host.ui.dp(48) || bottom - top <= host.ui.dp(48))
                                return;
                            view.removeOnLayoutChangeListener(this);
                            if (map == surface && tools.page == Page.ROUTE_DETAIL)
                                invoke(() -> surface.fit(routePath, 24));
                        }
                    });
                }
                layout.note(routeSummary);
                action(layout.panel(), pv_nav_conditions, () -> tools.open(Page.NAV_CONDITIONS));
                return;
            }
            if (tools.page == Page.MAP_LAB) {
                layerPage();
                return;
            }
            if (search == null)
                search = new PuntiviaSearch(host, host.runtime);
            if (tools.page == Page.MAP_SEARCH)
                placePage();
            else
                routePage();
        });
    }
    GeoPoint example(double latitude, double longitude) {
        GeoPoint point = new GeoPoint(latitude, longitude, CoordinateSystem.GCJ02);
        return host.runtime.coordinateSystem == CoordinateSystem.GCJ02 ? point
                : host.runtime.operations.convert(point, host.runtime.coordinateSystem);
    }
    private void draw(boolean update) {
        GeoPoint a = example(39.90882, 116.39747), b = example(update ? 39.9106 : 39.9098, 116.3985);
        GeoPoint c = example(39.9093, 116.4000);
        List<GeoPoint> path = Arrays.asList(a, b, c);
        map.objects.polygon("area", path, 0x334b9678, 0xff427d68, 2, 1);
        map.objects.line("path", path, host.ui.accent, 3, 2);
        map.objects.marker("origin", a, s(pv_input_start), 3);
        map.objects.marker("destination", c, s(pv_input_end), 4);
        map.moveCamera(b, 16f, null, false);
        status(String.join(" · ", map.objects.identifiers()));
    }
    private void layerPage() {
        if (examples == null)
            examples = new InspectorMapExamples(host, this, layout, map);
        layout.section(pv_map_objects);
        drawings.list(map);
        LinearLayout shapes = layout.panel();
        drawingAction(shapes, pv_draw_sample, () -> draw(false));
        drawingAction(shapes, pv_replace_sample, () -> draw(true));
        drawingAction(shapes, pv_clear_objects, () -> {
            map.objects.clear();
            drawings.clear();
            tools.open(tools.page);
            status(s(pv_map_objects) + " · 0");
        });
        examples.menu();
        layout.section(pv_map_layers);
        LinearLayout group = layout.panel();
        for (MapLayers.Option option : MapLayers.Option.values()) {
            int key = LAYERS[option.ordinal()];
            InspectorToolLayout.Row row = layout.row(group, id(key), s(key), "", 0, null);
            Boolean current = map.layers.value(option);
            row.value(s(current == null ? pv_value_unknown : current ? pv_on_label : pv_off_label));
            layout.tap(row.view, id(key), () -> invoke(() -> {
                Boolean before = map.layers.value(option);
                boolean next = before != null ? !before : !indoorRequested;
                map.layers.set(option, next);
                Boolean after = map.layers.value(option);
                if (option == MapLayers.Option.INDOOR) indoorRequested = next;
                row.value(s(after == null ? pv_value_unknown : after ? pv_on_label : pv_off_label));
                status(s(key) + " · " + s(next ? pv_on_label : pv_off_label)
                        + (after == null ? " · " + s(pv_value_unknown) : ""));
            }));
        }
        action(group, pv_check_floor, () -> {
            MapLayers.IndoorFloor floor = map.layers.indoorFloor(); LocationFix fix = host.displayedFix();
            status(s(pv_shown_floor) + " · " + (floor == null ? "—" : floor.displayedFloor + " " + floor.availableFloors)
                    + "\n" + s(pv_device_floor) + " · " + (fix == null || fix.details.floor == null ? "—" : fix.details.floor));
        });
        action(group, pv_floor_change, () -> {
            MapLayers.IndoorFloor floor = map.layers.indoorFloor();
            if (floor == null || floor.availableFloors.isEmpty()) { status(s(pv_building_unknown)); return; }
            String[] floors = floor.availableFloors.toArray(new String[0]);
            String[] ids = new String[floors.length];
            for (int i = 0; i < floors.length; i++) ids[i] = "floor." + floors[i];
            layout.menu(s(pv_shown_floor), floors, ids, java.util.Arrays.asList(floors).indexOf(floor.displayedFloor),
                    i -> invoke(() -> status(map.layers.switchFloor(floor.buildingId, floors[i]))));
        });
    }
    private void field(LinearLayout group, int label, String value, Consumer<String> save) {
        InspectorToolLayout.Row row = layout.row(group, id(label), s(label), value, R.drawable.pv_chevron, null);
        layout.tap(row.view, id(label), () -> layout.form(label, new int[]{label}, new String[]{row.hint.getText().toString()}, v -> {
            if (v[0].isEmpty()) throw new IllegalArgumentException(s(label));
            save.accept(v[0]); row.hint(v[0]);
        }));
    }
    private void placePage() {
        LocationFix fix = host.displayedFix();
        PlaceAddress address = host.inspectedAddress();
        PuntiviaMap.BasemapPlace tapped = host.inspectedPlace();
        LinearLayout sources = layout.panel();
        layout.row(sources, "places.attached", s(pv_source_attach),
                fix == null ? s(pv_recent_none) : android.text.TextUtils.join(" · ", fix.details.nearbyPlaces()), 0,
                null);
        List<String> nearby = new ArrayList<>();
        if (address != null)
            for (PlaceAddress.Place place : address.nearby) nearby.add(place.name);
        layout.row(sources, "places.reverse", s(pv_source_reverse),
                address == null ? s(pv_recent_none) : android.text.TextUtils.join(" · ", nearby), 0, null);
        layout.row(sources, "places.tap", s(pv_source_tap), tapped == null ? s(pv_recent_none) : tapped.name, 0, null);
        layout.section(pv_source_search);
        LinearLayout fields = layout.panel();
        field(fields, pv_search_term, term, value -> term = value);
        field(fields, pv_search_region, city, value -> city = value);
        action(fields, pv_run_places, () -> submit(MapQueries.placesInCity(new PoiCitySearchOption()
                .city(city).keyword(term)), result -> {
            if (result.getAllPoi() == null) return;
            for (PoiInfo item : result.getAllPoi()) {
                if (item == null) continue;
                layout.row(results, "place" + (results.getChildCount() + 1) / 2, item.name, item.address,
                        R.drawable.pv_pin, () -> invoke(() -> {
                            if (item.location != null)
                                map.setPoint(search.coordinateOf(item.location), true);
                            status(s(pv_place_results) + " · " + item.name
                                    + (item.uid == null ? "" : " · " + item.uid));
                        }));
            }
        }));
        layout.section(pv_place_results); results = layout.panel();
    }
    private void routePage() {
        LinearLayout fields = layout.panel();
        if (routeFrom == null) {
            routeFrom = coordinates(example(39.90882, 116.39747));
            routeTo = coordinates(example(39.9150, 116.4095));
        }
        field(fields, pv_input_start, routeFrom, value -> { parse(value); routeFrom = value; });
        field(fields, pv_input_end, routeTo, value -> { parse(value); routeTo = value; });
        action(fields, pv_plan_walk, () -> route(pv_plan_walk));
        action(fields, pv_plan_cycle, () -> route(pv_plan_cycle));
        action(fields, pv_plan_drive, () -> route(pv_plan_drive));
        action(fields, pv_plan_transit, () -> route(pv_plan_transit));
        action(fields, pv_plan_intercity, () -> route(pv_plan_intercity));
        layout.section(pv_view_routes); results = layout.panel();
        alternatives(routeLines);
    }
    private GeoPoint parse(String value) { return InspectorLocationServices.parse(value, host.runtime.coordinateSystem); }
    private static String coordinates(GeoPoint point) { return String.format(Locale.ROOT, "%.6f, %.6f", point.latitude, point.longitude); }
    private PlanNode node(String value) {
        GeoPoint p = parse(value);
        return PlanNode.withLocation(new LatLng(p.latitude, p.longitude));
    }
    private void route(int kind) {
        PlanNode from = node(routeFrom), to = node(routeTo);
        map.objects.remove("route");
        routePath = Collections.emptyList();
        routeLines = Collections.emptyList();
        chosenRoute = -1;
        routeSummary = null;
        if (kind == pv_plan_walk) submit(MapQueries.walking(new WalkingRoutePlanOption().from(from).to(to)), r -> alternatives(r.getRouteLines()));
        else if (kind == pv_plan_cycle) submit(MapQueries.cycling(new BikingRoutePlanOption().from(from).to(to)), r -> alternatives(r.getRouteLines()));
        else if (kind == pv_plan_transit)
            submit(MapQueries.transit(new TransitRoutePlanOption().city(city).from(from).to(to)),
                    r -> alternatives(r.getRouteLines()));
        else if (kind == pv_plan_intercity)
            submit(MapQueries.intercity(new MassTransitRoutePlanOption().from(from).to(to)), result -> {
                massTransitSameCity = result.getOrigin() == null || result.getDestination() == null
                                || result.getOrigin().getCityId() <= 0 || result.getDestination().getCityId() <= 0
                        ? null
                        : result.getOrigin().getCityId() == result.getDestination().getCityId();
                alternatives(result.getRouteLines());
            });
        else submit(MapQueries.driving(new DrivingRoutePlanOption().from(from).to(to)), r -> alternatives(r.getRouteLines()));
    }
    private void alternatives(List<? extends RouteLine<?>> lines) {
        routeLines = lines == null ? Collections.emptyList() : lines;
        for (int i = 0; i < routeLines.size(); i++) {
            RouteLine<?> line = routeLines.get(i);
            int index = i + 1;
            layout.row(results, "route" + index, s(pv_map_select_route) + " " + index,
                    (chosenRoute == index ? "✓  " : "") + line.getDistance() + " m · " + line.getDuration() + " s",
                    R.drawable.pv_map, () -> invoke(() -> {
                        List<GeoPoint> path = new ArrayList<>();
                        for (RouteStep step : previewSteps(line)) {
                            List<LatLng> vertices = step.getWayPoints();
                            if (vertices != null)
                                for (LatLng coordinate : vertices)
                                    if (coordinate != null)
                                        path.add(search.coordinateOf(coordinate));
                        }
                        if (path.size() < 2) {
                            status(s(pv_not_registered));
                            return;
                        }
                        routePath = path;
                        chosenRoute = index;
                        routeSummary = s(pv_preview_route) + " " + index + " · " + line.getDistance() + " m · "
                                + line.getDuration() + " s";
                        tools.open(Page.ROUTE_DETAIL);
                        status(routeSummary);
                    }));
        }
    }
    private List<? extends RouteStep> previewSteps(RouteLine<?> line) {
        if (line instanceof MassTransitRouteLine) {
            List<List<MassTransitRouteLine.TransitStep>> groups = ((MassTransitRouteLine) line).getNewSteps();
            if (groups != null && !groups.isEmpty()) {
                List<RouteStep> steps = new ArrayList<>();
                for (List<MassTransitRouteLine.TransitStep> group : groups) {
                    if (group == null || group.isEmpty())
                        continue;
                    // Same-city groups contain alternatives. Intercity groups contain consecutive legs.
                    if (group.size() == 1 || Boolean.TRUE.equals(massTransitSameCity))
                        steps.add(group.get(0));
                    else if (Boolean.FALSE.equals(massTransitSameCity))
                        steps.addAll(group);
                    else
                        return Collections.emptyList();
                }
                return steps;
            }
        }
        return line.getAllStep() == null ? Collections.emptyList() : line.getAllStep();
    }
    private <T extends SearchResult> void submit(PuntiviaSearch.Query<T> query, Consumer<T> received) {
        if (request != null) request.close();
        results.removeAllViews();
        status(s(pv_request_pending));
        request = search.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T result) {
                invoke(() -> received.accept(result));
                status(query.operation + " · " + result.error + " · " + ((results.getChildCount() + 1) / 2));
            }
            public void onError(LocationProblem error) { status(host.fmt.problem(error)); }
        });
    }
    private void offlinePage() {
        offline = new OfflineMaps(host, host.runtime, (type, value, time) -> status(host.fmt.clock(time) + " · " + type + " · " + value));
        LinearLayout group = layout.panel();
        field(group, pv_search_region, city, value -> city = value);
        action(group, pv_run_catalog, () -> {
            results.removeAllViews();
            for (MKOLSearchRecord record : offline.cities(city)) {
                final String name = record.cityName;
                layout.row(results, "city" + record.cityID, name, s(pv_city_id) + " " + record.cityID, R.drawable.pv_chevron,
                        () -> packageMenu(name, record.cityID, false));
            }
            status(s(pv_run_catalog) + " · " + results.getChildCount());
        });
        action(group, pv_packages_installed, () -> {
            results.removeAllViews();
            for (MKOLUpdateElement record : offline.installed())
                layout.row(results, "city" + record.cityID, record.cityName, record.cityID + " · " + record.ratio + "%", R.drawable.pv_chevron,
                        () -> packageMenu(record.cityName, record.cityID, true));
            status(s(pv_packages_installed) + " · " + results.getChildCount());
        });
        layout.section(pv_featured_result); results = layout.panel();
    }
    private void packageMenu(String cityName, int cityId, boolean installed) {
        int[] labels = installed ? new int[]{pv_update_package, pv_pause_package, pv_remove_package} : new int[]{pv_download_package};
        OfflineMaps.Action[] actions = installed ? new OfflineMaps.Action[]{OfflineMaps.Action.UPDATE, OfflineMaps.Action.PAUSE, OfflineMaps.Action.REMOVE} : new OfflineMaps.Action[]{OfflineMaps.Action.DOWNLOAD};
        String[] options = new String[labels.length];
        for (int i = 0; i < options.length; i++) options[i] = s(labels[i]);
        String[] ids = new String[labels.length];
        for (int i = 0; i < ids.length; i++) ids[i] = id(labels[i]);
        layout.menu(cityName, options, ids, -2, index -> {
            Runnable apply = () -> invoke(() -> status(cityName + " · " + s(labels[index]) + " · " + offline.apply(actions[index], cityId)));
            if (actions[index] == OfflineMaps.Action.REMOVE)
                new AlertDialog.Builder(host).setMessage(s(pv_remove_package) + " · " + cityName).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, (dialog, button) -> apply.run()).show();
            else apply.run();
        });
    }
    private int family(Page page) {
        if (page == Page.MAP_LAB || page == Page.DRAW)
            return 1;
        if (page == Page.ROUTES || page == Page.ROUTE_DETAIL || page == Page.NAV_CONDITIONS)
            return 2;
        return 0;
    }
    void leaving(Page from, Page to) {
        if (from == Page.DRAW)
            drawings.leave(map);
        if (family(from) == 0 || family(from) != family(to))
            close();
    }
    void pause() { if (map != null) map.onPause(); }
    void resume() { if (map != null) map.onResume(); }
    void close() {
        awaitingMap.clear();
        routePath = Collections.emptyList();
        routeLines = Collections.emptyList();
        chosenRoute = -1;
        routeSummary = null;
        drawings.clear();
        state = null; readiness = null; results = null; indoorRequested = false;
        if (request != null) { request.close(); request = null; }
        if (search != null) { search.close(); search = null; }
        if (offline != null) { offline.close(); offline = null; }
        if (examples != null) { examples.close(); examples = null; }
        if (map != null) { map.onPause(); map.close(); map = null; }
    }
}

package com.sandrox.puntivia.inspector;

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
    private PuntiviaSearch search;
    private OfflineMaps offline;
    private InspectorMapExamples examples;
    private Subscription request;
    private TextView state, queryAction, resultCount;
    private LinearLayout resultHeading;
    private int queryRevision;
    private String message = "";
    private final EnumMap<Page, String> messages = new EnumMap<>(Page.class);
    private LinearLayout results, queryEvidence;
    private final EnumMap<Page, Integer> queryPhase = new EnumMap<>(Page.class);
    private final EnumMap<Page, String> queryTechnical = new EnumMap<>(Page.class);
    final InspectorDrawing drawings;
    private InspectorPlace originPlace, destinationPlace;
    private List<? extends RouteLine<?>> routeLines = Collections.emptyList();
    private int chosenRoute = -1;
    private String routeSummary;
    private boolean routeVisible;
    private List<GeoPoint> routePath = Collections.emptyList();
    private Boolean massTransitSameCity;
    private String routeCity = "", offlineCity = "", routeFrom, routeTo;
    private int routeMode, originSource, destinationSource;
    private GeoPoint capturedOrigin, capturedDestination;
    private static final int[] ROUTE_MODES = {pv_plan_walk, pv_plan_cycle, pv_plan_drive, pv_plan_transit, pv_plan_intercity};
    private static final Page[] PAGES = {Page.MAP_LAB, Page.MAP_SEARCH, Page.ROUTES, Page.OFFLINE_MAPS, Page.MAP_EXAMPLES};
    private static final int[] TITLES = {pv_map_lab, pv_map_search, pv_route_preview, pv_offline_maps, pv_map_examples};


    InspectorMapLab(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        drawings = new InspectorDrawing(host, tools, layout);
    }
    boolean handles(Page page) {
        return Arrays.asList(PAGES).contains(page) || page == Page.DRAW
                || page == Page.NAV_CONDITIONS;
    }
    int title(Page page) {
        return page == Page.DRAW              ? pv_edit_geometry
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
        if (key == pv_nav_conditions) layout.row(group, id(key), s(key), "", R.drawable.pv_chevron, () -> invoke(command));
        else layout.command(group, id(key), s(key), "", key == pv_show_on_map ? R.drawable.pv_map : 0,
                key == pv_clear_objects || key == pv_map_delete_saved,
                () -> invoke(command));
    }
    private void commandButton(int key, Runnable command) {
        layout.gap(layout.page, 10);
        layout.button(layout.page, key, id(key), 0, () -> invoke(command), false,
                key == pv_clear_objects);
    }
    void drawingAction(LinearLayout group, int key, Runnable command) {
        action(group, key, command);
    }

    private void invoke(Runnable action) {
        if (!host.runtime.hasConsent()) { host.accessAction(); return; }
        try { action.run(); }
        catch (LocationProblem error) {
            if (tools.page == Page.MAP_SEARCH || tools.page == Page.ROUTES) {
                queryPhase.put(tools.page, 3); queryTechnical.put(tools.page, host.fmt.problem(error)); status(s(pv_query_failed));
                if (results != null) { results.removeAllViews(); emptyResults(tools.page); } renderEvidence();
            } else status(host.fmt.problem(error));
        }
        catch (IllegalArgumentException error) { status(error.getMessage()); }
    }
    private Page family(Page page) {
        return page == Page.NAV_CONDITIONS ? Page.ROUTES : page == Page.DRAW ? Page.MAP_LAB : page;
    }
    private boolean showOutcome(String value) {
        boolean resultPage = tools.page == Page.MAP_SEARCH || tools.page == Page.ROUTES;
        int phase = queryPhase.getOrDefault(tools.page, 0);
        boolean repeated = resultPage && (phase == 1 || phase == 2 || value.equals(s(pv_query_failed)) || value.equals(s(pv_query_cancelled)));
        return !value.isEmpty() && !repeated;
    }
    void status(String value) { status(tools.page, value); }
    void exampleStatus(String value) { status(Page.MAP_EXAMPLES, value); }
    private void status(Page page, String value) {
        messages.put(family(page), value);
        if (family(tools.page) != family(page)) return;
        message = value;
        if (tools.page == Page.MAP_SEARCH || tools.page == Page.ROUTES)
            layout.surface.toolbarActions.loading(queryPhase.getOrDefault(tools.page, 0) == 1);
        if (state != null) { state.setText(value); state.setVisibility(showOutcome(value) ? View.VISIBLE : View.GONE); }
    }
    void show() {
        queryEvidence = null; results = null; queryAction = null; resultHeading = null; resultCount = null;
        message = messages.getOrDefault(family(tools.page), "");
        state = layout.receipt(message, "mapOutcome");
        LinearLayout.LayoutParams outcomeSpacing = (LinearLayout.LayoutParams) state.getLayoutParams();
        outcomeSpacing.bottomMargin = layout.u.dp(8); state.setLayoutParams(outcomeSpacing);
        state.setTag("puntivia.mapOutcome"); state.setVisibility(showOutcome(message) ? View.VISIBLE : View.GONE);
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
            map = host.toolSurface(this);
            if (tools.page == Page.DRAW) {
                drawings.editor(map);
                return;
            }
            if (tools.page == Page.MAP_LAB || tools.page == Page.MAP_EXAMPLES) {
                if (tools.page == Page.MAP_LAB) objectsPage();
                else examplesPage();
                return;
            }
            if (search == null)
                search = new PuntiviaSearch(host, host.runtime);
            routePage();
        });
        if (tools.page == Page.MAP_SEARCH || family(tools.page) == Page.ROUTES) {
            layout.gap(layout.page, 12); queryEvidence = layout.panel(); renderEvidence();
            layout.surface.toolbarActions.loading(queryPhase.getOrDefault(tools.page, 0) == 1);
        }
    }
    private void renderEvidence() {
        if (queryEvidence == null) return;
        Page page = family(tools.page); String raw = queryTechnical.getOrDefault(page, "");
        queryEvidence.removeAllViews(); queryEvidence.setVisibility(raw.isEmpty() ? View.GONE : View.VISIBLE);
        if (raw.isEmpty()) return;
        layout.row(queryEvidence, "queryTechnical", s(pv_history_technical), raw, 0, null);
    }
    private void queryResults(int title) {
        resultHeading = host.ui.row(); resultHeading.setPadding(0, host.ui.dp(19), 0, host.ui.dp(8));
        layout.flexible(resultHeading, layout.text(s(title), 12, host.ui.sub, true));
        resultCount = layout.text("", 10, host.ui.sub, false); resultCount.setFontFeatureSettings("tnum");
        resultHeading.addView(resultCount); layout.page.addView(resultHeading);
        results = layout.panel();
    }
    private void updateResultHeading(Page page) {
        if (resultHeading == null || tools.page != page) return;
        boolean visible = queryPhase.getOrDefault(page, 0) != 0;
        resultHeading.setVisibility(visible ? View.VISIBLE : View.GONE);
        results.setVisibility(visible ? View.VISIBLE : View.GONE);
        int count = routeLines.size();
        resultCount.setText(count == 0 ? "" : Integer.toString(count));
    }
    private void emptyResults(Page page) {
        if (results == null || tools.page != page) return;
        updateResultHeading(page);
        int phase = queryPhase.getOrDefault(page, 0);
        int label = phase == 1 ? pv_query_loading : phase == 3 ? pv_query_failed : phase == 4 ? pv_query_cancelled
                : phase == 0 ? page == Page.ROUTES ? pv_routes_empty_hint : pv_search_empty_hint : page == Page.ROUTES ? pv_routes_no_result : pv_places_no_result;
        TextView hint = layout.text(s(label), 13, layout.u.sub, false); hint.setTag("puntivia.queryEmpty");
        int padding = layout.u.dp(13); hint.setPadding(padding, padding, padding, padding); results.addView(hint);
    }
    GeoPoint example(double latitudeOffset, double longitudeOffset) {
        GeoPoint anchor = host.selectedCoordinate();
        if (anchor == null && host.displayedFix() != null) anchor = host.displayedFix().coordinate;
        if (anchor == null) throw new IllegalArgumentException(s(pv_endpoint_missing));
        return new GeoPoint(anchor.latitude + latitudeOffset, anchor.longitude + longitudeOffset, anchor.coordinateSystem);
    }
    void removeRoute() {
        if (map != null) for (String key : new String[]{"puntivia.route", "puntivia.route.start", "puntivia.route.end", "puntivia.route.start.label", "puntivia.route.end.label"}) map.objects.remove(key);
        routeVisible = false; host.endRouteContext(); status(Page.ROUTES, s(pv_route_removed));
        refreshOverlayActions();
    }
    private void refreshOverlayActions() {
        if (tools.page == Page.ROUTES) tools.replace(tools.page);
    }
    private void clearExamples() {
        for (String key : new String[]{"area", "path", "origin", "destination"}) map.objects.remove(key);
        if (examples != null) examples.clear();
        status(s(pv_clear_example));
    }
    private void draw(boolean update) {
        GeoPoint a = example(0, 0), b = example(update ? .00178 : .00098, .00103);
        GeoPoint c = example(.00048, .00253);
        List<GeoPoint> path = Arrays.asList(a, b, c);
        map.objects.polygon("area", path, 0x334b9678, 0xff427d68, 2, 1);
        map.objects.line("path", path, host.ui.accent, 3, 2);
        map.objects.marker("origin", a, s(pv_input_start), 3);
        map.objects.marker("destination", c, s(pv_input_end), 4);
        map.moveCamera(b, 16f, null, false); host.stageWorkspace(b, 16f);
        status(String.join(" · ", map.objects.identifiers()));
    }
    private void objectsPage() {
        layout.section(pv_drawn_objects);
        drawings.list(map);
        layout.gap(layout.page, 10);
        TextView clear = layout.button(layout.page, pv_clear_objects, "clear_objects", 0, () -> {
            InspectorDialog confirm = new InspectorDialog(host.ui);
            confirm.setTitle(pv_clear_objects); confirm.setMessage(s(pv_drawings_clear_confirm));
            confirm.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, s(pv_cancel), false, null);
            confirm.setButton(android.content.DialogInterface.BUTTON_POSITIVE, s(pv_clear_objects), true, (dialog, which) -> invoke(() -> {
                drawings.removeAll(map); tools.replace(tools.page); status("");
                host.notification.show(layout.surface.navigation, InspectorNotification.Kind.SUCCESS, s(pv_drawings_cleared));
            }));
            confirm.show();
        }, false, true);
        clear.setEnabled(drawings.hasObjects());

    }
    private void examplesPage() {
        if (examples == null) examples = new InspectorMapExamples(host, this, layout, map);
        layout.note(s(pv_examples_current_hint));
        LinearLayout sample = layout.panel();
        drawingAction(sample, pv_draw_sample, () -> draw(false));
        drawingAction(sample, pv_replace_sample, () -> draw(true));
        action(sample, pv_clear_example, this::clearExamples);
        examples.menu();
    }
    private void field(LinearLayout group, int label, String value, Consumer<String> save) {
        InspectorInputField form = label == pv_search_term
                ? new InspectorInputField(host.ui, s(label), s(pv_place_keyword_placeholder)) : InspectorInputField.named(host.ui, label);
        android.widget.EditText input = form.edit; input.setText(value);
        input.setTag("puntivia." + id(label));
        if (group.getChildCount() > 0) layout.gap(group, 14);
        group.setBackground(null); group.setClipToOutline(false);
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) { save.accept(text.toString()); }
            public void afterTextChanged(android.text.Editable text) {}
        });
        group.addView(form);
    }
    private void routePage() {
        if (routeFrom == null) {
            routeFrom = ""; routeTo = "";
            if (host.displayedFix() != null) {
                setEndpoint(true, host.currentPlace());
            }
            if (host.selectedCoordinate() != null) {
                setEndpoint(false, host.selectedPlace());
            }
        }
        endpoint(true);
        layout.gap(layout.page, 8);
        layout.button(layout.page, pv_swap_endpoints, "routeSwap", 0, this::swapEndpoints, false);
        layout.gap(layout.page, 8);
        endpoint(false);
        layout.gap(layout.page, 14);
        String[] modes = new String[ROUTE_MODES.length], ids = new String[ROUTE_MODES.length];
        for (int i = 0; i < modes.length; i++) { modes[i] = s(ROUTE_MODES[i]); ids[i] = id(ROUTE_MODES[i]); }
        layout.choice(pv_route_mode, "routeMode", modes, ids, routeMode, index -> { routeMode = index; invalidateQuery(Page.ROUTES); tools.replace(Page.ROUTES); });
        if (routeMode == 3) field(layout.panel(), pv_search_region, routeCity, value -> { routeCity = value; invalidateQuery(Page.ROUTES); });
        queryAction = layout.submit(pv_plan_route, "planRoute", () -> invoke(() -> route(ROUTE_MODES[routeMode])));
        updateQueryAction();
        queryResults(pv_view_routes);
        alternatives(routeLines);
        if (routeVisible) {
            if (queryPhase.getOrDefault(Page.ROUTES, 0) == 0) layout.note(s(pv_route_stale));
            commandButton(pv_remove_route, this::removeRoute);
            action(layout.panel(), pv_nav_conditions, () -> tools.open(Page.NAV_CONDITIONS));
        }
    }
    private void setEndpoint(boolean start, InspectorPlace place) {
        GeoPoint point = place.mapPoint(host.runtime);
        if (start) { originPlace = place; capturedOrigin = point; routeFrom = coordinates(point); originSource = 1; }
        else { destinationPlace = place; capturedDestination = point; routeTo = coordinates(point); destinationSource = 1; }
        invalidateQuery(Page.ROUTES);
    }
    private void endpoint(boolean start) {
        tools.places.placeRow(start ? pv_choose_start : pv_choose_end, start ? "routeOrigin" : "routeDestination", start ? originPlace : destinationPlace,
                place -> invoke(() -> setEndpoint(start, place)));
    }
    private void swapEndpoints() {
        InspectorPlace place = originPlace; originPlace = destinationPlace; destinationPlace = place;
        GeoPoint point = capturedOrigin; capturedOrigin = capturedDestination; capturedDestination = point;
        String value = routeFrom; routeFrom = routeTo; routeTo = value;
        int source = originSource; originSource = destinationSource; destinationSource = source;
        invalidateQuery(Page.ROUTES); tools.replace(Page.ROUTES);
    }
    private void invalidateQuery(Page page) {
        queryRevision++;
        if (request != null) { request.close(); request = null; }
        routeLines = Collections.emptyList();
        queryPhase.put(page, 0); queryTechnical.remove(page); status(page, "");
        if (tools.page == page && results != null) {
            alternatives(routeLines);
            renderEvidence();
        }
        updateQueryAction();
    }
    private void updateQueryAction() {
        if (queryAction == null) return;
        boolean valid = validEndpoint(routeFrom, originSource == 0 ? null : capturedOrigin)
                  && validEndpoint(routeTo, destinationSource == 0 ? null : capturedDestination)
                  && (routeMode != 3 || !routeCity.trim().isEmpty());
        queryAction.setEnabled(valid);
    }
    private boolean validEndpoint(String value, GeoPoint captured) {
        if (captured != null) return true;
        if (value == null) return false;
        try { parse(value); return true; }
        catch (IllegalArgumentException error) { return false; }
    }
    private GeoPoint parse(String value) { return InspectorLocationServices.parse(value, host.runtime.coordinateSystem); }
    private static String coordinates(GeoPoint point) { return InspectorCoordinateText.format(point); }
    private PlanNode node(String value, GeoPoint captured) {
        GeoPoint p = captured == null ? parse(value) : captured;
        host.runtime.requireSupportedPoint(p);
        return PlanNode.withLocation(new LatLng(p.latitude, p.longitude));
    }
    private void route(int kind) {
        PlanNode from = node(routeFrom, originSource == 0 ? null : capturedOrigin), to = node(routeTo, destinationSource == 0 ? null : capturedDestination);
        for (String key : new String[]{"puntivia.route", "puntivia.route.start", "puntivia.route.end", "puntivia.route.start.label", "puntivia.route.end.label"}) map.objects.remove(key);
        routeVisible = false; host.endRouteContext();
        routePath = Collections.emptyList();
        routeLines = Collections.emptyList();
        chosenRoute = -1;
        routeSummary = null;
        if (kind == pv_plan_walk) submit(MapQueries.walking(new WalkingRoutePlanOption().from(from).to(to)), r -> alternatives(r.getRouteLines()));
        else if (kind == pv_plan_cycle) submit(MapQueries.cycling(new BikingRoutePlanOption().from(from).to(to)), r -> alternatives(r.getRouteLines()));
        else if (kind == pv_plan_transit)
            submit(MapQueries.transit(new TransitRoutePlanOption().city(routeCity.trim()).from(from).to(to)),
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
        if (results == null || tools.page != Page.ROUTES) return;
        results.removeAllViews(); updateResultHeading(Page.ROUTES);
        if (routeLines.isEmpty()) { emptyResults(Page.ROUTES); return; }
        for (int i = 0; i < routeLines.size(); i++) {
            RouteLine<?> line = routeLines.get(i);
            int index = i + 1;
            layout.row(results, "route" + index, s(pv_map_select_route) + " " + index,
                    (chosenRoute == index ? "✓  " : "") + host.fmt.distance(line.getDistance()) + " · " + host.fmt.duration(line.getDuration()),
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
                            status(s(pv_no_route_geometry));
                            return;
                        }
                        routePath = path;
                        chosenRoute = index;
                        routeSummary = host.fmt.distance(line.getDistance()) + " · " + host.fmt.duration(line.getDuration());
                        status(routeSummary); showRoute();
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
        final int revision = ++queryRevision;
        if (request != null) request.close();
        Page page = tools.page;
        queryPhase.put(page, 1); queryTechnical.remove(page);
        routeLines = Collections.emptyList();
        results.removeAllViews(); emptyResults(page); status(page, s(pv_query_loading)); renderEvidence();
        request = search.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T result) {
                if (revision != queryRevision) return;
                request = null;
                queryPhase.put(page, result.error == SearchResult.ERRORNO.NO_ERROR ? 2 : 3);
                invoke(() -> received.accept(result));
                int count = routeLines.size();
                status(page, result.error == SearchResult.ERRORNO.NO_ERROR ? layout.u.context.getString(pv_query_count, count) : s(pv_query_failed));
                queryTechnical.put(page, query.operation + " · " + result.error + " · " + count); renderEvidence();
            }
            public void onError(LocationProblem error) {
                if (revision != queryRevision) return;
                request = null; queryPhase.put(page, 3); queryTechnical.put(page, host.fmt.problem(error)); status(page, s(pv_query_failed));
                if (tools.page == page) { results.removeAllViews(); emptyResults(page); renderEvidence(); }
            }
        });
    }
    private void offlinePage() {
        if (offline == null) offline = new OfflineMaps(host, host.runtime, (type, value, time) -> status(Page.OFFLINE_MAPS, host.fmt.clock(time) + " · " + type + " · " + value));
        LinearLayout group = layout.panel();
        field(group, pv_search_region, offlineCity, value -> offlineCity = value);
        layout.gap(layout.page, 12);
        layout.primary(layout.page, pv_run_catalog, "run_catalog", () -> invoke(() -> {
            results.removeAllViews();
            for (MKOLSearchRecord record : offline.cities(offlineCity)) {
                final String name = record.cityName;
                layout.row(results, "city" + record.cityID, name, s(pv_city_id) + " " + record.cityID, R.drawable.pv_more,
                        () -> packageMenu(name, record.cityID, false));
            }
            status(s(pv_run_catalog) + " · " + results.getChildCount());
        }));
        layout.gap(layout.page, 10);
        layout.button(layout.page, pv_packages_installed, "packages_installed", R.drawable.pv_layer, () -> invoke(() -> {
            results.removeAllViews();
            for (MKOLUpdateElement record : offline.installed())
                layout.row(results, "city" + record.cityID, record.cityName, record.cityID + " · " + record.ratio + "%", R.drawable.pv_more,
                        () -> packageMenu(record.cityName, record.cityID, true));
            status(s(pv_packages_installed) + " · " + results.getChildCount());
        }), false);
        layout.section(pv_featured_result); results = layout.panel();
    }
    private void packageMenu(String cityName, int cityId, boolean installed) {
        int[] labels = installed ? new int[]{pv_update_package, pv_pause_package, pv_remove_package} : new int[]{pv_download_package};
        OfflineMaps.Action[] actions = installed ? new OfflineMaps.Action[]{OfflineMaps.Action.UPDATE, OfflineMaps.Action.PAUSE, OfflineMaps.Action.REMOVE} : new OfflineMaps.Action[]{OfflineMaps.Action.DOWNLOAD};
        InspectorSheet sheet = new InspectorSheet(host.ui, cityName);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean removal = actions[i] == OfflineMaps.Action.REMOVE;
            if (i > 0) layout.gap(sheet.content, removal ? 16 : 10);
            TextView action = host.ui.button(labels[i], id(labels[i]), () -> {
                sheet.dialog.dismiss();
                Runnable apply = () -> invoke(() -> status(cityName + " · " + s(labels[index]) + " · " + offline.apply(actions[index], cityId)));
                if (actions[index] == OfflineMaps.Action.REMOVE) {
                    InspectorDialog dialog = new InspectorDialog(host.ui);
                    dialog.setTitle(pv_remove_package); dialog.setMessage(cityName + "\n\n" + s(pv_remove_package_confirm));
                    dialog.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, s(android.R.string.cancel), false, null);
                    dialog.setButton(android.content.DialogInterface.BUTTON_POSITIVE, s(pv_remove_package), true, (d, which) -> apply.run());
                    dialog.show();
                } else apply.run();
            });
            action.setMinHeight(host.ui.dp(48));
            InspectorActionButton.style(action, host.ui, !installed, removal, 10, InspectorActionButton.Elevation.NAVIGATION);
            sheet.content.addView(action, new LinearLayout.LayoutParams(-1, -2));
        }
        sheet.show();
    }
    void surfaceClosed() { if (examples != null) examples.close(); examples = null; map = null; }
    void onReady() {
        if (map == null) { map = host.toolSurface(this); drawings.renderAll(map);
            if (routeVisible && routePath.size() >= 2) paintRoute();
        }
        if (examples != null) examples.cameraChanged();
    }
    void onCameraChanged() { if (examples != null) examples.cameraChanged(); }
    void onObject(String id) { String name = drawings.objectName(id); if (name != null) status(Page.MAP_LAB, name); }
    void showStar(InspectorStars.Item item, boolean focus) {
        map = host.toolSurface(this); drawings.importStar(map, item);
        if (focus) {
            List<GeoPoint> points = new ArrayList<>(); for (InspectorPlace place : item.points) points.add(place.mapPoint(host.runtime));
            if (item.kind == 0) host.showStarPoint(points.get(0), item);
            else host.showWorkspace(() -> map.fit(points, 60));
        }
    }
    void editStar(InspectorStars.Item item) { invoke(() -> { map = host.toolSurface(this); drawings.importStar(map, item); drawings.begin("star." + item.id); }); }
    void detachStar(String id) { drawings.detachStar(id); host.detachStar(id); }
    private void paintRoute() {
        map.objects.line("puntivia.route", routePath, host.ui.accent, 4, 5);
        GeoPoint start = routePath.get(0), end = routePath.get(routePath.size() - 1);
        map.objects.marker("puntivia.route.start", start, s(pv_route_start_marker), 8);
        map.objects.marker("puntivia.route.end", end, s(pv_route_end_marker), 8);
        map.objects.text("puntivia.route.start.label", start, s(pv_route_start_marker), host.ui.accent, 16, 9);
        map.objects.text("puntivia.route.end.label", end, s(pv_route_end_marker), host.ui.bad, 16, 9);
    }
    private void showRoute() {
        if (routePath.size() < 2) return;
        paintRoute();
        routeVisible = true;
        refreshOverlayActions();
        host.fitWorkspace(routePath, s(pv_map_select_route) + " " + chosenRoute, routeSummary);
    }
    void leaving(Page from, Page to) {
        if (from == Page.DRAW && from != to) { drawings.leave(map); host.endDrawing(drawings); }
        if ((from == Page.MAP_SEARCH || from == Page.ROUTES) && from != to && request != null) {
            queryRevision++; request.close(); request = null; queryPhase.put(from, 4); status(from, s(pv_query_cancelled));
        }
    }
    void pause() { /* The main map owns its surface lifecycle. */ }
    void resume() { /* Tab changes preserve task results and draft inputs. */ }
    void close() {
        messages.clear(); message = ""; queryPhase.clear(); queryTechnical.clear();
        routePath = Collections.emptyList();
        routeLines = Collections.emptyList();
        chosenRoute = -1;
        routeSummary = null; routeVisible = false;
        drawings.clear();
        state = null; results = null;
        if (request != null) { request.close(); request = null; }
        if (search != null) { search.close(); search = null; }
        if (offline != null) { offline.close(); offline = null; }
        if (examples != null) { examples.close(); examples = null; }
        host.releaseWorkspace(this); map = null; message = "";
        routeCity = offlineCity = ""; routeFrom = null; routeTo = null; originSource = destinationSource = 0; capturedOrigin = capturedDestination = null; massTransitSameCity = null;
    }
}

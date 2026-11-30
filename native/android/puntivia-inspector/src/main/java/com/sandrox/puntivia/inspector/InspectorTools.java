package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.PuntiviaGeocoder;
import com.sandrox.puntivia.map.PlaceAddress;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorTools {
    enum Page {
        HOME, HISTORY, HISTORY_RECORD, HISTORY_DIAGNOSTICS, APPLICATION, ACCESS,
        PREFERENCES,
        LOCATION_LAB,
        MAP_DIRECTORY,
        GUIDE,
        MAP_SETTINGS,
        TIMING,
        FENCE_CREATE,
        FENCE_DETAIL,
        NEARBY,
        DRAW,
        ROUTE_DETAIL,
        NAV_CONDITIONS,
        INDOOR,
        WEAK,
        COMPONENTS,
        REQUESTS,
        SYSTEMS,
        HEALTH,
        MAP_LAB,
        MAP_SEARCH,
        ROUTES,
        OFFLINE_MAPS,
        ATTACHED,
        QUERIES,
        FENCES,
        SERVICES,
        SETTINGS,
        CATALOG,
        FIELD,
        SNAPSHOT,
        CALLBACKS
    }
    Page page;
    private final Page rootPage;
    private final int tabIndex;
    private Map<String, String> pendingInputs;
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private InspectorViews ui;
    private final Deque<Page> path = new ArrayDeque<>();
    private final EnumMap<Page, Integer> positions = new EnumMap<>(Page.class);
    private final InspectorSettings settings;
    private final InspectorMapDirectory directory;
    final InspectorLocationServices services;
    final InspectorMapLab maps;
    private InspectorToolLayout.Row singleRow, watchRow, base, area, overseas, address, sampleAccuracy,
            sampleSystem, cold;
    private InspectorToolLayout.Row[] access;
    private TextView consentButton, requestStatus, restartNotice;
    private InspectorChoiceField choices;
    private LinearLayout timeline, samplePanel;
    private View sampleTitle;
    private boolean permissions;
    private final Set<Long> expanded = new HashSet<>();
    private boolean choseInitialAttempt;
    private final Map<Long, LinearLayout> attemptCards = new LinkedHashMap<>();
    private final Map<Long, String> rendered = new HashMap<>();
    private final TextView[] readings = new TextView[2];
    private Subscription single, continuous;
    private boolean gettingOne, watching;
    private PuntiviaGeocoder geocoder;
    private Subscription addressRequest;
    private String referenceAddress;
    private GeoPoint lookupPoint;
    private com.sandrox.puntivia.map.PlaceAddress lookupResult;
    private String lookupError;
    private long started;
    private Long firstFix;
    Long lastTestId;
    private final InspectorPolicies policies;
    private final InspectorHistoryPage historyPage;
    boolean running() {
        return gettingOne || watching;
    }
    private int status = pv_idle;
    private LocationFix sample;
    private LocationProblem problem;

    InspectorTools(PuntiviaInspectorActivity host, Page rootPage, int tabIndex) {
        this.host = host;
        this.rootPage = rootPage;
        this.tabIndex = tabIndex;
        page = rootPage;
        ui = host.ui;
        layout = new InspectorToolLayout(ui, ui.toolPages[tabIndex - 1]);
        maps = new InspectorMapLab(host, this, layout);
        services = new InspectorLocationServices(host, this, layout);
        settings = new InspectorSettings(host, this, layout);
        directory = new InspectorMapDirectory(host, this, layout);
        policies = new InspectorPolicies(host, this, layout);
        historyPage = new InspectorHistoryPage(host, this, layout);
    }
    void openCallbacks() {
        settings.enter(Page.CALLBACKS);
    }
    void openSettings() {
        settings.enter(Page.SETTINGS);
    }
    void bind(InspectorViews views) {
        ui = views;
        layout.bind(views, views.toolPages[tabIndex - 1]);
    }
    private String s(int key) {
        return ui.s(key);
    }
    private static String crs(CoordinateSystem system) {
        return system == CoordinateSystem.BD09LL   ? "BD-09LL"
                : system == CoordinateSystem.GCJ02 ? "GCJ-02"
                                                   : "WGS-84";
    }
    private boolean backToMap;
    void openNearby(GeoPoint point, com.sandrox.puntivia.map.PlaceAddress value) {
        lookupPoint = point;
        lookupResult = value;
        lookupError = null;
        backToMap = true;
        host.showPage(false);
        open(Page.NEARBY);
        if (value == null)
            queryNearby();
    }
    private void queryNearby() {
        if (lookupPoint == null || !host.runtime.hasConsent())
            return;
        stopSearch();
        final GeoPoint input = lookupPoint;
        try {
            geocoder = new PuntiviaGeocoder(host, host.runtime);
            addressRequest = geocoder.lookup(input, new PuntiviaGeocoder.Listener() {
                public void onAddress(com.sandrox.puntivia.map.PlaceAddress value) {
                    if (lookupPoint != input || page != Page.NEARBY)
                        return;
                    lookupResult = value;
                    stopSearch();
                    open(Page.NEARBY);
                }
                public void onError(LocationProblem problem) {
                    lookupError = host.fmt.problem(problem);
                    stopSearch();
                    if (page == Page.NEARBY)
                        open(Page.NEARBY);
                }
            });
        } catch (LocationProblem problem) {
            lookupError = host.fmt.problem(problem);
            open(Page.NEARBY);
        }
    }
    private void nearby() {
        if (lookupPoint == null)
            return;
        layout.row(layout.panel(), "nearbySource", s(pv_reverse_source), host.fmt.point(lookupPoint), 0, null);
        if (lookupResult == null) {
            layout.note(lookupError == null ? s(pv_address_loading) : lookupError);
            if (lookupError != null)
                layout.button(layout.page, pv_retry, "retryLookup", R.drawable.pv_back, this::queryNearby, false);
            return;
        }
        layout.section(pv_address);
        layout.note(lookupResult.formatted);
        layout.section(pv_nearby_places);
        LinearLayout list = layout.panel();
        for (com.sandrox.puntivia.map.PlaceAddress.Place place : lookupResult.nearby) {
            InspectorToolLayout.Row row =
                    layout.row(list, "nearby." + list.getChildCount(), place.name, "", R.drawable.pv_down, null);
            layout.tap(row.view, "nearby." + list.getChildCount(),
                    ()
                            -> row.hint(row.hint.getVisibility() == View.VISIBLE
                                            ? ""
                                            : String.join(" · ",
                                                      Arrays.asList(Objects.toString(place.id, ""),
                                                              Objects.toString(place.address, "")))));
        }
        if (lookupResult.nearby.isEmpty())
            layout.note(s(pv_no_places));
    }

    void back() {
        if (path.isEmpty()) {
            host.showPage(true);
            return;
        }
        boolean fromMap = page == Page.NEARBY;
        Page parent = path.removeLast();
        navigate(parent, false);
        if (backToMap && (path.isEmpty() || fromMap)) {
            backToMap = false;
            host.showPage(true);
        }
    }
    void home() {
        path.clear();
        positions.clear();
        backToMap = false;
        navigate(rootPage, false);
    }
    void replace(Page next) {
        navigate(next, false);
    }
    void open(Page selected) {
        if (tabIndex != 1 && (selected == Page.MAP_LAB || selected == Page.MAP_SEARCH || selected == Page.ROUTES || selected == Page.OFFLINE_MAPS)) {
            host.openMapTool(selected); return;
        }
        navigate(selected, true);
    }
    private void navigate(Page selected, boolean push) {
        if (push && path.peekLast() == selected
                && ((page == Page.SNAPSHOT && selected == Page.CALLBACKS)
                        || (page == Page.CALLBACKS && selected == Page.SNAPSHOT))) {
            path.removeLast();
            push = false;
        }
        if (selected != page) {
            positions.put(page, layout.surface.scroll.getScrollY());
            if (push) {
                path.addLast(page);
                positions.remove(selected);
            }
        }
        if (page == Page.GUIDE && page != selected)
            directory.clear();
        if (maps.handles(page) && page != selected)
            maps.leaving(page, selected);
        if (services.handles(page) && selected != page && !(services.fenceFlow(page) && services.fenceFlow(selected)))
            services.leave();
        if (selected != Page.SYSTEMS)
            stopSearch();
        if (page != selected) {
            permissions = false;
            if (selected == Page.HEALTH) {
                expanded.clear();
                choseInitialAttempt = false;
            }
        }
        page = selected;
        boolean home = path.isEmpty(), embedded = !host.standaloneMap();
        String title = page == Page.FIELD ? settings.fieldLabel()
                : page == Page.GUIDE      ? directory.title()
                                          : s(title(page));
        String parent = path.isEmpty() ? s(embedded ? pv_return_host : pv_tools) : s(title(path.peekLast()));
        layout.heading(title,
                embedded                 ? s(pv_host_session)
                        : host.coldTools ? s(pv_cold_session)
                                         : "",
                home ? (embedded ? host::finish : null) : this::back, parent, home,
                null);
        choices = null;
        timeline = null;
        attemptCards.clear();
        rendered.clear();
        access = null;
        consentButton = null;
        cold = null;
        overseas = null;
        switch (page) {
            case HOME:
                homePage();
                break;
            case HISTORY:
            case HISTORY_RECORD:
                historyPage.show();
                break;
            case HISTORY_DIAGNOSTICS:
                layout.note(s(pv_recent_history_scope));
                layout.gap(layout.page, 12);
                LinearLayout records = layout.panel();
                destination(records, Page.SNAPSHOT, pv_snapshot, "snapshot", pv_request_history_hint);
                destination(records, Page.CALLBACKS, pv_callbacks, "callbacks", pv_callback_history_hint);
                destination(records, Page.ATTACHED, pv_attached_result, "attached_result", 0);
                destination(records, Page.HEALTH, pv_attempt_timeline, "health", 0);
                break;
            case APPLICATION:
                layout.section(pv_application_preferences);
                destination(layout.panel(), Page.PREFERENCES, pv_preferences, "preferences", 0);
                layout.section(pv_host_environment);
                LinearLayout environment = layout.panel();
                destination(environment, Page.ACCESS, pv_access_tab, "access_tab", 0);
                destination(environment, Page.COMPONENTS, pv_runtime_components, "runtime_components", 0);
                layout.section(pv_reference_help);
                destination(layout.panel(), Page.MAP_DIRECTORY, pv_map_catalog, "mapDirectory", 0);
                break;
            case ACCESS:
                permissions = true;
                health();
                break;
            case PREFERENCES:
                new InspectorPreferences(host, layout).show();
                break;
            case LOCATION_LAB:
                services.menu();
                break;
            case MAP_DIRECTORY:
                directory.show();
                break;
            case NEARBY:
                nearby();
                break;
            case MAP_SETTINGS:
                policies.viewport();
                break;
            case TIMING:
                policies.timing(host.requestPolicy.firstFixTimeoutMs, host.requestPolicy.staleAfterMs);
                break;
            case GUIDE:
                directory.detail();
                break;
            case REQUESTS:
                requests();
                break;
            case SYSTEMS:
                systems();
                break;
            case HEALTH:
                health();
                break;
            case DRAW:
            case ROUTE_DETAIL:
            case NAV_CONDITIONS:
            case MAP_LAB:
            case MAP_SEARCH:
            case ROUTES:
            case OFFLINE_MAPS:
                maps.show();
                break;
            case FENCE_CREATE:
            case FENCE_DETAIL:
            case INDOOR:
            case WEAK:
            case COMPONENTS:
            case ATTACHED: case QUERIES: case FENCES: case SERVICES: services.render(); break;
            default: settings.show(); break;
        }
        if (pendingInputs != null) { visitInputs(layout.surface, true); pendingInputs = null; }
        int offset = positions.getOrDefault(selected, 0);
        layout.surface.scroll.post(() -> {
            if (page == selected)
                layout.surface.scroll.scrollTo(0, offset);
        });
        update();
    }
    boolean atRoot() { return path.isEmpty(); }
    void rememberScroll() {
        positions.put(page, layout.surface.scroll.getScrollY());
        pendingInputs = new HashMap<>();
        visitInputs(layout.surface, false);
    }
    private void visitInputs(View view, boolean restore) {
        if (view instanceof EditText && view.getTag() instanceof String) {
            String key = (String) view.getTag();
            if (restore) {
                if (pendingInputs.containsKey(key)) ((EditText) view).setText(pendingInputs.get(key));
            } else pendingInputs.put(key, ((EditText) view).getText().toString());
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) visitInputs(group.getChildAt(i), restore);
        }
    }
    private void destination(LinearLayout group, Page target, int title, String id, int hint) {
        layout.row(group, id, s(title), hint == 0 ? "" : s(hint), R.drawable.pv_chevron, () -> {
            if (target == Page.SETTINGS || target == Page.CALLBACKS || target == Page.SNAPSHOT) settings.enter(target);
            else open(target);
        });
    }
    private void homePage() {
        layout.section(pv_parameter_configuration);
        LinearLayout config = layout.panel();
        destination(config, Page.SETTINGS, pv_settings_title, "settings", 0);
        destination(config, Page.MAP_SETTINGS, pv_map_settings, "mapSettings", 0);
        destination(config, Page.SYSTEMS, pv_systems, "systems", 0);
        destination(config, Page.TIMING, pv_timing_recovery, "timing", 0);
        layout.section(pv_map_tasks);
        LinearLayout tasks = layout.panel();
        destination(tasks, Page.MAP_SEARCH, pv_map_search, "map_search", 0);
        destination(tasks, Page.ROUTES, pv_routes_planning, "route_preview", 0);
        destination(tasks, Page.MAP_LAB, pv_map_lab, "map_lab", 0);
        destination(tasks, Page.FENCES, pv_fence_monitor, "fence_monitor", 0);
        layout.section(pv_resources);
        destination(layout.panel(), Page.OFFLINE_MAPS, pv_offline_maps, "offline_maps", 0);
        layout.section(pv_specialized_checks);
        LinearLayout checks = layout.panel();
        destination(checks, Page.REQUESTS, pv_requests, "requests", 0);
        destination(checks, Page.QUERIES, pv_position_query, "position_query", 0);
        destination(checks, Page.SERVICES, pv_provider_services, "provider_services", 0);
        destination(checks, Page.INDOOR, pv_indoor_service, "indoor_service", 0);
        destination(checks, Page.WEAK, pv_offline_location, "offline_location", 0);
    }
    int title(Page page) {
        return page == Page.HISTORY          ? pv_history
                : page == Page.HISTORY_DIAGNOSTICS ? pv_history_diagnostics
                : page == Page.HISTORY_RECORD ? pv_history_record
                : page == Page.APPLICATION   ? pv_application
                : page == Page.ACCESS        ? pv_access_tab
                : page == Page.HOME          ? pv_tools
                : page == Page.PREFERENCES   ? pv_preferences
                : page == Page.LOCATION_LAB  ? pv_workbench_location
                : page == Page.NEARBY        ? pv_nearby_places
                : page == Page.TIMING        ? pv_timing_recovery
                : page == Page.MAP_SETTINGS  ? pv_map_settings
                : page == Page.GUIDE         ? pv_map_feature
                : page == Page.MAP_DIRECTORY ? pv_workbench_map
                : page == Page.REQUESTS      ? pv_requests
                : maps.handles(page)         ? maps.title(page)
                : services.handles(page)     ? services.title(page)
                : page == Page.SETTINGS      ? pv_settings_title
                : page == Page.CATALOG       ? pv_catalog
                : page == Page.FIELD         ? pv_edit_setting
                : page == Page.SNAPSHOT      ? pv_snapshot
                : page == Page.CALLBACKS     ? pv_callbacks
                : page == Page.SYSTEMS       ? pv_systems
                                             : pv_health;
    }
    void setTiming(long first, Long stale) {
        host.requestPolicy.firstFixTimeoutMs = first;
        host.requestPolicy.staleAfterMs = stale;
    }
    private void requests() {
        requestStatus = layout.text("", 15, ui.ink, true);
        requestStatus.setMinimumHeight(ui.dp(46));
        requestStatus.setGravity(android.view.Gravity.CENTER_VERTICAL);
        layout.pad(requestStatus, 14, 6);
        requestStatus.setBackground(ui.shape(ui.wash, 12, true));
        requestStatus.setTag("puntivia.information");
        layout.page.addView(requestStatus);
        layout.section(pv_run_tests);
        LinearLayout group = layout.panel();
        singleRow =
                layout.row(group, "locate", s(pv_once), s(pv_once_hint), R.drawable.pv_locate, () -> run(true));
        watchRow = layout.row(
                group, "watch", s(pv_watch), s(pv_watch_hint), R.drawable.pv_pulse, () -> run(false));
        layout.section(pv_new_fix_deadline);
        choices = layout.choice(pv_new_fix_deadline, "deadlineChoice", new String[] {"15 s", "90 s"}, new String[] {"deadline", "deadline90"}, host.requestPolicy.firstFixTimeoutMs == 15000 ? 0 : 1, i -> {
            host.requestPolicy.firstFixTimeoutMs = i == 0 ? 15000 : 90000;
            update();
        });
        layout.section(pv_history_records);
        LinearLayout config = layout.panel();
        layout.row(config, "snapshot", s(pv_latest_receipt), lastTestId == null ? "" : "#" + lastTestId,
                R.drawable.pv_chevron, settings::snapshot);
        layout.row(config, "settings", s(pv_settings_title), "", R.drawable.pv_chevron,
                () -> settings.enter(Page.SETTINGS));
        layout.section(pv_sample_heading);
        sampleTitle = layout.page.getChildAt(layout.page.getChildCount() - 2);
        samplePanel = layout.panel();
        sampleAccuracy = layout.row(samplePanel, "accuracy", s(pv_accuracy), "", 0, null);
        sampleSystem = layout.row(samplePanel, "sampleSystem", s(pv_crs_label), "", 0, null);
    }
    private void editRadius() { host.editRadius(() -> open(Page.SYSTEMS)); }
    private void systems() {
        boolean bd = host.runtime.coordinateSystem == CoordinateSystem.BD09LL;
        layout.systemPanel(crs(host.runtime.coordinateSystem));
        if (host.standaloneMap()) {
            layout.section(pv_next_launch);
            choices = layout.choice(pv_crs_label, "coordinateChoice",
                    new String[] {"GCJ-02", "BD-09LL"}, new String[] {"system", "systemBD"}, host.preferredSystem() == CoordinateSystem.GCJ02 ? 0 : 1, i -> {
                        host.selectSystem(i == 0 ? CoordinateSystem.GCJ02 : CoordinateSystem.BD09LL);
                        update();
                    });
            restartNotice = layout.note(s(host.preferredSystem() == host.runtime.coordinateSystem ? pv_next_hint : pv_restart_pending));
        }
        layout.section(pv_map_check);
        LinearLayout points = layout.panel();
        layout.row(points, "reference", s(pv_reference),
                (bd ? "39.91510, 116.40390" : "39.90882, 116.39747") + " · "
                        + crs(host.runtime.coordinateSystem),
                R.drawable.pv_chevron, () -> host.showReference(false));
        if (host.runtime.allowsOverseas)
            layout.row(points, "tokyo", s(pv_tokyo), "35.68124, 139.76712 · WGS-84", R.drawable.pv_chevron,
                    () -> host.showReference(true));
        layout.section(pv_map_options);
        LinearLayout map = layout.panel();
        base = layout.row(map, "basemap", "", "", R.drawable.pv_layer, () -> {
            host.toggleBasemap();
            update();
        });
        area = layout.row(map, "area", "", "", R.drawable.pv_target, () -> {
            host.toggleArea();
            update();
        });
        InspectorToolLayout.Row radius = layout.row(map, "radius", s(pv_target_range), "", R.drawable.pv_chevron, this::editRadius);
        radius.value(host.radiusLabel());
        layout.row(map, "overseas", s(pv_overseas), "", 0, null)
                .value(s(host.runtime.allowsOverseas ? pv_on : pv_service_off));
        if (host.preferredOverseas() != null)
            overseas = layout.row(map, "nextOverseas", s(pv_next_overseas), "", 0, () -> {
                host.selectOverseas(!host.preferredOverseas());
                update();
            });
        layout.section(pv_address_search);
        address = layout.row(layout.panel(), "lookup", s(pv_reference_address), "", R.drawable.pv_target,
                this::lookupReference);
        address.hint.setTag("puntivia.referenceAddress");
    }
    private void health() {
        if (permissions) {
            layout.section(pv_current_access);
            LinearLayout group = layout.panel();
            int[] keys = {pv_consent, pv_access, pv_service, pv_ak};
            String[] ids = {"consent", "access", "service", "key"};
            access = new InspectorToolLayout.Row[4];
            for (int i = 0; i < 4; i++) access[i] = layout.row(group, ids[i], s(keys[i]), "", 0, null);
            layout.gap(layout.page, 12);
            LinearLayout actions = ui.row();
            layout.page.addView(actions);
            layout.button(actions, pv_settings, "settings", 0, host::settings, true);
            if (host.standaloneMap()) {
                actions.addView(new View(ui.context), layout.lp(8, 1));
                consentButton = layout.button(actions, pv_grant, "grant", 0, this::privacy, true);
                layout.section(pv_cold_test);
                cold = layout.row(layout.panel(), "cold", s(pv_cold), s(pv_cold_hint), 0, () -> {
                    host.scheduleColdLaunch(!host.coldLaunchScheduled());
                    update();
                });
                Switch toggle = new Switch(ui.context);
                toggle.setClickable(false);
                toggle.setFocusable(false);
                toggle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                cold.view.addView(toggle);
            } else
                layout.note(s(pv_permission_hint));
        } else {
            timeline = ui.column();
            layout.page.addView(timeline);
            timeline.setTag("puntivia.diagnostics");
            historySummary();
        }
    }
    private LinearLayout summaryPair, cards;
    private TextView historyLabel;
    private void historySummary() {
        summaryPair = ui.column();
        timeline.addView(summaryPair);
        layout.gap(summaryPair, 16);
        layout.line(summaryPair);
        LinearLayout pair = ui.row();
        layout.pad(pair, 1, 15);
        for (int i = 0; i < 2; i++) {
            if (i == 1) {
                View divider = new View(ui.context);
                divider.setBackgroundColor(ui.outline);
                pair.addView(divider, layout.lp(1, 52));
            }
            LinearLayout col = ui.column();
            if (i == 1)
                col.setPadding(ui.dp(13), 0, 0, 0);
            col.addView(layout.text(s(i == 0 ? pv_first_failure_code : pv_latest_first), 11, ui.sub, true));
            readings[i] = layout.text("—", 36, ui.ink, false);
            readings[i].setTypeface(ui.serif);
            col.addView(readings[i]);
            layout.flexible(pair, col);
        }
        summaryPair.addView(pair);
        layout.line(summaryPair);
        layout.gap(timeline, 18);
        historyLabel = layout.text(s(pv_attempt_timeline), 12, ui.sub, true);
        timeline.addView(historyLabel);
        layout.gap(timeline, 8);
        cards = ui.column();
        timeline.addView(cards);
    }
    private void privacy() {
        if (host.runtime.hasConsent()) {
            host.changeConsent(false);
            host.refresh();
        } else
            host.askPrivacy();
    }
    private String seconds(long ms) {
        return String.format(Locale.getDefault(), "%.2f", ms / 1000.0);
    }
    void update() {
        if (page == Page.HISTORY || page == Page.HISTORY_RECORD) { historyPage.update(); return; }
        if (services.handles(page) || maps.handles(page)) return;
        if (page.ordinal() >= Page.SETTINGS.ordinal()) { settings.update(); return; }
        List<DiagnosticEvent> events = host.runtime.recentDiagnostics();
        DiagnosticEvent first = null, last505 = null, error = null;
        for (DiagnosticEvent event : events) {
            if ("fixAccepted".equals(event.stage) && (first == null || first.attempt != event.attempt))
                first = event;
            if (event.failure && error == null)
                error = event;
            if (event.failure && Integer.valueOf(505).equals(event.nativeCode))
                last505 = event;
        }
        if (page == Page.REQUESTS) {
            String caption = problem != null ? host.fmt.problem(problem) : s(status);
            requestStatus.setText(lastTestId == null ? caption : caption + "   ·   #" + lastTestId);
            requestStatus.setContentDescription(caption + "\n" + host.fmt.sample(sample));
            choices.select(host.requestPolicy.firstFixTimeoutMs == 15000 ? 0 : host.requestPolicy.firstFixTimeoutMs == 90000 ? 1 : -1);
            singleRow.name.setText(gettingOne ? pv_cancel_once : pv_once);
            singleRow.icon.setImageResource(gettingOne ? R.drawable.pv_stop : R.drawable.pv_locate);
            watchRow.name.setText(watching ? pv_stop : pv_watch);
            watchRow.icon.setImageResource(watching ? R.drawable.pv_stop : R.drawable.pv_pulse);
            samplePanel.setVisibility(sample == null ? View.GONE : View.VISIBLE);
            sampleTitle.setVisibility(sample == null ? View.GONE : View.VISIBLE);
            if (sample != null) {
                sampleAccuracy.value(host.fmt.accuracy(sample));
                sampleSystem.value(crs(sample.coordinate.coordinateSystem));
            }
        } else if (page == Page.SYSTEMS) {
            if (restartNotice != null) restartNotice.setText(host.preferredSystem() == host.runtime.coordinateSystem ? pv_next_hint : pv_restart_pending);
            if (choices != null)
                choices.select(host.preferredSystem() == CoordinateSystem.GCJ02 ? 0 : 1);
            base.name.setText(host.satellite ? pv_base_standard : pv_base_satellite);
            area.name.setText(host.referenceArea ? pv_area_clear : pv_area_action);
            if (overseas != null)
                overseas.value(s(Boolean.TRUE.equals(host.preferredOverseas()) ? pv_on : pv_service_off));
            address.hint(addressRequest != null        ? s(pv_address_loading)
                            : referenceAddress == null ? ""
                                                       : referenceAddress);
        } else if (page == Page.ACCESS || page == Page.HEALTH) {
            if (access != null) {
                access[0].value(s(host.runtime.hasConsent() ? pv_granted : pv_pending));
                access[1].value(s(host.precise()                         ? pv_precise
                                : host.runtime.hasForegroundPermission() ? pv_approx
                                : host.requestedAuthorization()          ? pv_denied
                                                                         : pv_not_requested));
                access[2].value(s(host.runtime.servicesEnabled() ? pv_on : pv_service_off));
                access[3].value(s(host.runtime.hasAccessKey() ? pv_configured : pv_missing));
                if (consentButton != null)
                    consentButton.setText(host.runtime.hasConsent() ? pv_withdraw : pv_grant);
                if (cold != null)
                    ((Switch) cold.view.getChildAt(cold.view.getChildCount() - 1))
                            .setChecked(host.coldLaunchScheduled());
            } else if (timeline != null)
                updateTimeline(events, first, error);
        }
    }
    private void updateTimeline(List<DiagnosticEvent> events, DiagnosticEvent first, DiagnosticEvent failure) {
        timeline.setContentDescription(host.fmt.timeline(events));
        summaryPair.setVisibility(events.isEmpty() ? View.GONE : View.VISIBLE);
        readings[0].setText(
                failure == null || failure.nativeCode == null ? "—" : failure.nativeCode.toString());
        readings[0].setTextColor(failure == null ? ui.ink : ui.bad);
        readings[1].setText(first == null ? "—" : seconds(first.elapsedMs) + " s");
        historyLabel.setText(s(events.isEmpty() ? pv_history : pv_attempt_timeline));
        Map<Long, List<DiagnosticEvent>> groups = new LinkedHashMap<>();
        for (DiagnosticEvent event : events)
            groups.computeIfAbsent((long) event.attempt, k -> new ArrayList<>()).add(event);
        if (groups.isEmpty()) {
            if (cards.getChildCount() == 0) {
                LinearLayout box = ui.column();
                box.setBackground(ui.shape(ui.surface, 15, true));
                cards.addView(box);
                layout.row(box, "empty", s(pv_none), s(pv_no_history_hint), 0, null);
            }
            return;
        }
        if (!choseInitialAttempt) {
            expanded.add((long) events.get(events.size() - 1).attempt);
            choseInitialAttempt = true;
        }
        if (attemptCards.isEmpty())
            cards.removeAllViews();
        for (Long id : new ArrayList<>(attemptCards.keySet()))
            if (!groups.containsKey(id)) {
                cards.removeView(attemptCards.remove(id));
                rendered.remove(id);
            }
        for (Map.Entry<Long, List<DiagnosticEvent>> item : groups.entrySet()) {
            long id = item.getKey();
            List<DiagnosticEvent> list = item.getValue();
            DiagnosticEvent last = list.get(list.size() - 1);
            boolean opened = expanded.contains(id);
            String signature =
                    opened ? last.recordedAtMs + "/" + list.size() : last.stage + "/" + last.nativeCode;
            if (signature.equals(rendered.get(id)))
                continue;
            rendered.put(id, signature);
            LinearLayout box = attemptCards.get(id);
            if (box == null) {
                box = ui.column();
                attemptCards.put(id, box);
                LinearLayout.LayoutParams pos = layout.lp(-1, -2);
                pos.bottomMargin = ui.dp(8);
                cards.addView(box, 0, pos);
                box.setBackground(ui.shape(ui.surface, 13, true));
                layout.pad(box, 13, 8);
            }
            box.removeAllViews();
            LinearLayout head = ui.row();
            head.setMinimumHeight(ui.dp(44));
            layout.flexible(
                    head, layout.text(s(id == 0 ? pv_map_attempt : pv_location_attempt), 14, ui.ink, true));
            for (DiagnosticEvent event : list) {
                if (event.failure && event.nativeCode != null) {
                    head.addView(layout.text(event.nativeCode + "  ", 13, ui.bad, true));
                    break;
                }
            }
            head.addView(layout.text(
                    "#" + id + "  " + host.fmt.clock(list.get(0).recordedAtMs) + (opened ? "  −" : "  +"), 10,
                    ui.muted, false));
            layout.tap(head, "attempt" + id, () -> {
                if (!expanded.add(id))
                    expanded.remove(id);
                rendered.remove(id);
                update();
            });
            box.addView(head);
            if (opened)
                for (int i = 0; i < list.size(); i++) {
                    DiagnosticEvent event = list.get(i);
                    boolean lastRow = i == list.size() - 1;
                    LinearLayout line = ui.row();
                    TextView name = layout.text(
                            host.fmt.eventName(event.stage), 12, event.failure ? ui.bad : ui.ink, true);
                    layout.flexible(line, name);
                    line.addView(layout.text("+" + seconds(event.elapsedMs) + " s", 10, ui.muted, false));
                    LinearLayout entry = ui.row();
                    entry.setGravity(android.view.Gravity.TOP);
                    LinearLayout words = ui.column();
                    words.addView(line);
                    TextView raw = layout.text(
                            event.stage + (event.nativeCode == null ? "" : " · " + event.nativeCode),
                            10, ui.muted, false);
                    raw.setTypeface(Typeface.MONOSPACE);
                    words.addView(raw);
                    layout.gap(words, 7);
                    entry.addView(timelineMark(lastRow, event.failure),
                            new LinearLayout.LayoutParams(ui.dp(17), android.view.ViewGroup.LayoutParams.MATCH_PARENT));
                    layout.flexible(entry, words);
                    box.addView(entry);
                }
            else
                box.addView(layout.text(last.stage + (last.nativeCode == null ? "" : " · " + last.nativeCode),
                        11, ui.muted, false));
        }
    }
    private View timelineMark(boolean last, boolean failure) {
        return new View(ui.context) {
            private final android.graphics.Paint pen = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                float x = ui.dp(4), y = ui.dp(7);
                pen.setColor(ui.outline);
                canvas.drawRect(x, 0, x + ui.dp(1), last ? y : getHeight(), pen);
                pen.setColor(failure ? ui.bad : last ? ui.success : ui.muted);
                canvas.drawCircle(x, y, ui.dp(3), pen);
                if (!last && !failure) {
                    pen.setColor(ui.surface);
                    canvas.drawCircle(x, y, ui.dp(2), pen);
                }
            }
        };
    }
    void stopSearch() {
        if (addressRequest != null)
            addressRequest.close();
        addressRequest = null;
        if (geocoder != null)
            geocoder.close();
        geocoder = null;
    }
    private void lookupReference() {
        if (!host.runtime.hasConsent()) {
            host.accessAction();
            return;
        }
        stopSearch();
        boolean bd = host.runtime.coordinateSystem == CoordinateSystem.BD09LL;
        GeoPoint point = new GeoPoint(
                bd ? 39.91510 : 39.90882, bd ? 116.40390 : 116.39747, host.runtime.coordinateSystem);
        try {
            geocoder = new PuntiviaGeocoder(host, host.runtime);
            addressRequest = geocoder.lookup(point, new PuntiviaGeocoder.Listener() {
                public void onAddress(PlaceAddress value) {
                    referenceAddress = value.formatted;
                    stopSearch();
                    update();
                }
                public void onError(LocationProblem error) {
                    referenceAddress = host.fmt.problem(error);
                    stopSearch();
                    update();
                }
            });
        } catch (LocationProblem error) {
            referenceAddress = host.fmt.problem(error);
            stopSearch();
        }
        update();
    }
    void run(boolean once) {
        if (once ? gettingOne : watching) {
            finish(once);
            status = pv_cancelled;
            update();
            return;
        }
        if (!host.ready()) {
            String code = !host.runtime.hasConsent()          ? "consentRequired"
                    : !host.runtime.hasAccessKey()            ? "missingKey"
                    : !host.runtime.hasForegroundPermission() ? "permissionDenied"
                                                              : "servicesDisabled";
            problem = new LocationProblem(code, "preflight", "");
            update();
            host.accessAction();
            return;
        }
        problem = null;
        final long began = SystemClock.elapsedRealtime();
        started = began;
        firstFix = null;
        sample = null;
        status = pv_waiting;
        if (once)
            gettingOne = true;
        else
            watching = true;
        PuntiviaLocation.Listener listener = new PuntiviaLocation.Listener() {
            public void onFix(LocationFix fix) {
                if (once)
                    finish(true);
                if (started == began && firstFix == null)
                    firstFix = SystemClock.elapsedRealtime() - began;
                sample = fix;
                status = pv_current;
                problem = null;
                update();
            }
            public void onError(LocationProblem error) {
                finish(once);
                problem = error;
                update();
            }
        };
        try {
            Subscription request = once ? host.runtime.locate(host.requestPolicy.firstFixTimeoutMs, listener)
                    : host.requestPolicy.staleAfterMs == null
                    ? host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, listener)
                    : host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, host.requestPolicy.staleAfterMs, freshness -> {
                          status = freshness == PuntiviaLocation.Freshness.STALE ? pv_stale_interval : pv_current;
                          update();
                      }, listener);
            lastTestId = request.requestId();
            if (once && gettingOne)
                single = request;
            else if (!once && watching)
                continuous = request;
            else
                request.close();
        } catch (LocationProblem e) {
            finish(once);
            problem = e;
        }
        update();
    }
    private void finish(boolean once) {
        if (once) {
            if (single != null)
                single.close();
            single = null;
            gettingOne = false;
        } else {
            if (continuous != null)
                continuous.close();
            continuous = null;
            watching = false;
        }
    }
    void stopOwned() {
        services.releaseForeground();
        if (gettingOne || watching)
            status = pv_cancelled;
        finish(true);
        finish(false);
    }
    void clear() {
        pendingInputs = null;
        policies.clear();
        directory.clear();
        maps.close();
        services.clear();
        settings.clear();
        stopSearch();
        referenceAddress = null;
        lookupResult = null;
        lookupPoint = null;
        lookupError = null;
        stopOwned();
        problem = null;
        sample = null;
        status = pv_idle;
        firstFix = null;
        lastTestId = null;
    }
}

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
        HOME,
        HISTORY, RECORDING_LIBRARY,
        BACKGROUND_DETAIL, BACKGROUND_RECORDS,
        HISTORY_RECORD,
        HISTORY_DIAGNOSTICS, HISTORY_REQUEST, HISTORY_EVENTS,
        APPLICATION,
        ACCESS,
        PLACE_PICKER,
        TWO_POINT_DISTANCE,
        STARS,
        PREFERENCES,
        GEOCODING,
        REVERSE_GEOCODING,
        COORDINATE_CONVERSION,
        SAMPLES,
        SAMPLE_HOTSPOT, SAMPLE_STORED_POSITION, SAMPLE_OFFLINE_LOCATION, SAMPLE_STARTUP,
        SAMPLE_CLUSTER, SAMPLE_HEAT, SAMPLE_TRACE, SAMPLE_PROJECTION, SAMPLE_FAVORITES, SAMPLE_QUERY, SAMPLE_REMINDER, SAMPLE_WEB, REGION_GEOMETRY,
        MAP_SETTINGS,
        FENCE_DETAIL,
        FENCE_ARCHIVE,
        FENCE_RECORD,
        NEARBY,
        NAV_CONDITIONS,
        COMPONENTS,
        REQUESTS,
        HEALTH,
        MAP_LAB,
        MAP_SEARCH,
        ROUTES,
        OFFLINE_MAPS,
        ATTACHED,
        FENCES,
        SERVICES,
        SETTINGS,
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
    private final EnumMap<Page, InspectorToolSurface.ReadingPosition> positions = new EnumMap<>(Page.class);
    private final InspectorSettings settings;
    final InspectorLocationServices services;
    final InspectorCapabilitySamples samples;
    final InspectorLocationSamples locationSamples;
    private final InspectorBackgroundPage backgroundPage;
    private final InspectorOfflinePage offlinePage;
    private final InspectorAccessPage accessPage;
    private final InspectorRuntimePage runtimePage;
    final InspectorMapLab maps;
    final InspectorPlaceTools places;
    private final InspectorCoordinateTools coordinates;
    private InspectorToolLayout.Row singleRow, watchRow, base, area, sampleAccuracy,
            sampleSystem;
    private TextView requestStatus;
    private InspectorChoiceField choices;
    private LinearLayout timeline, samplePanel;
    private View sampleTitle;
    private final Set<Long> expanded = new HashSet<>();
    private boolean choseInitialAttempt;
    private final Map<Long, LinearLayout> attemptCards = new LinkedHashMap<>();
    private final Map<Long, String> rendered = new HashMap<>();
    private final TextView[] readings = new TextView[2];
    private Subscription single, continuous;
    private boolean gettingOne, watching;
    private PuntiviaGeocoder geocoder;
    private Subscription addressRequest;
    private GeoPoint lookupPoint;
    private com.sandrox.puntivia.map.PlaceAddress lookupResult;
    private String lookupError;
    private long started;
    private Long firstFix;
    Long lastTestId;
    private final InspectorMapSettings mapSettings;
    private final InspectorHistoryPage historyPage;
    InspectorRecordingLibrary library;
    private InspectorRecordingLibrary.Reading pendingLibrary;
    void restoreLibrary(InspectorRecordingLibrary.Reading previous) {
        pendingLibrary=previous;
        open(Page.RECORDING_LIBRARY);
    }
    private InspectorHistoryQuery taskHistory;
    InspectorHistoryQuery historyQuery() {
        return page == Page.BACKGROUND_RECORDS ? taskHistory : page == Page.HISTORY_DIAGNOSTICS ? host.history.requests() : host.history.all;
    }
    // Page alone does not identify a reader: adjacent requests can share a receipt.
    private static final class HistoryStep {
        final InspectorHistoryPage.Visit visit;
        final InspectorRecordingLibrary.Reading archive;
        final InspectorHistoryQuery.Position list;
        final InspectorToolSurface.ReadingPosition position;
        HistoryStep(InspectorTools tools) {
            archive=tools.library==null ? null : tools.library.position();
            boolean records=tools.page==Page.BACKGROUND_RECORDS;
            list=records ? new InspectorHistoryQuery.Position(tools.taskHistory) : null;
            visit=records ? null : tools.historyPage.visit;
            position=tools.layout.surface.position();
        }
        void restore(InspectorTools tools, Page page) {
            tools.pendingLibrary=archive;
            tools.historyPage.visit=visit;
            if(list!=null) tools.taskHistory=list.restore(tools.host.history);
            tools.positions.put(page,position);
        }
    }
    private final TreeMap<Integer,HistoryStep> historySteps=new TreeMap<>();
    private void rememberHistoryStep() {
        if(page==Page.HISTORY_REQUEST || page==Page.HISTORY_RECORD || page==Page.BACKGROUND_RECORDS)
            historySteps.put(path.size(),new HistoryStep(this));
    }
    private Integer historyParent(String id) {
        for(Map.Entry<Integer,HistoryStep> entry:historySteps.entrySet()) {
            InspectorHistoryPage.Visit visit=entry.getValue().visit;
            if(visit!=null && visit.record.id.equals(id)) return entry.getKey();
        }
        return null;
    }
    boolean hasHistoryParent(String id) { return historyParent(id)!=null; }
    boolean showing(InspectorHistoryPage.Visit visit) {
        return historyPage.visit==visit && (page==Page.HISTORY_REQUEST || page==Page.HISTORY_RECORD);
    }
    void openSavedHistory(InspectorSavedHistory saved) {
        if(!host.runtime.hasConsent()) return;
        InspectorHistoryPage.Visit current=historyPage.visit;
        boolean linked=current!=null && showing(current) && current.record.id.equals(saved.record.id);
        if(library==null && !linked && page!=Page.HISTORY) return;
        boolean sibling=linked && current.saved!=null;
        if(!sibling) historySteps.put(path.size(),new HistoryStep(this));
        historyPage.visit=new InspectorHistoryPage.Visit(saved.record,null);
        historyPage.visit.saved=saved;
        Page next=saved.record.isRequest() ? Page.HISTORY_REQUEST : Page.HISTORY_RECORD;
        if(sibling) positions.remove(next);
        navigate(next,!sibling);
    }
    void openHistory(InspectorHistoryDatabase.Record record, InspectorRequestEvidence.Link link) {
        if(!host.runtime.hasConsent()) return;
        Integer target=record.isRequest() ? historyParent(record.id) : null;
        if(target!=null) {
            while(path.size()>target+1) path.removeLast();
            historySteps.tailMap(target,false).clear();
            back();
            return;
        }
        rememberHistoryStep();
        historyPage.visit=new InspectorHistoryPage.Visit(record,link);
        open(record.isRequest()?Page.HISTORY_REQUEST:Page.HISTORY_RECORD);
    }
    void openRequestHistory(InspectorRequestEvidence evidence, boolean matching) {
        if(!host.runtime.hasConsent()) return;
        rememberHistoryStep();
        InspectorHistoryFilter f=evidence.link.reports(evidence.request.id,matching);
        InspectorHistoryText text=new InspectorHistoryText(host);
        String title=text.summary(evidence.request)+" · "+text.date(evidence.request.receivedAtMs,true);
        taskHistory=host.history.reader(f.task,title,f.request,false);
        taskHistory.openRequests=evidence.link.open;
        host.history.read(taskHistory,f,0,false);
        open(Page.BACKGROUND_RECORDS);
    }
    private InspectorBackgroundDetail backgroundDetail;
    void openBackgroundDetail(InspectorBackgroundTask.Run run) {
        rememberHistoryStep();
        backgroundDetail = new InspectorBackgroundDetail(host, layout, run.id);
        open(Page.BACKGROUND_DETAIL);
    }
    InspectorBackgroundDetail.Reading backgroundReading() {
        return backgroundDetail == null ? null : new InspectorBackgroundDetail.Reading(backgroundDetail);
    }
    void restoreBackground(InspectorBackgroundDetail.Reading reading) {
        backgroundDetail = new InspectorBackgroundDetail(host, layout, reading);
        open(Page.BACKGROUND_DETAIL);
    }
    void openBackgroundHistory(InspectorBackgroundTask.Run run) {
        taskHistory =
            host.history.query(run.id, s(pv_background_started) + " · " + host.fmt.clock(run.started));
        positions.remove(Page.BACKGROUND_RECORDS);
        open(Page.BACKGROUND_RECORDS);
    }
    private final InspectorGeofencePage fencePage;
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
        layout = new InspectorToolLayout(ui, ui.toolPages[tabIndex == 0 ? 3 : tabIndex - 1]);
        maps = new InspectorMapLab(host, this, layout);
        places = new InspectorPlaceTools(host, this, layout);
        services = new InspectorLocationServices(host, this, layout);
        locationSamples = new InspectorLocationSamples(host, this, layout);
        backgroundPage = new InspectorBackgroundPage(host, this, layout);
        offlinePage = new InspectorOfflinePage(host, this, layout);
        accessPage = new InspectorAccessPage(host, layout);
        runtimePage = new InspectorRuntimePage(host, layout);
        coordinates = new InspectorCoordinateTools(host, this, layout);
        settings = new InspectorSettings(host, this, layout);
        samples = new InspectorCapabilitySamples(host, this, layout);
        mapSettings = new InspectorMapSettings(host, this, layout);
        historyPage = new InspectorHistoryPage(host, this, layout);
        fencePage = new InspectorGeofencePage(host, this, layout);
    }
    void openCallbacks() {
        settings.enter(Page.CALLBACKS);
    }
    void openParameters() { settings.openParameters(); }
    void openSettings() {
        settings.enter(Page.SETTINGS);
    }
    void bind(InspectorViews views) {
        ui = views;
        layout.bind(views, views.toolPages[tabIndex == 0 ? 3 : tabIndex - 1]);
    }
    private String s(int key) {
        return ui.s(key);
    }
    private boolean backToMap;
    void openNearby(GeoPoint point, com.sandrox.puntivia.map.PlaceAddress value) {
        lookupPoint = point;
        lookupResult = value;
        lookupError = null;
        if (tabIndex == 0) host.openMapContext(Page.NEARBY);
        else { backToMap = true; host.showPage(false); open(Page.NEARBY); }
        if (value == null)
            queryNearby();
    }
    private void queryNearby() {
        if (lookupPoint == null || !host.runtime.hasConsent())
            return;
        stopSearch();
        if (lookupError != null) { lookupError = null; open(Page.NEARBY); }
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
                    if (lookupPoint != input || page != Page.NEARBY) return;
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
            if (lookupError == null) layout.note(s(pv_address_loading));
            else {
                layout.gap(layout.page, 12);
                layout.receipt(lookupError, "nearbyError");
                layout.gap(layout.page, 10);
                layout.button(layout.page, pv_retry, "retryLookup", R.drawable.pv_refresh, this::queryNearby, false);
            }
            return;
        }
        layout.page.addView(new InspectorAddressHeading(ui, lookupResult));
        layout.section(s(pv_nearby_places), Integer.toString(lookupResult.nearby.size()));
        LinearLayout list = layout.panel();
        list.setTag("puntivia.nearbyResults");
        List<String> identifiers = new ArrayList<>();
        for (com.sandrox.puntivia.map.PlaceAddress.Place place : lookupResult.nearby) {
            layout.row(list, "nearby." + list.getChildCount(), place.name, Objects.toString(place.address, ""), 0, null);
            if (place.id != null && !place.id.isEmpty()) identifiers.add(place.name + "\nPOI UID · " + place.id);
        }
        if (lookupResult.nearby.isEmpty())
            layout.row(list, "nearbyEmpty", s(pv_no_places), "", 0, null);
        if (!identifiers.isEmpty()) {
            layout.gap(layout.page, 12);
            layout.technical(layout.page, String.join("\n\n", identifiers), "nearbyTechnical", pv_history_technical);
        }
    }

    void back() {
        if (tabIndex == 0 && path.size() <= 1) {
            host.projectMap();
            return;
        }
        if (path.isEmpty()) {
            host.showPage(true);
            return;
        }
        boolean fromMap = page == Page.NEARBY;
        Page parent = path.removeLast();
        HistoryStep step=historySteps.remove(path.size());
        if(step!=null) step.restore(this,parent);
        navigate(parent, false);
        if (backToMap && (path.isEmpty() || fromMap)) {
            backToMap = false;
            host.showPage(true);
        }
    }
    void home() {
        path.clear();
        historySteps.clear();
        historyPage.visit=null;
        positions.clear();
        backToMap = false;
        navigate(rootPage, false);
    }
    void refresh() { positions.put(page, layout.surface.position()); navigate(page, false); }
    void replace(Page next) {
        navigate(next, false);
    }
    void open(Page selected) {
        if (tabIndex != 1 && tabIndex != 0 && (selected == Page.MAP_LAB || selected == Page.MAP_SEARCH || selected == Page.ROUTES || selected == Page.OFFLINE_MAPS)) {
            host.openMapTool(selected); return;
        }
        navigate(selected, true);
    }
    private void navigate(Page selected, boolean push) {
        finishParameterEditing();
        if (push && path.peekLast() == selected
                && ((page == Page.SNAPSHOT && selected == Page.CALLBACKS)
                        || (page == Page.CALLBACKS && selected == Page.SNAPSHOT))) {
            path.removeLast();
            push = false;
        }
        // Each visit owns its reading position, including original → saved views of the same row.
        if (selected != page || (push && (selected == Page.HISTORY_REQUEST || selected == Page.HISTORY_RECORD))) {
            positions.put(page, layout.surface.position());
            if (push) {
                path.addLast(page);
                positions.remove(selected);
            }
        }
        if (page == Page.BACKGROUND_DETAIL && selected != page) {
            backgroundDetail.close();
            backgroundDetail = null;
        }
        if (page == Page.REQUESTS && selected != page && host.standaloneMap()) stopOwned();
        if (InspectorCoordinateTools.handles(page) && page != selected) coordinates.close();
        if (maps.handles(page) && page != selected)
            maps.leaving(page, selected);
        if (samples.handles(page) && selected != page) { samples.pause(); if(selected != Page.PLACE_PICKER) samples.leave(); }
        if (InspectorLocationSamples.handles(page) && selected != page) locationSamples.leave();
        if (services.handles(page) && selected != page)
            services.leave();
        stopSearch();
        places.leave();
        if (page != selected) {
            if (selected == Page.HEALTH) {
                expanded.clear();
                choseInitialAttempt = false;
            }
        }
        page = selected;
        if (host.tools == this) host.syncPageBack();
        boolean home = path.isEmpty(), embedded = !host.standaloneMap();
        String title = samples.handles(page) ? samples.title() : page == Page.PLACE_PICKER ? places.pickerTitle
                                          : s(title(page));
        String parent = tabIndex == 0 && path.size() <= 1 ? s(pv_map)
            : path.isEmpty() ? s(embedded ? pv_return_host : pv_tools) : s(title(path.peekLast()));
        layout.surface.showNavigation(page != Page.HOME || !home || embedded || host.coldTools);
        if (page == Page.HISTORY) title = s(pv_history);
        String imprint = null;
        if (home && !embedded) {
            if (page == Page.HISTORY) imprint = "PUNTIVIA / LOGBOOK";
            if (page == Page.APPLICATION) imprint = "PUNTIVIA / SETTINGS";
            if (ui.context.getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_LANDSCAPE) imprint = null;
        }
        layout.heading(title,
                embedded                 ? s(pv_host_session)
                        : host.coldTools ? s(pv_cold_session)
                                         : "",
                home ? (embedded ? host::finish : null) : this::back, parent, home, imprint);
        choices = null;
        timeline = null;
        attemptCards.clear();
        rendered.clear();
        historyPage.suspend();
        if (library!=null) { library.close(); library=null; }
        switch (page) {
            case GEOCODING: case REVERSE_GEOCODING: case COORDINATE_CONVERSION:
                coordinates.show(); break;
            case MAP_SEARCH: places.searchPage(); break;
            case PLACE_PICKER: places.pickerPage(); break;
            case TWO_POINT_DISTANCE: places.distancePage(); break;
            case STARS: places.starsPage(); break;
            case HOME:
                homePage();
                break;
            case RECORDING_LIBRARY:
                if (!host.runtime.hasConsent()) { historyPage.show(); break; }
                library=new InspectorRecordingLibrary(host,layout);
                library.show(pendingLibrary);
                break;
            case BACKGROUND_DETAIL:
                backgroundDetail.show();
                break;
            case BACKGROUND_RECORDS:
            case HISTORY:
            case HISTORY_RECORD:
            case HISTORY_DIAGNOSTICS: case HISTORY_REQUEST: case HISTORY_EVENTS:
                historyPage.show();
                break;
            case APPLICATION:
                layout.section(pv_application_preferences);
                destination(layout.panel(), Page.PREFERENCES, pv_preferences, "preferences", 0);
                layout.section(pv_host_environment);
                LinearLayout environment = layout.panel();
                destination(environment, Page.ACCESS, pv_access_tab, "access_tab", 0);
                destination(environment, Page.COMPONENTS, pv_runtime_components, "runtime_components", pv_runtime_components_hint);
                layout.section(pv_reference_help);
                LinearLayout reference = layout.panel();
                destination(reference, Page.SAMPLES, pv_capability_samples, "capability_samples", pv_samples_hint);
                break;
            case ACCESS:
                accessPage.show();
                break;
            case PREFERENCES:
                new InspectorPreferences(host, layout).show();
                break;
            case SAMPLES:
                samples.menu();
                break;
            case NEARBY:
                nearby();
                break;
            case MAP_SETTINGS:
                mapSettings.render();
                break;
            case REQUESTS:
                requests();
                break;
            case HEALTH:
                health();
                break;
            case NAV_CONDITIONS:
            case MAP_LAB:
            case ROUTES:
                maps.show();
                break;
            case OFFLINE_MAPS:
                offlinePage.show();
                break;
            case FENCES: case FENCE_DETAIL: case FENCE_ARCHIVE: case FENCE_RECORD:
                fencePage.show(); break;
            case SERVICES:
                backgroundPage.show();
                break;
            case SAMPLE_HOTSPOT: case SAMPLE_STORED_POSITION: case SAMPLE_OFFLINE_LOCATION:
                locationSamples.show(); break;
            case COMPONENTS:
                runtimePage.show(); break;
            case ATTACHED:
                services.render();
                break;
            case SAMPLE_CLUSTER: case SAMPLE_HEAT: case SAMPLE_TRACE: case SAMPLE_PROJECTION:
            case SAMPLE_FAVORITES: case SAMPLE_QUERY: case SAMPLE_REMINDER: case SAMPLE_WEB: case SAMPLE_STARTUP: case REGION_GEOMETRY:
                samples.show(); break;
            default: settings.show(); break;
        }
        pendingLibrary=null;
        if (pendingInputs != null) { visitInputs(layout.surface, true); pendingInputs = null; }
        if (library!=null) return;
        InspectorToolSurface.ReadingPosition position = positions.get(selected);
        layout.surface.scroll.post(() -> {
            if (page == selected)
                layout.surface.restore(position);
        });
        update();
    }
    boolean atRoot() { return path.isEmpty(); }
    static final class RequestPath {
        private final InspectorHistoryPage.Visit request;
        private final TreeMap<Integer,HistoryStep> steps;
        private final Deque<Page> path;
        private final EnumMap<Page,InspectorToolSurface.ReadingPosition> positions;
        private final InspectorHistoryQuery.Position history, requests;
        RequestPath(InspectorTools tools) {
            tools.rememberScroll();
            request=tools.historyPage.visit;
            steps=new TreeMap<>(tools.historySteps);
            path=new ArrayDeque<>(tools.path);
            positions=new EnumMap<>(tools.positions);
            history=new InspectorHistoryQuery.Position(tools.host.history.all);
            requests=new InspectorHistoryQuery.Position(tools.host.history.requests());
        }
        void restore(InspectorTools tools) {
            history.restore(tools.host.history.all);
            requests.restore(tools.host.history.requests());
            tools.historyPage.visit=request;
            tools.historySteps.clear();
            tools.historySteps.putAll(steps);
            tools.path.clear();
            tools.path.addAll(path);
            tools.positions.clear();
            tools.positions.putAll(positions);
            tools.page=Page.HISTORY_REQUEST;
            tools.navigate(tools.page,false);
        }
    }

    void rememberScroll() {
        if (library!=null) {
            pendingLibrary=library.position();
            return;
        }
        positions.put(page, layout.surface.position());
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
        InspectorToolLayout.Row row = layout.row(group, id, s(title), hint == 0 ? "" : s(hint), R.drawable.pv_chevron, () -> {
            if (target == Page.SETTINGS || target == Page.CALLBACKS || target == Page.SNAPSHOT) settings.enter(target);
            else open(target);
        });
        if (target == Page.PREFERENCES) {
            row.name.setTextSize(20);
            row.name.setTypeface(InspectorOptics.chinese(ui) ? ui.displaySerif : ui.serif);
        }
    }
    private void homePage() {
        Runnable record = () -> InspectorRecordingScreen.open(host,null,true);
        Runnable tasks = () -> InspectorTaskChooser.open(host, record, () -> open(Page.SERVICES));
        new InspectorTaskMenu(layout, target -> {
            if (target == Page.SETTINGS) openParameters();
            else open(target);
        }).home(host.recording, host.backgroundTask(), tasks, record);
    }
    int title(Page page) {
        if (page == Page.NEARBY) return pv_map_address_details;
        if (page == Page.COMPONENTS) return pv_runtime_components;
        if (InspectorLocationSamples.handles(page)) return InspectorLocationSamples.title(page);
        if (page == Page.BACKGROUND_DETAIL) return pv_background_detail;
        if (page == Page.SERVICES) return pv_provider_services;
        if (page == Page.FENCES) return pv_fence_monitor;
        if (page == Page.FENCE_ARCHIVE) return pv_fence_archive;
        if (page == Page.FENCE_RECORD) return pv_fence_record;
        if (page == Page.FENCE_DETAIL) return pv_fence_detail;
        if (InspectorCoordinateTools.handles(page)) return InspectorCoordinateTools.title(page);
        if (page == Page.PLACE_PICKER) return pv_place_picker;
        if (page == Page.TWO_POINT_DISTANCE) return pv_two_point_distance;
        if (page == Page.STARS) return pv_stars;
        if (page == Page.OFFLINE_MAPS)
            return pv_offline_maps;
        return page == Page.BACKGROUND_RECORDS ? (taskHistory != null && taskHistory.request != null ? pv_history_request_samples : pv_background_records)
            : page == Page.RECORDING_LIBRARY   ? pv_recording_library
            : page == Page.HISTORY             ? pv_history
            : page == Page.HISTORY_DIAGNOSTICS ? pv_history_diagnostics
            : page == Page.HISTORY_EVENTS      ? pv_history_events
            : page == Page.HISTORY_REQUEST && historyPage.visit!=null && historyPage.visit.saved!=null ? pv_archive_projection
            : page == Page.HISTORY_RECORD && historyPage.visit!=null && historyPage.visit.saved!=null ? pv_archive_receipt
            : page == Page.HISTORY_REQUEST     ? pv_request_detail
            : page == Page.HISTORY_RECORD      ? pv_receipt_detail
            : page == Page.APPLICATION         ? pv_application
            : page == Page.ACCESS              ? pv_access_tab
            : page == Page.HOME                ? pv_tools
            : page == Page.PREFERENCES         ? pv_preferences
            : page == Page.SAMPLES             ? pv_capability_samples
            : samples.handles(page)           ? samples.titleResource(page)
            : page == Page.MAP_SETTINGS        ? pv_map_settings
            : page == Page.REQUESTS            ? pv_requests
            : maps.handles(page)               ? maps.title(page)
            : services.handles(page)           ? services.title(page)
            : page == Page.SETTINGS            ? settings.profileTitle()

            : page == Page.SNAPSHOT  ? pv_snapshot
            : page == Page.CALLBACKS ? pv_callbacks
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
        layout.pad(requestStatus, 16, 16);
        requestStatus.setBackground(InspectorOptics.material(ui, InspectorOptics.Material.FACE, 18));
        requestStatus.setTag("puntivia.information");
        layout.page.addView(requestStatus);
        layout.section(pv_run_tests);
        LinearLayout group = layout.panel();
        singleRow =
                layout.command(group, "locate", s(pv_once), s(pv_once_hint), R.drawable.pv_locate, false, () -> run(true));
        watchRow = layout.command(
                group, "watch", s(pv_watch), s(pv_watch_hint), R.drawable.pv_pulse, false, () -> run(false));
        if (!host.standaloneMap()) {
            layout.section(pv_new_fix_deadline);
            choices = layout.choice(pv_new_fix_deadline, "deadlineChoice", new String[] {"15 s", "90 s"}, new String[] {"deadline", "deadline90"}, host.requestPolicy.firstFixTimeoutMs == 15000 ? 0 : 1, i -> {
                host.requestPolicy.firstFixTimeoutMs = i == 0 ? 15000 : 90000;
                update();
            });
        }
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
    private void health() {
        timeline = ui.column();
        layout.page.addView(timeline);
        timeline.setTag("puntivia.diagnostics");
        historySummary();
    }
    private LinearLayout summaryPair, cards;
    private TextView historyLabel;
    private void historySummary() {
        summaryPair = ui.column();
        timeline.addView(summaryPair);
        layout.gap(summaryPair, 16);
        layout.line(summaryPair, 0);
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
            readings[i].setTypeface(ui.numericSerif);
            col.addView(readings[i]);
            layout.flexible(pair, col);
        }
        summaryPair.addView(pair);
        layout.line(summaryPair, 0);
        layout.gap(timeline, 18);
        historyLabel = layout.text(s(pv_attempt_timeline), 12, ui.sub, true);
        timeline.addView(historyLabel);
        layout.gap(timeline, 8);
        cards = ui.column();
        timeline.addView(cards);
    }
    private String seconds(long ms) {
        return String.format(Locale.getDefault(), "%.2f", ms / 1000.0);
    }
    void updateTasks() {
        if (page == Page.SERVICES)
            backgroundPage.update();
        if (page == Page.OFFLINE_MAPS)
            offlinePage.update();
    }
    void update() {
        if (page == Page.BACKGROUND_DETAIL) {
            backgroundDetail.checkConsent();
            return;
        }
        if (page==Page.RECORDING_LIBRARY) {
            if (host.runtime.hasConsent()!=(library!=null)) replace(page);
            else if (library!=null) library.update();
            return;
        }
        if (page == Page.ACCESS) { accessPage.update(); return; }
        if (page == Page.COMPONENTS) { runtimePage.update(); return; }
        if (page == Page.SERVICES) {
            backgroundPage.update();
            return;
        }
        if (page == Page.OFFLINE_MAPS) {
            offlinePage.update();
            return;
        }
        if (page == Page.MAP_SETTINGS) { mapSettings.refreshIndoor(); return; }
        if (page == Page.HISTORY || page == Page.BACKGROUND_RECORDS || page == Page.HISTORY_RECORD || page == Page.HISTORY_DIAGNOSTICS || page == Page.HISTORY_REQUEST || page == Page.HISTORY_EVENTS) {
            historyPage.update();
            return;
        }
        if (services.handles(page) || InspectorLocationSamples.handles(page)) return;
        if (samples.handles(page) || maps.handles(page)) return;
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
            requestStatus.setTextColor(problem == null ? ui.ink : ui.bad);
            requestStatus.setText(lastTestId == null ? caption : caption + "   ·   #" + lastTestId);
            requestStatus.setContentDescription(caption + "\n" + host.fmt.sample(sample));
            if (!host.standaloneMap()) choices.select(host.requestPolicy.firstFixTimeoutMs == 15000 ? 0 : host.requestPolicy.firstFixTimeoutMs == 90000 ? 1 : -1);
            singleRow.name.setText(gettingOne ? pv_cancel_once : pv_once);
            singleRow.icon.setImageResource(gettingOne ? R.drawable.pv_stop : R.drawable.pv_locate);
            watchRow.name.setText(watching ? pv_stop : pv_watch);
            watchRow.icon.setImageResource(watching ? R.drawable.pv_stop : R.drawable.pv_pulse);
            samplePanel.setVisibility(sample == null ? View.GONE : View.VISIBLE);
            sampleTitle.setVisibility(sample == null ? View.GONE : View.VISIBLE);
            if (sample != null) {
                sampleAccuracy.value(host.fmt.accuracy(sample));
                sampleSystem.value(InspectorCoordinateText.systemName(sample.coordinate.coordinateSystem));
            }
        } else if (page == Page.HEALTH && timeline != null) {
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
            }
            box.removeAllViews();
            LinearLayout head = ui.row();
            head.setMinimumHeight(ui.dp(48));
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
                            host.fmt.eventName(event.stage), 13, event.failure ? ui.bad : ui.ink, true);
                    layout.flexible(line, name);
                    line.addView(layout.text("+" + seconds(event.elapsedMs) + " s", 11, ui.sub, false));
                    LinearLayout entry = InspectorLogEntry.event(ui, i == 0, lastRow, event.failure);
                    LinearLayout words = ui.column();
                    words.addView(line);
                    TextView raw = layout.text(
                            event.stage + (event.nativeCode == null ? "" : " · " + event.nativeCode),
                            11, ui.sub, false);
                    raw.setTypeface(Typeface.MONOSPACE);
                    words.addView(raw);
                    layout.pad(words, 0, 6);
                    entry.addView(words);
                    box.addView(entry);
                }
            else
                box.addView(layout.text(last.stage + (last.nativeCode == null ? "" : " · " + last.nativeCode),
                        11, ui.muted, false));
        }
    }
    void stopSearch() {
        if (addressRequest != null)
            addressRequest.close();
        addressRequest = null;
        if (geocoder != null)
            geocoder.close();
        geocoder = null;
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
    private void finishParameterEditing() {
        settings.finishInput();
    }
    void stopOwned() {
        coordinates.close();
        finishParameterEditing();
        services.releaseForeground();
        locationSamples.pause();
        samples.pause();
        if (gettingOne || watching)
            status = pv_cancelled;
        finish(true);
        finish(false);
    }
    void clear() {
        if (backgroundDetail != null) backgroundDetail.close();
        pendingInputs = null;
        maps.close();
        services.clear();
        locationSamples.clear();
        settings.clear();
        stopSearch();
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

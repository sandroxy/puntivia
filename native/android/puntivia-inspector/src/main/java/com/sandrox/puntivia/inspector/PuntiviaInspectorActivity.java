package com.sandrox.puntivia.inspector;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.location.LocationManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.TextureMapView;
import com.sandrox.puntivia.map.MapEvents;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.function.Consumer;
import android.widget.LinearLayout;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Subclass to supply the host's existing runtime. The default entry observes diagnostics passively. */
public abstract class PuntiviaInspectorActivity extends Activity {
    protected abstract PuntiviaLocation provideRuntime();
    /** Provide the display values currently used by an embedding host. Null follows the system. */
    protected java.util.Locale inspectorLanguage() {
        return null;
    }
    protected Boolean inspectorDarkAppearance() {
        return null;
    }
    protected Integer inspectorAccentColor() {
        return null;
    }
    InspectorDisplay display;
    final InspectorGeometryRenderer geometryRenderer = new InspectorGeometryRenderer(this);
    private GeoPoint renderedSelection;
    private Integer geometryAccent;
    private boolean workspaceFocusScheduled;
    /** Embedded hosts can permit explicit test requests while keeping their normal map and access policy. */
    /** Return a notification only when the host opts in to foreground location services. */
    protected android.app.Notification locationServiceNotification() { return null; }
    protected boolean allowsConfigurationTests() { return standaloneMap(); }

    protected boolean standaloneMap() {
        return false;
    }
    protected boolean consumeColdLaunch() {
        return false;
    }
    protected boolean coldLaunchScheduled() {
        return false;
    }
    protected void scheduleColdLaunch(boolean scheduled) {}
    protected CoordinateSystem preferredSystem() {
        return runtime.coordinateSystem;
    }
    protected void selectSystem(CoordinateSystem system) {}
    /** Return null when the host does not offer a next-launch overseas preference. */
    protected Boolean preferredOverseas() {
        return null;
    }
    protected void selectOverseas(boolean enabled) {}
    /** Host-owned restore target; null preserves the corresponding launch preference. */
    protected CoordinateSystem preferredSystemBaseline() { return null; }
    protected Boolean preferredOverseasBaseline() { return null; }
    protected boolean offerPrivacyOnLaunch() {
        return true;
    }
    protected void requestPrivacy(Consumer<Boolean> decision) {
        decision.accept(false);
    }
    /** Presents the host's own privacy copy using the standalone inspector's surface and typography. */
    protected final void showPrivacyNotice(
            String title, String message, String confirm, String later, Consumer<Boolean> decision) {
        InspectorDialog dialog = new InspectorDialog(ui);
        dialog.setTitle(title); dialog.setMessage(message);
        dialog.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, later, false, (d, which) -> decision.accept(false));
        dialog.setButton(android.content.DialogInterface.BUTTON_POSITIVE, confirm, false, (d, which) -> decision.accept(true));
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).setTag("puntivia.consentLater");
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTag("puntivia.consentAllow");
        dialog.setOnCancelListener(d -> decision.accept(false));
        dialog.show();
    }
    protected void changeConsent(boolean granted) {}
    protected boolean providesAccessControls() {
        return standaloneMap();
    }
    protected boolean requestedAuthorization() {
        return true;
    }
    protected void requestHostAuthorization() {}

    PuntiviaLocation runtime;
    InspectorViews ui;
    InspectorTrackPlayer trackPlayer;
    InspectorRecording recording;
    InspectorRecordingScreen recordingScreen;
    InspectorFormat fmt;
    InspectorTools tools;
    private InspectorTools[] sections;
    InspectorHistory history;
    private InspectorOfflineMaps offlineMaps;
    InspectorOfflineMaps offlineMaps() {
        if (offlineMaps == null)
            offlineMaps = new InspectorOfflineMaps(this);
        return offlineMaps;
    }
    private InspectorBackgroundTask backgroundTask;
    InspectorBackgroundTask backgroundTask() {
        if (backgroundTask == null)
            backgroundTask = new InspectorBackgroundTask(this);
        return backgroundTask;
    }
    boolean isInspectorForeground() {
        return foreground;
    }
    void refreshTaskPages() {
        if (!foreground || sections == null)
            return;
        for (InspectorTools section : sections)
            section.updateTasks();
    }
    final InspectorLocationConfiguration configuration = new InspectorLocationConfiguration();
    final InspectorRequestPolicy requestPolicy = new InspectorRequestPolicy();
    private int selectedTab;
    private Runnable unregisterPageBack;
    private PuntiviaMap map;
    private InspectorTrackMap reviewMap;
    private boolean deferredMapReady;
    PuntiviaMap currentMap() { return map; }
    void mapPreferencesDidChange() { if (map == null) { failedMap = false; mapError = null; } }
    private final java.util.Set<InspectorMapLab> mapWorkspaces = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private InspectorDrawing drawing;
    private InspectorGeofences fenceTask;
    InspectorGeofences fences() { if (fenceTask == null) fenceTask = new InspectorGeofences(this); return fenceTask; }
    java.util.List<InspectorFenceRegion> drawingRegions() {
        java.util.List<InspectorFenceRegion> result = new java.util.ArrayList<>();
        for (InspectorMapLab workspace : mapWorkspaces) result.addAll(workspace.drawings.regions());
        return result;
    }
    private Runnable workspaceFocus;
    private Subscription diagnostics, privacyChanges;
    private InspectorMapRequests mapRequests;
    private int footerHeight = -1, footerBottom = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        public void run() {
            if (foreground && mapPage && recordingScreen == null) {
                expireCenter();
                // A compact live card displays only one time-dependent value.
                if (!expanded && drawing == null && context.kind == InspectorMapContext.Kind.DEVICE
                        && locationError == null && mapError == null && map != null && !mapRequests.waitingForCenter()
                        && deviceAddress.state != InspectorAddress.State.WAITING && usableFix()) {
                    ui.subtitle.setText(fmt.age(fix, sampleAge(fix)));
                } else render();
                main.postDelayed(this, 1000);
            }
        }
    };
    InspectorMapPreferences mapPreferences;
    boolean coldTools;
    private boolean foreground, mapPage, prompted, expanded, explicitWatch, fresh, failedMap;
    private static final class CameraFocus {
        final GeoPoint point;
        final Float zoom;
        CameraFocus(GeoPoint point, Float zoom) { this.point = point; this.zoom = zoom; }
    }
    private CameraFocus pendingFocus;
    private boolean focusScheduled;
    private Subscription accessChanges, headingWatch;
    private Double bearing;
    private boolean signalOnPlacement;
    private final InspectorAddress deviceAddress = new InspectorAddress(),
                                   pickedAddress = new InspectorAddress();
    private LocationFix fix;
    PuntiviaMap.BasemapPlace inspectedPlace() {
        return context.place;
    }
    com.sandrox.puntivia.map.PlaceAddress inspectedAddress() {
        return context.point == null ? deviceAddress.result : pickedAddress.result;
    }
    private InspectorStars starStore;
    private InspectorStarMap starMap;
    InspectorStars stars() { if (starStore == null) starStore = new InspectorStars(this); return starStore; }
    InspectorPlace currentPlace() { return fix == null ? null : new InspectorPlace(fix.coordinate, ui.s(pv_use_current_position), fix.details.address() != null ? fix.details.address() : deviceAddress.address == null ? "" : deviceAddress.address, ""); }
    InspectorPlace selectedPlace() {
        GeoPoint point = context.original == null ? context.point : context.original;
        return point == null ? null : new InspectorPlace(point, context.name, context.address != null ? context.address : pickedAddress.address == null ? "" : pickedAddress.address, context.identifier);
    }
    void showStar(InspectorStars.Item item, boolean focus) {
        try { sections[0].maps.showStar(item, focus); }
        catch (RuntimeException error) { notification.show(ui.toolbar, InspectorNotification.Kind.ERROR, error.getMessage()); }
    }
    void starDisplayedPoint() {
        if(context.drawing!=null){if(context.shape.star!=null)context.drawing.unstar(context.shape.star,() -> {});else context.drawing.star(context.objectID,context.shape);return;}
        InspectorPlace point = selectedPlace();
        if (point == null && fix != null) point = new InspectorPlace(fix.coordinate,"",fix.details.address()!=null?fix.details.address():deviceAddress.address==null?"":deviceAddress.address,"");
        if (point == null || savingStar) return;
        String identity = context.readingIdentity();
        GeoPoint displayPoint = context.point == null ? fix.coordinate : context.point;
        InspectorStars.Item item = new InspectorStars.Item("point:" + point.id(), "", 0, java.util.Collections.singletonList(point)).withDisplay(pointDisplay());
        savingStar = true; render();
        stars().add(item, (saved, error) -> {
            savingStar = false;
            if (error != null) notification.show(ui.toolbar, InspectorNotification.Kind.ERROR, error.getMessage());
            else {
                if (context.readingIdentity().equals(identity)) {
                    context = InspectorMapContext.starred(displayPoint, saved); render();
                }
                notification.show(ui.toolbar, InspectorNotification.Kind.SUCCESS, ui.s(pv_starred_notice)); showStar(saved, false);
            }
            render();
        });
    }
    LocationFix displayedFix() { return fix; }
    private InspectorMapContext context = InspectorMapContext.device();
    private String readingIdentity = "";
    private boolean savingStar;
    private final java.util.Set<Integer> observationKeys = new java.util.HashSet<>();
    private LocationProblem locationError, mapError;
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        runtime = provideRuntime();
        Object retained = getLastNonConfigurationInstance();
        RetainedTracks tracks = retained instanceof RetainedTracks ? (RetainedTracks) retained : null;
        recording = tracks == null ? new InspectorRecording(standaloneMap()
                ? new java.io.File(getNoBackupFilesDir(),"puntivia-inspector/recordings.sqlite") : null) : tracks.recording;
        if (!runtime.hasConsent()) recording.clear();
        if (tracks != null && tracks.background != null) {
            if (tracks.background.runtime == runtime && runtime.hasConsent()
                    && tracks.history.persistent == standaloneMap()) {
                backgroundTask = tracks.background;
                history = tracks.history;
            } else {
                if (recording.running()) recording.clear();
                tracks.background.stop("background_host_ended", null);
                tracks.history.close();
            }
        }
        if (standaloneMap() && !recording.running() && (backgroundTask == null || !backgroundTask.active())) {
            try { InspectorLocationConfiguration.apply(runtime, runtime.settings(false)); }
            catch (LocationProblem error) { configuration.error = error.getMessage(); }
        }
        if (state != null && state.containsKey("firstFixTimeoutMs")) {
            requestPolicy.firstFixTimeoutMs = state.getLong("firstFixTimeoutMs");
            requestPolicy.staleAfterMs = state.containsKey("staleAfterMs") ? state.getLong("staleAfterMs") : null;
        }
        Runnable refreshHistory = () -> {
            if (sections != null) for (InspectorTools section : sections) section.update();
        };
        if (history == null)
            history = new InspectorHistory(this, runtime, standaloneMap(), refreshHistory);
        else history.changed = refreshHistory;
        history.taskForObservation = backgroundTask()::observe;
        mapRequests = createMapRequests();
        display = new InspectorDisplay(this);
        mapPreferences = new InspectorMapPreferences(standaloneMap() ? getSharedPreferences(InspectorMapPreferences.STORAGE, MODE_PRIVATE) : null);
        coldTools = state == null ? standaloneMap() && consumeColdLaunch() : state.getBoolean("coldTools");
        selectedTab = state == null ? (standaloneMap() && !coldTools ? 0 : 1) : state.getInt("selectedTab", 0);
        mapPage = selectedTab == 0;
        expanded = state != null && state.getBoolean("expanded");
        prompted = runtime.hasConsent() || !offerPrivacyOnLaunch()
                || (state != null && state.getBoolean("prompted"));
        bindDisplay();
        backgroundTask.attach(this);
        diagnostics = runtime.observeDiagnostics(() -> {
            if (!mapPage && foreground)
                tools.update();
        });
        privacyChanges = runtime.observeConsent(granted -> {
            if (!granted) {
                prompted = true;
                clearPrivate();
            }
            refresh();
        });
        for (InspectorTools section : sections) section.open(section.page);
        if (tracks != null && tracks.background == backgroundTask && tracks.backgroundPage) {
            tools.open(InspectorTools.Page.SERVICES);
            if (tracks.backgroundDetail != null) tools.restoreBackground(tracks.backgroundDetail);
        }
        ui.select(selectedTab, selectedTab == 0 && !mapPage);
        accessChanges = runtime.observeAccess(stateNow -> refresh());
        if (tracks != null && runtime.hasConsent() && (!mapPage || tracks.viewer == recording)) {
            if (tracks.library!=null && selectedTab==2) tools.restoreLibrary(tracks.library);
            if (tracks.viewer!=null) InspectorRecordingScreen.open(this,tracks.camera,tracks.following,tracks.viewer);
            if (recordingScreen != null) recordingScreen.directReading = tracks.directReading;
            if (tracks.periods != null && recordingScreen != null)
                recordingScreen.restorePeriods(tracks.periods, tracks.session != null);
            if (tracks.session!=null) tracks.session.restore(this);
            tracks.session = null;
        }
    }

    // Configuration changes only. Positions and request snapshots never enter saved-state bundles.
    private boolean transferringBackground;
    private static final class RetainedTracks {
        InspectorBackgroundTask background;
        InspectorHistory history;
        boolean backgroundPage, directReading;
        InspectorBackgroundDetail.Reading periods;
        InspectorBackgroundDetail.Reading backgroundDetail;
        InspectorTrackPlayer.Session session;
        InspectorRecording recording;
        InspectorTrackMap.Camera camera;
        InspectorRecordingLibrary.Reading library;
        InspectorRecording viewer;
        boolean following;
    }

    @Override public Object onRetainNonConfigurationInstance() {
        if (!runtime.hasConsent()) return super.onRetainNonConfigurationInstance();
        RetainedTracks tracks = new RetainedTracks();
        tracks.recording = recording;
        // Keep one observation stream through rotation, including callbacks already in the main queue.
        if (!mapPage && tools.page == InspectorTools.Page.BACKGROUND_DETAIL) {
            tracks.backgroundDetail = tools.backgroundReading();
        }
        if (backgroundTask.active() || backgroundTask.timeline != null || tracks.backgroundDetail != null
                || (recording.running() && recording.capture.backgroundAllowed)) {
            transferringBackground = true;
            tracks.background = backgroundTask;
            tracks.history = history;
            tracks.backgroundPage = tracks.backgroundDetail != null || (!mapPage && tools.page == InspectorTools.Page.SERVICES);
        }
        if (trackPlayer != null && trackPlayer.isShowing())
            tracks.session = new InspectorTrackPlayer.Session(trackPlayer);
        if (tools.library!=null) tracks.library=tools.library.position();
        if (recordingScreen != null && recordingScreen.isShowing()) {
            tracks.periods = recordingScreen.periods == null ? recordingScreen.returnPeriod
                    : new InspectorBackgroundDetail.Reading(recordingScreen.periods);
            tracks.directReading = recordingScreen.directReading;
            tracks.viewer = recordingScreen.recording;
            tracks.following = recordingScreen.following;
            tracks.camera = trackPlayer==null ? recordingScreen.surface.camera() : recordingScreen.surface.summaryCamera();
        }
        return tracks;
    }

    private InspectorGlassOwner glassOwner;
    InspectorNotification notification;
    private void bindDisplay() {
        if (recordingScreen != null) recordingScreen.dismiss();
        if (trackPlayer != null) trackPlayer.dismiss();
        if (notification != null) notification.dismiss();
        InspectorViews previous = ui;
        if (previous != null && map != null)
            previous.mapSlot.removeView(map.view());
        if (glassOwner == null) glassOwner = new InspectorGlassOwner(getWindow());
        if (previous != null) {
            previous.closeSurfaces();
            glassOwner.releaseMapSurfaces();
        }
        ui = new InspectorViews(display.context(), display.accent(), glassOwner);
        notification = new InspectorNotification(ui);
        InspectorRecordingReturn onMap = new InspectorRecordingReturn(ui,recording,
                InspectorRecordingReturn.Place.MAP,ui.recordingPlate,backgroundTask());
        recording.limitReached = () -> {
            if (foreground && recordingScreen == null && runtime.hasConsent())
                notification.show(ui.root, InspectorNotification.Kind.INFO, ui.s(pv_recording_return_full));
        };
        onMap.onStatus = () -> ui.showRecording(runtime.hasConsent() && onMap.shownTask());
        ui.recordingSlot.addView(onMap,new FrameLayout.LayoutParams(-1,-1));
        ui.recordingPlate.setOnClickListener(view -> {
            if (drawing == null && mapPage && recordingScreen == null)
                InspectorTaskChooser.open(this, () -> InspectorRecordingScreen.openFromMap(this,onMap),
                        () -> openMapContext(InspectorTools.Page.SERVICES));
        });
        fmt = new InspectorFormat(ui.context);
        if (sections == null) {
            sections = new InspectorTools[]{
                new InspectorTools(this, InspectorTools.Page.HOME, 1),
                new InspectorTools(this, InspectorTools.Page.HISTORY, 2),
                new InspectorTools(this, InspectorTools.Page.APPLICATION, 3),
                new InspectorTools(this, InspectorTools.Page.HOME, 0)
            };
        } else for (InspectorTools section : sections) section.bind(ui);
        tools = sections[selectedTab == 0 && !mapPage ? 3 : Math.max(0, selectedTab - 1)];
        setContentView(ui.root);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 28)
            getWindow().setNavigationBarDividerColor(android.graphics.Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29)
            getWindow().setNavigationBarContrastEnforced(false);
        boolean dark = ui.dark;
        View decor = getWindow().getDecorView();
        if (dark)
            decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                    & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        else
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        ui.root.setOnApplyWindowInsetsListener((v, insets) -> {
            // Apply visibility before measuring coverage, including when the keyboard restores the dock.
            ui.dockSurface.setVisibility(lendingFromMap ? View.INVISIBLE : Build.VERSION.SDK_INT >= 30
                    && insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE);
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                ui.insets(bars.left, bars.top, bars.right, bars.bottom);
                ui.keyboardInset(insets.getInsets(WindowInsets.Type.ime()).bottom);
            } else
                ui.insets(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            if (lendingFromMap) recordingScreen.insetsChanged();
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : insets.consumeSystemWindowInsets();
        });
        if (Build.VERSION.SDK_INT >= 30)
            getWindow().setDecorFitsSystemWindows(false);
        else
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        for (int index = 0; index < ui.tab.length; index++) {
            final int tab = index;
            ui.tab[index].setOnClickListener(v -> selectTab(tab));
        }
        ui.sheet.bind(expanded, show -> {
            expanded = show;
            render();
        });
        ui.mapActions.search.setOnClickListener(v -> openMapContext(InspectorTools.Page.MAP_SEARCH));
        ui.mapActions.settings.setOnClickListener(v -> openMapContext(InspectorTools.Page.MAP_SETTINGS));
        ui.mapActions.plus.setOnClickListener(v -> zoomBy(1));
        ui.mapActions.minus.setOnClickListener(v -> zoomBy(-1));
        ui.recenter.setOnClickListener(v -> recenter());
        ui.north.setOnClickListener(v -> {
            if (map != null)
                map.resetNorth();
            updateCompass();
        });

        ui.readings.nearby.setOnClickListener(v -> {
            InspectorPlace place = context.point != null ? selectedPlace() : currentPlace();
            if (place == null) return;
            sections[3].places.searchNear(place);
            openMapContext(InspectorTools.Page.MAP_SEARCH);
        });
        ui.readings.route.setOnClickListener(v -> {
            InspectorPlace place = selectedPlace();
            if (place == null) return;
            try { sections[3].maps.routeTo(place); openMapContext(InspectorTools.Page.ROUTES); }
            catch (LocationProblem error) { notification.show(ui.toolbar, InspectorNotification.Kind.ERROR, fmt.problem(error)); }
        });
        ui.readings.radius.setOnClickListener(v -> editRadius(false));
        ui.readings.range.setOnCheckedChangeListener((view, checked) -> {
            if (checked == referenceArea) return;
            if (referenceRadiusMeters == null) {
                editRadius(true);
            } else {
                changeRange(referenceRadiusMeters, checked);
            }
        });
        ui.readings.star.setOnClickListener(v -> starDisplayedPoint());
        ui.readings.copy.setOnClickListener(v -> {
            GeoPoint point = context.point != null ? context.point : fix != null ? fix.coordinate : null;
            if (point != null)
                copyCoordinates(point);
        });
        ui.readings.addressRow.setOnClickListener(v -> {
            InspectorAddress address = context.point == null ? deviceAddress : pickedAddress;
            if (address.failed()) {
                address.clear();
                render();
            } else {
                GeoPoint point = context.point != null ? context.point : fix == null ? null : fix.coordinate;
                if (point != null) sections[3].openNearby(point, address.result);
            }
        });
        ui.readings.addressLink.setOnClickListener(v -> ui.readings.addressRow.performClick());
        ui.mapSlot.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> applyWorkspaceFocus());
        ui.card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            positionMapControls();
            ui.card.post(this::applyWorkspaceFocus);
        });
        ui.primary.setOnClickListener(v -> primary());
        ui.retry.setOnClickListener(v -> primary());
        ui.geometryTest.setOnClickListener(v -> {
            if (context.shape == null) return;
            sections[3].samples.selectRegion(context.shape);
            openMapContext(InspectorTools.Page.REGION_GEOMETRY);
        });
        ui.geometryEdit.setOnClickListener(v -> {if(context.drawing!=null)context.drawing.begin(context.objectID);});
        ui.geometryRemove.setOnClickListener(v -> {if(context.drawing!=null)context.drawing.remove(context.objectID);});
        ui.drawingCrosshair.setImageBitmap(geometryRenderer.crosshair());ui.drawingCrosshair.setImageTintList(null);ui.drawingCrosshair.clearColorFilter();
        ui.drawingSave.setOnClickListener(v -> { if (drawing != null && map != null) drawing.save(map); });
        ui.drawingCancel.setOnClickListener(v -> { if (drawing != null) drawing.cancel(map); });
        ui.drawingRename.setOnClickListener(v -> { if (drawing != null) drawing.renameDraft(); });
        ui.drawingVertices.setOnClickListener(v -> { if (drawing != null) drawing.editVertices(); });
        ui.drawingAdd.setOnClickListener(v -> { if (drawing != null && map != null) drawing.add(map, map.coordinateAt(ui.focusAnchor())); });
        ui.drawingUndo.setOnClickListener(v -> { if (drawing != null && map != null) drawing.undo(map); });
        if (map != null) {
            ui.mapSlot.addView(map.view());
            applyMapAppearance();
        }
    }
    private void applyMapAppearance() {
        map.setDarkAppearance(ui.dark);
        java.util.Locale language = ui.context.getResources().getConfiguration().getLocales().get(0);
        map.setLabelLanguage(language.getLanguage().equals("zh") ? PuntiviaMap.LabelLanguage.CHINESE
                                                                 : PuntiviaMap.LabelLanguage.ENGLISH);
    }
    void refreshDisplay() {
        for (InspectorTools section : sections) section.rememberScroll();
        bindDisplay();
        for (InspectorTools section : sections) {
            section.open(section.page);
            if (mapPage || section != tools) section.maps.pause();
        }
        ui.select(selectedTab, selectedTab == 0 && !mapPage);
        render();
    }

    @Override
    protected void onStart() {
        super.onStart();
        backgroundTask.visibility(false);
        recording.visibility(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (recordingScreen != null) recordingScreen.foreground(true);
        if (trackPlayer != null) trackPlayer.foreground(true);
        getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(markerLayout);
        glassOwner.foreground(true);
        if (!mapPage && tools != null) tools.maps.resume();
        foreground = true;
        refresh();
    }
    @Override
    protected void onPause() {
        if (recordingScreen != null) recordingScreen.foreground(false);
        if (trackPlayer != null) trackPlayer.foreground(false);
        getWindow().getDecorView().getViewTreeObserver().removeOnPreDrawListener(markerLayout);
        glassOwner.foreground(false);
        if (notification != null) notification.dismiss();
        if (backgroundTask != null)
            backgroundTask.save(true);
        foreground = false;
        for (InspectorTools section : sections) {
            section.maps.pause(); section.stopSearch(); section.stopOwned();
        }
        stopMapWatch();
        pauseMap();
        main.removeCallbacks(tick);
        super.onPause();
    }
    private boolean mapVisible, previouslyReady;
    private void copyCoordinates(GeoPoint point) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText(ui.s(pv_coordinates), InspectorCoordinateText.format(point)));
        notification.show(ui.toolbar, InspectorNotification.Kind.SUCCESS, ui.s(pv_copied));
    }

    private void pauseMap() {
        ui.indexDevice(null, false, 0);
        ui.indexSelection(null);
        signalOnPlacement = false;
        deviceAddress.pause();
        pickedAddress.pause();
        if (mapVisible && map != null) {
            if (map.isReady()) map.setDeviceMarkerView(null);
            map.onPause();
        }
        mapVisible = false;
    }
    @Override
    protected void onStop() {
        if (!isChangingConfigurations()) {
            backgroundTask.visibility(true);
            recording.visibility(true);
        }
        super.onStop();
    }
    @Override
    protected void onDestroy() {
        recording.limitReached = null;
        recording.libraryReaders.clear();
        if (!isChangingConfigurations()) recording.clear();
        if (recordingScreen != null) recordingScreen.dismiss();
        if (trackPlayer != null) trackPlayer.dismiss();
        releasePageBack();
        ui.closeSurfaces();
        glassOwner.close();
        if (notification != null) notification.dismiss();
        if (fenceTask != null) fenceTask.close();
        if (transferringBackground) {
            backgroundTask.detach();
            history.changed = () -> {};
        } else {
            backgroundTask.stop("background_host_ended", null);
            history.close();
        }
        if (offlineMaps != null)
            offlineMaps.close();
        for (InspectorTools section : sections) {
            section.maps.close(); section.services.clear();
        }
        accessChanges.close();
        diagnostics.close();
        privacyChanges.close();
        closeMap();
        if (starMap != null) starMap.close();
        if (starStore != null) starStore.close();
        super.onDestroy();
    }
    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("firstFixTimeoutMs", requestPolicy.firstFixTimeoutMs);
        if (requestPolicy.staleAfterMs != null) out.putLong("staleAfterMs", requestPolicy.staleAfterMs);
        out.putInt("selectedTab", selectedTab);
        out.putBoolean("coldTools", coldTools);
        out.putBoolean("expanded", expanded);
        out.putBoolean("prompted", prompted);
    }
    private boolean hasPageBack() {
        return lendingFromMap || (!mapPage && (!tools.atRoot() || standaloneMap()));
    }

    /** Leave the system's back-to-home or back-to-host gesture intact at the root. */
    void syncPageBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (!hasPageBack()) {
            releasePageBack();
        } else if (unregisterPageBack == null) {
            android.window.OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback = this::onBackPressed;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            unregisterPageBack = () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    private void releasePageBack() {
        if (unregisterPageBack == null) return;
        unregisterPageBack.run();
        unregisterPageBack = null;
    }

    @Override
    public void onBackPressed() {
        if (lendingFromMap) recordingScreen.onBackPressed();
        else if (hasPageBack()) tools.back();
        else super.onBackPressed();
    }
    void projectMap() { selectTab(0); }
    void showPage(boolean toMap) { selectTab(toMap ? 0 : 1); }
    private void selectTab(int index) {
        if (selectedTab == index && (index != 0 || mapPage)) return;
        View focused = getCurrentFocus();
        if (focused != null) {
            focused.clearFocus();
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
        if (mapPage) {
            stopMapWatch(); pauseMap(); main.removeCallbacks(tick);
        } else {
            tools.maps.pause(); tools.stopSearch(); tools.stopOwned();
        }
        selectedTab = index;
        mapPage = index == 0;
        if (!mapPage) tools = sections[index - 1];
        if (index == 2)
            history.all.reload();
        ui.select(index);
        syncPageBack();
        if (mapPage) ui.mapSlot.post(this::applyWorkspaceFocus);
        if (!mapPage) tools.maps.resume();
        refresh();
    }
    private final InspectorKeyboardDismissal keyboardDismissal = new InspectorKeyboardDismissal();
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        keyboardDismissal.before(event, getCurrentFocus());
        boolean handled = super.dispatchTouchEvent(event);
        keyboardDismissal.after(event);
        return handled;
    }
    protected final void refreshAuthorization() {
        refresh();
    }

    void refresh() {
        if (!foreground)
            return;
        boolean authorized = runtime.hasForegroundPermission();
        if (!authorized || !runtime.servicesEnabled()) {
            recording.accessLost(authorized);
            if (backgroundTask != null)
                backgroundTask.stop(authorized ? "background_services_ended" : "background_access_ended", null);
            for (InspectorTools section : sections) section.services.clear();
            deviceAddress.clear();
            stopMapWatch();
            for (InspectorTools section : sections) section.stopOwned();
            if (map != null)
                map.clearLocation();
        }
        boolean permitted = ready();
        if (permitted && !previouslyReady)
            locationError = null;
        previouslyReady = permitted;
        if (mapPage && recordingScreen != null) return;
        if (mapPage) {
            if (!runtime.hasConsent() && standaloneMap() && !prompted) {
                prompted = true;
                askPrivacy();
            }
            if (runtime.hasConsent()) {
                ensureMap();
                if (standaloneMap() && runtime.hasAccessKey() && !runtime.hasForegroundPermission()
                        && !requestedAuthorization())
                    requestHostAuthorization();
                if ((standaloneMap() || explicitWatch) && ready()) mapRequests.resume();
            }
            render();
        } else
            tools.update();
        main.removeCallbacks(tick);
        if (mapPage)
            main.postDelayed(tick, 1000);
    }
    boolean ready() {
        return runtime.hasConsent() && runtime.hasAccessKey() && runtime.hasForegroundPermission()
                && runtime.servicesEnabled();
    }
    boolean precise() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }
    void askPrivacy() {
        prompted = true;
        requestedPrivacy = true;
        requestPrivacy(allow -> {
            requestedPrivacy = false;
            changeConsent(allow);
            refresh();
        });
    }
    private boolean requestedPrivacy;
    void accessAction() {
        if (runtime.hasConsent() && !runtime.hasAccessKey()) {
            if (mapPage) {
                selectTab(3);
                tools.open(InspectorTools.Page.COMPONENTS);
            }
            return;
        }
        if (!providesAccessControls())
            return;
        if (!runtime.hasConsent()) {
            if (!requestedPrivacy)
                askPrivacy();
        } else if (!runtime.servicesEnabled())
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        else if (!runtime.hasForegroundPermission()) {
            if (standaloneMap() && requestedAuthorization()
                    && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION))
                settings();
            else
                requestHostAuthorization();
        }
    }
    void settings() {
        startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
    void clearPrivate() {
        recording.clear();
        if (backgroundTask != null)
            backgroundTask.stop("background_consent_ended", null);
        if (offlineMaps != null)
            offlineMaps.close();
        if (fenceTask != null) fenceTask.stop("consentWithdrawn");
        temporaryDisplay = InspectorObjectDisplay.DEFAULT;
        hiddenLayers.clear();
        mapPreferences.clear();
        // The runtime closes the old map synchronously when consent is withdrawn.
        closeMap();
        stopMapWatch();
        for (InspectorTools section : sections) section.clear();
        fix = null;
        mapRequests.clearSamples();
        context = InspectorMapContext.device();
        locationError = null;
        mapError = null;
        failedMap = false;
    }
    private void closeMap() {
        deferredMapReady = false;
        reviewMap = null;
        if (starMap != null) starMap.disconnect();
        for (InspectorMapLab workspace : new java.util.ArrayList<>(mapWorkspaces)) workspace.surfaceClosed();
        drawing = null; workspaceFocus = null; workspaceFocusScheduled = false;
        pauseMap();
        if (map != null)
            map.close();
        map = null; renderedSelection=null; geometryAccent=null; geometryRenderer.close();
        footerHeight = -1;
        mapRequests.resetCamera();
        pendingFocus = null;
    }
    PuntiviaMap toolSurface(InspectorMapLab workspace) {
        if (!runtime.hasConsent()) throw new LocationProblem("privacyRequired", "map", "Location privacy consent is required");
        ensureMap(false);
        if (map == null && mapError != null) throw mapError;
        if (map == null) throw new LocationProblem("mapUnavailable", "map", "Main map is unavailable");
        mapWorkspaces.add(workspace); return map;
    }
    void releaseWorkspace(InspectorMapLab workspace) { mapWorkspaces.remove(workspace); }
    void openMapTool(InspectorTools.Page page) { sections[0].open(page); selectTab(1); }
    /** Context actions have their own map-tab path and never alter another tab's reading position. */
    void openMapContext(InspectorTools.Page page) {
        stopMapWatch(); pauseMap(); main.removeCallbacks(tick);
        selectedTab = 0;
        mapPage = false;
        tools = sections[3];
        tools.home();
        tools.open(page);
        ui.select(0, true);
        refresh();
    }
    void beginDrawing(InspectorDrawing editor) {
        if (drawing != editor && drawing != null) drawing.hideDraft(map);
        drawing = editor; workspaceFocus = null; mapRequests.cancelFocus(); pendingFocus = null;
        context = InspectorMapContext.device(); if (map != null) map.clearPoint(); updateArea();
        if(map!=null)editor.showDraft(map);
        projectMap(); refreshDrawing(); if (map != null) map.view().requestFocus();
    }
    void endDrawing(InspectorDrawing editor) { if (drawing == editor) { drawing = null; refreshDrawing(); } }
    void refreshDrawing() {
        if (ui != null) {
            ui.renderDrawing(drawing != null && runtime.hasConsent() ? drawing : null);
            boolean available = map != null && map.isReady() && map.centerPoint() != null && (drawing == null || drawing.canEdit());
            ui.drawingAdd.setEnabled(available);
        }
    }
    void stageWorkspace(GeoPoint point, float zoom) {
        mapRequests.cancelFocus(); pendingFocus = null;
        workspaceFocus = () -> map.moveCamera(point, zoom, ui.focusAnchor(), false); ui.mapPage.post(this::applyWorkspaceFocus);
    }
    GeoPoint drawingCoordinate() { return map!=null&&map.isReady()?map.coordinateAt(ui.focusAnchor()):null; }
    void showDrawing(InspectorDrawing source,String id,InspectorDrawing.Shape shape,boolean focus) {
        context=InspectorMapContext.drawing(source,id,shape);pickedAddress.clear();if(map!=null)map.clearPoint();updateArea();
        showWorkspace(() -> {
            render();
            if(focus){if(context.point!=null){pendingFocus=new CameraFocus(context.point,null);scheduleFocus();}else fitGeometry(shape.bounds());}
        });
    }
    void refreshDrawingSelection() {
        if(context.drawing!=null){InspectorDrawing.Shape shape=context.drawing.object(context.objectID);context=shape==null?InspectorMapContext.device():InspectorMapContext.drawing(context.drawing,context.objectID,shape);}
        else if(context.star!=null)for(InspectorMapLab workspace:mapWorkspaces){String key="star."+context.star.id;InspectorDrawing.Shape shape=workspace.drawings.object(key);if(shape!=null){context=InspectorMapContext.drawing(workspace.drawings,key,shape);break;}}
        updateArea();
        for(InspectorMapLab workspace:mapWorkspaces)workspace.drawings.renderAll(map);
        render();
    }
    void replaceDrawingSelection(InspectorDrawing source,String id,InspectorDrawing.Shape shape){
        context=InspectorMapContext.drawing(source,id,shape);source.select(id);refreshDrawingSelection();
    }
    private void fitGeometry(java.util.List<GeoPoint> points) {
        int[] slot=new int[2], card=new int[2], toolbar=new int[2];
        ui.mapSlot.getLocationOnScreen(slot); (drawing==null?ui.card:ui.drawingPanel).getLocationOnScreen(card); ui.toolbar.getLocationOnScreen(toolbar);
        int top=toolbar[1]-slot[1]+ui.toolbar.getHeight()+ui.dp(32);
        int bottom=ui.mapSlot.getHeight()-(card[1]-slot[1])+ui.dp(24);
        map.fit(points,new android.graphics.Rect(ui.dp(32),Math.max(0,top),ui.dp(32),Math.max(0,bottom)));
    }
    void focusGeometry(java.util.List<GeoPoint> points) {
        if(points.isEmpty())return;
        if(points.size()==1){stageWorkspace(points.get(0),map.zoomLevel());return;}
        workspaceFocus=()->fitGeometry(points);ui.mapPage.post(this::applyWorkspaceFocus);
    }
    void showWorkspace(Runnable focus) {
        if (drawing != null) drawing.hideDraft(map);
        drawing = null; refreshDrawing(); mapRequests.cancelFocus(); pendingFocus = null;
        workspaceFocus = focus; projectMap(); ui.mapPage.post(this::applyWorkspaceFocus);
    }
    GeoPoint selectedCoordinate() { return runtime.hasConsent() ? context.point : null; }
    void showWorkspacePoint(GeoPoint point, String name, String identifier, String address) {
        InspectorMapContext next = InspectorMapContext.point(point, name, identifier, address == null || address.isEmpty() ? null : address, null);
        showWorkspace(() -> select(next));
    }
    void showHistory(InspectorHistoryDatabase.Record record) {
        InspectorMapContext next = InspectorMapContext.history(record, runtime);
        showWorkspace(() -> select(next));
    }
    void endRouteContext() {
        if (context.kind == InspectorMapContext.Kind.ROUTE) { context = InspectorMapContext.device(); workspaceFocus = null; render(); }
    }
    private void removeRoute() {
        for (InspectorMapLab workspace : new java.util.ArrayList<>(mapWorkspaces)) workspace.removeRoute();
    }
    void fitWorkspace(java.util.List<GeoPoint> points, String title, String summary) {
        fitWorkspace(points, title, summary, null);
    }
    void fitWorkspace(java.util.List<GeoPoint> points, String title, String summary, InspectorRoutePlan plan) {
        ui.sheet.collapse();
        context = InspectorMapContext.route(title, summary, plan); pickedAddress.clear();
        if (map != null) map.clearPoint(); updateArea();
        showWorkspace(() -> {
            int[] slot=new int[2], card=new int[2], toolbar=new int[2];
            ui.mapSlot.getLocationOnScreen(slot); ui.card.getLocationOnScreen(card); ui.toolbar.getLocationOnScreen(toolbar);
            int top=toolbar[1]-slot[1]+ui.toolbar.getHeight()+ui.dp(32);
            int bottom=ui.mapSlot.getHeight()-(card[1]-slot[1])+ui.dp(24);
            map.fit(points,new android.graphics.Rect(ui.dp(32),Math.max(0,top),ui.dp(32),Math.max(0,bottom)));
        });
    }
    private void applyWorkspaceFocus() {
        if (reviewMap != null || workspaceFocus == null || workspaceFocusScheduled || map == null || !map.isReady() || !mapPage) return;
        workspaceFocusScheduled = true;
        ui.mapPage.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                ui.mapPage.getViewTreeObserver().removeOnPreDrawListener(this); workspaceFocusScheduled = false;
                if(reviewMap!=null||workspaceFocus==null||map==null||!map.isReady()||!mapPage)return true;
                Runnable focus=workspaceFocus;workspaceFocus=null;
                try { focus.run(); } catch(LocationProblem error) {mapError=error;render();}
                return true;
            }
        });
        ui.mapPage.invalidate();
    }
    // The tab remains selected while its renderer is on loan. Only the live capture
    // can request this handoff. Stop the map's watch, never the capture's watch.
    private boolean lendingFromMap;
    boolean recordsOnMap(InspectorRecording model) {
        return mapPage && model == recording && drawing == null;
    }

    void enterRecording(InspectorRecordingScreen screen) {
        if (!screen.onMap()) return;
        lendingFromMap = true;
        main.removeCallbacks(tick);
        mapRequests.cancelFocus();
        stopMapWatch();
        pauseMap();
    }

    void leaveRecording(InspectorRecordingScreen screen) {
        if (recordingScreen != screen) return;
        recordingScreen = null;
        if (!lendingFromMap) return;
        lendingFromMap = false;
        if (foreground && mapPage && !isFinishing() && !isDestroyed() && runtime.hasConsent()) {
            refresh();
            applyWorkspaceFocus();
        }
    }

    PuntiviaMap beginTrackReview(InspectorTrackMap review) {
        if (reviewMap != null || mapVisible || (mapPage && !lendingFromMap) || !runtime.hasConsent())
            throw new LocationProblem("mapUnavailable","map","The main map is unavailable");
        ensureMap(false);
        if (map == null) throw mapError != null ? mapError
                : new LocationProblem("mapUnavailable","map","The main map is unavailable");
        reviewMap = review;
        if (starMap != null) starMap.disconnect();
        for (InspectorMapLab workspace : mapWorkspaces) workspace.reviewing(true);
        if (!lendingFromMap) ui.mapSlot.removeView(map.view());
        return map;
    }
    void reviewRestoreFailed(LocationProblem problem) {
        mapError = problem;
        notification.show(ui.root,InspectorNotification.Kind.ERROR,fmt.problem(problem));
    }
    void endTrackReview(InspectorTrackMap review, PuntiviaMap borrowed) {
        if (reviewMap != review) return;
        reviewMap = null;
        if (map != borrowed || !runtime.hasConsent() || isFinishing() || isDestroyed()) return;
        if (!lendingFromMap) ui.mapSlot.addView(map.view(),0,new FrameLayout.LayoutParams(-1,-1));
        footerHeight = -1;
        positionMapControls();
        if (ready() && fix != null) map.setLocationFix(fix,false);
        for (InspectorMapLab workspace : mapWorkspaces) workspace.reviewing(false);
        if (deferredMapReady) mainMapReady();
    }
    private void mainMapReady() {
        deferredMapReady = false;
        scheduleFocus();
        updateCompass();
        for (InspectorMapLab workspace : new java.util.ArrayList<>(mapWorkspaces)) workspace.onReady();
        refreshDrawing();
        applyWorkspaceFocus();
        if (starMap == null) starMap = new InspectorStarMap(this,sections[0].maps);
        if (mapVisible) starMap.connect(map);
        updateArea();
    }

    private void ensureMap() { ensureMap(true); }
    private void ensureMap(boolean appear) {
        if (map == null && !failedMap) {
            try {
                map = new PuntiviaMap(this, runtime, new PuntiviaMap.Listener() {
                    public void onTap(GeoPoint p) {
                        if (reviewMap != null) return;
                        if (drawing != null) {drawing.cursorMoved();stageWorkspace(p,map.zoomLevel());} else select(p);
                    }
                    public void onPlace(PuntiviaMap.BasemapPlace place) {
                        if (reviewMap != null) return;
                        if (drawing != null) {drawing.cursorMoved();stageWorkspace(place.coordinate,map.zoomLevel());} else select(place.coordinate, place);
                    }
                    public void onError(LocationProblem problem) {
                        if (reviewMap != null) { reviewMap.onError(problem); return; }
                        mapError = problem;
                        render();
                    }
                    public void onReady() {
                        if (reviewMap != null) { deferredMapReady = true; reviewMap.onReady(); }
                        else mainMapReady();
                    }
                    public void onObject(String id) {
                        if (reviewMap != null) return;
                        if (drawing != null) { drawing.onObject(id); return; }
                        for (InspectorMapLab workspace : new java.util.ArrayList<>(mapWorkspaces)) {
                            if (workspace.drawings.onObject(id)) return;
                        }
                    }
                    public void onLongPress(GeoPoint p) {
                        if (reviewMap != null) return;
                        if (drawing != null) {drawing.cursorMoved();stageWorkspace(p,map.zoomLevel());} else select(p);
                    }
                    public void onCameraGesture() {
                        if (reviewMap != null) { reviewMap.onCameraGesture(); return; }
                        cancelCameraFocus();
                        if(drawing!=null)drawing.cursorMoved();
                    }
                }, mapPreferences.startupCenter(runtime), mapPreferences.zoom(),
                        glassOwner.usesMapTexture() ? PuntiviaMap.SurfaceKind.TEXTURE : PuntiviaMap.SurfaceKind.STANDARD);
                // Publish the spoken viewport only after the camera settles.
                map.events.setListener(new MapEvents.Listener() {
                    @Override public void onCamera(MapEvents.Phase phase, MapStatus status, Integer reason) {
                        if (phase == MapEvents.Phase.START) return;
                        if (reviewMap != null) { reviewMap.onCameraChanged(phase==MapEvents.Phase.FINISH); return; }
                        if (drawing != null && drawing.inserting()) ui.insertionGuide.postInvalidateOnAnimation();
                        updateCompass(status, phase == MapEvents.Phase.FINISH);
                        if (!mapWorkspaces.isEmpty())
                            for (InspectorMapLab workspace : new java.util.ArrayList<>(mapWorkspaces)) workspace.onCameraChanged();
                        if (starMap != null) starMap.update();
                    }
                });
                map.setZoomControlsVisible(false);
                positionMapControls();
                mapPreferences.apply(map);
                applyMapAppearance();
                ui.mapSlot.addView(map.view());
            } catch (LocationProblem e) {
                failedMap = true;
                mapError = e;
            }
        }
        if (appear && map != null && !mapVisible) {
            mapVisible = true;
            map.onResume();
            // A paused renderer can still project the review viewport after its camera was restored.
            if (starMap != null && map.isReady()) starMap.connect(map);
        }

    }
    final java.util.EnumSet<InspectorDrawing.Layer> hiddenLayers = java.util.EnumSet.noneOf(InspectorDrawing.Layer.class);
    boolean layerVisible(InspectorDrawing.Layer layer) {
        return !hiddenLayers.contains(InspectorDrawing.Layer.ALL) && !hiddenLayers.contains(layer);
    }
    void setLayerVisible(InspectorDrawing.Layer layer, boolean visible) {
        if (visible) hiddenLayers.remove(layer); else hiddenLayers.add(layer);
        if (context.shape != null && !layerVisible(InspectorDrawing.layer(context.shape.type, context.shape.star != null)))
            context = InspectorMapContext.device();
        updateArea();
        refreshDrawingSelection();
    }
    void displayChanged(String key, boolean hidden) {
        if (hidden && key.equals(context.objectID)) context = InspectorMapContext.device();
        refreshDrawingSelection();
    }
    private InspectorObjectDisplay temporaryDisplay = InspectorObjectDisplay.DEFAULT;
    private InspectorObjectDisplay pointDisplay() {
        if (context.shape != null) return context.shape.display;
        if (context.star != null) return context.star.display;
        return context.kind == InspectorMapContext.Kind.POINT ? temporaryDisplay : InspectorObjectDisplay.DEFAULT;
    }
    private void syncRange() {
        InspectorObjectDisplay value = pointDisplay();
        referenceArea = value.rangeEnabled;
        referenceRadiusMeters = value.rangeMeters;
    }
    private boolean referenceArea;
    private Integer referenceRadiusMeters;
    String radiusLabel() { return referenceRadiusMeters == null ? "—" : referenceRadiusMeters + " m"; }
    private boolean pendingArea;
    private void editRadius(boolean enabling) {
        InspectorInputField field = InspectorInputField.named(ui, pv_target_range).embedded().withoutLabel();
        EditText input = field.edit; input.setTag("puntivia.radiusInput");
        if (referenceRadiusMeters != null) input.setText(String.valueOf(referenceRadiusMeters));
        input.selectAll();
        InspectorDialog dialog = new InspectorDialog(ui);
        dialog.setTitle(pv_target_range); dialog.setMessage(ui.s(pv_input_positive_integer)); dialog.setView(field);
        dialog.setButton(-2, ui.s(pv_cancel), false, null);
        dialog.setButton(-1, ui.s(pv_radius_confirm), false, null);
        dialog.getButton(-1).setEnabled(referenceRadiusMeters != null);
        if (enabling) {
            pendingArea = true;
            dialog.setOnDismissListener(ignored -> {
                pendingArea = false;
                if (!isFinishing() && !isDestroyed() && ui.readings.range.isEnabled() && ui.readings.range.isChecked() != referenceArea)
                    ui.readings.range.setChecked(referenceArea);
            });
        }
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable text) {
                InspectorReferenceRadius result = InspectorReferenceRadius.parse(text.toString());
                dialog.setMessage(ui.s(result.message));
                dialog.getButton(-1).setEnabled(result.meters != null);
            }
        });
        dialog.setOnShowListener(ignored -> dialog.getButton(-1).setOnClickListener(view -> {
            Integer meters = InspectorReferenceRadius.parse(input.getText().toString()).meters;
            if (meters == null) return;
            changeRange(meters, enabling || referenceArea);
            dialog.dismiss();
            render();
        }));
        dialog.show();
        input.requestFocus();
    }
    private void changeRange(int meters, boolean enabled) {
        if (enabled && !layerVisible(InspectorDrawing.Layer.RANGES))
            notification.show(ui.root, InspectorNotification.Kind.INFO, ui.s(pv_layer_range_off));
        InspectorObjectDisplay current = pointDisplay();
        InspectorObjectDisplay display = new InspectorObjectDisplay(current.hidden, meters, enabled);
        if (context.shape != null && context.shape.type == 0) {
            if (!java.util.Objects.equals(current.rangeMeters, meters) && fences().protects(context.shape.regionId)) {
                notification.show(ui.root, InspectorNotification.Kind.ERROR, ui.s(pv_fence_locked));
                render();
                return;
            }
            context.drawing.updateDisplay(context.objectID, context.star, display, false, saved -> {});
        } else if (context.kind == InspectorMapContext.Kind.POINT && context.star == null) {
            temporaryDisplay = display;
            updateArea();
        }
        render();
    }
    private void updateArea() {
        syncRange();
        if (map == null) return;
        if (context.kind == InspectorMapContext.Kind.POINT && context.star == null && referenceArea
                && layerVisible(InspectorDrawing.Layer.RANGES))
            geometryRenderer.range(map, InspectorGeometryRenderer.SELECTION, context.point, referenceRadiusMeters, true);
        else map.objects.remove(InspectorGeometryRenderer.SELECTION + ".range");
    }
    private void select(GeoPoint point) { select(point, null); }
    private void select(GeoPoint point, PuntiviaMap.BasemapPlace place) {
        select(InspectorMapContext.point(point, place == null ? null : place.name, place == null ? null : place.id, null, place));
    }
    private void select(InspectorMapContext next) {
        GeoPoint point = next.point;
        if (map == null)
            return;
        mapRequests.cancelFocus();
        try {
            map.clearPoint();
            pickedAddress.clear();
            temporaryDisplay = InspectorObjectDisplay.DEFAULT;
            context = next;
            updateArea();
            pendingFocus = new CameraFocus(point, null);
            scheduleFocus();
            ui.floating.scrollTo(0, 0);
        } catch (LocationProblem e) {
            mapError = e;
        }
        render();
    }
    void stopMapWatch() {
        pendingFocus = null;
        mapRequests.stop();
    }
    private void stopMapHeading() {
        if (headingWatch != null) headingWatch.close();
        headingWatch = null; bearing = null;
        markPositionPrevious();
    }
    // Keep the last dot and north reference, without suggesting a live reading.
    private void markPositionPrevious() {
        fresh = false;
        signalOnPlacement = false;
        ui.reticle.clearReading();
        if (map != null && runtime.hasConsent()) map.setDeviceHeading(null);
    }
    private InspectorMapRequests createMapRequests() {
        return new InspectorMapRequests(runtime, requestPolicy, new InspectorMapRequests.Listener() {
            public void onFix(LocationFix sample) {
                expireCenter();
                signalOnPlacement = !usableFix() || mapRequests.waitingForCenter();
                fix = sample; fresh = true; locationError = null;
                try { displayFix(sample); } catch (LocationProblem problem) { mapError = problem; }
                render();
            }
            public void onError(LocationProblem problem) { locationError = problem; }
            public void onStale() {
                markPositionPrevious();
                render();
            }
            public void onState() {
                if (!mapRequests.running()) stopMapHeading();
                else if (headingWatch == null && ready()) {
                    headingWatch = runtime.observeDeviceHeading(value -> {
                        bearing = value;
                        showHeading(currentSample() ? value : null);
                    });
                }
                render();
            }
        });
    }
    private void displayFix(LocationFix sample) {
        if (map == null)
            return;
        boolean current = requestPolicy.acceptsAge(sampleAge(sample));
        bindDeviceSymbol();
        map.setLocationFix(sample, false);
        showHeading(current ? bearing : null);
        if (mapRequests.takeFocus(current)) focusDevice(sample);
    }

    private void focusDevice(LocationFix sample) {
        pendingFocus = new CameraFocus(sample.coordinate, mapPreferences.zoom());
        scheduleFocus();
    }

    private void cancelCameraFocus() {
        boolean waiting = mapRequests.waitingForCenter();
        mapRequests.cancelFocus();
        pendingFocus = null;
        signalOnPlacement = false;
        if (waiting) render();
    }

    private void expireCenter() {
        if (mapRequests.expireCenter(android.os.SystemClock.elapsedRealtime()))
            notification.show(ui.toolbar, InspectorNotification.Kind.INFO, ui.s(pv_recenter_timeout));
    }

    private void scheduleFocus() {
        if (pendingFocus == null || map == null || !map.isReady() || focusScheduled)
            return;
        focusScheduled = true;
        ui.mapPage.getViewTreeObserver().addOnPreDrawListener(
                new android.view.ViewTreeObserver.OnPreDrawListener() {
                    public boolean onPreDraw() {
                        ui.mapPage.getViewTreeObserver().removeOnPreDrawListener(this);
                        focusScheduled = false;
                        CameraFocus target = pendingFocus;
                        if (map == null || target == null || !mapPage || !foreground || reviewMap != null)
                            return true;
                        pendingFocus = null;
                        try {
                            map.moveCamera(target.point, target.zoom,
                                    ui.focusAnchor(), false);
                        } catch (LocationProblem e) {
                            mapError = e;
                        }

                        updateCompass();
                        return true;
                    }
                });
        ui.mapPage.invalidate();
    }

    private boolean usableFix() {
        return ready() && currentSample();
    }
    private boolean currentSample() {
        return fresh && fix != null && requestPolicy.acceptsAge(sampleAge(fix));
    }

    private void recenter() {
        if (context.kind != InspectorMapContext.Kind.DEVICE) {
            if (map != null)
                map.clearPoint();
            context = InspectorMapContext.device();
            updateArea();
            pickedAddress.clear();
            pendingFocus = null;
            mapRequests.cancelFocus();
            if (!usableFix()) {
                render();
                return;
            }
        }
        explicitWatch = true;
        locationError = null;
        if (!ready()) {
            accessAction();
            return;
        }
        if (map == null) ensureMap();
        if (map == null) { render(); return; }
        if (mapRequests.recenter(currentSample(), android.os.SystemClock.elapsedRealtime(), requestPolicy.firstFixTimeoutMs)) {
            signalOnPlacement = true;
            focusDevice(fix);
        }
        render();
    }
    private void primary() {
        if (context.kind == InspectorMapContext.Kind.ROUTE) { removeRoute(); return; }
        if (runtime.hasConsent() && !runtime.hasAccessKey()) {
            accessAction();
            return;
        }
        if (!runtime.hasConsent() || !runtime.hasForegroundPermission() || !runtime.servicesEnabled()) {
            accessAction();
            return;
        }
        failedMap = false;
        if (mapError != null)
            closeMap();
        mapError = null;
        recenter();
    }
    private long sampleAge(LocationFix value) {
        long timestamp = value.sampledAtMs == null ? value.receivedAtMs : value.sampledAtMs;
        return Math.max(0L, (System.currentTimeMillis() - timestamp) / 1000);
    }

    /** Keep the geographic point between the toolbar and the sheet fixed while changing scale. */
    private void zoomBy(int step) {
        if (map == null || !map.isReady() || drawing != null) return;
        try {
            android.graphics.Point anchor = ui.focusAnchor();
            GeoPoint point = map.coordinateAt(anchor);
            if (point == null) {
                notification.show(ui.toolbar, InspectorNotification.Kind.ERROR, ui.s(pv_map_anchor_unavailable));
                return;
            }
            float zoom = Math.max(4, Math.min(22, map.zoomLevel() + step));
            map.moveCamera(point, zoom, anchor, false);
            cancelCameraFocus();
        } catch (LocationProblem error) {
            notification.show(ui.toolbar, InspectorNotification.Kind.ERROR, fmt.problem(error));
        }
    }

    // Keep the map's native z-order below selected pins and editing handles.
    private void bindDeviceSymbol() {
        boolean onDevice = mapVisible && drawing == null && context.kind == InspectorMapContext.Kind.DEVICE;
        map.setDeviceMarkerView(onDevice ? ui.deviceSymbol : null);
    }
    private void showHeading(Double degrees) {
        if (ui.reticle.getVisibility() == View.VISIBLE) ui.reticle.setHeading(degrees);
        else if (map != null && runtime.hasConsent()) map.setDeviceHeading(degrees);
    }

    private void updateCompass() {
        updateCompass(map != null && map.isReady() ? map.cameraStatus() : null, true);
    }

    private void updateCompass(MapStatus camera, boolean settled) {
        if (ui == null) return;
        float angle = camera == null ? 0 : -camera.rotate;
        if (settled) {
            GeoPoint center = camera == null || map == null ? null : map.centerPoint();
            ui.mapSlot.setContentDescription(center == null ? ui.s(pv_map)
                    : fmt.row(pv_map, fmt.point(center)) + " · " + ui.s(pv_camera_zoom) + " · " + camera.zoom);
        }
        dialNorth = angle;
        levelCamera = camera != null && camera.overlook == 0;
        // TextureView already schedules a draw for each map buffer. Forcing the
        // entire page to redraw here can starve the map renderer during gestures.
        if (mapVisible && mapPage && (settled || !(map.view() instanceof TextureMapView))) {
            ui.mapPage.invalidate();
        }
        if (Float.isFinite(angle)) {
            if (ui.needle.getRotation() != angle) ui.needle.setRotation(angle);
            if (settled) ui.north.setContentDescription(ui.s(pv_north_reset) + " · " + Math.round(angle) + "°");
        }
        ui.north.setVisibility(map == null || drawing != null || !Float.isFinite(angle) ? View.GONE : View.VISIBLE);
        boolean zoomable = drawing == null && camera != null;
        ui.mapActions.camera(zoomable, zoomable ? camera.zoom : Float.NaN);
    }

    // Baidu can advance its projection after the camera callback. Consume it once
    // per actual draw, including sheet and texture changes. Never schedule a frame here.
    private boolean levelCamera;
    private float dialNorth;
    private final android.view.ViewTreeObserver.OnPreDrawListener markerLayout = this::placeMapMarkers;

    private boolean placeMapMarkers() {
        if (!mapPage || !mapVisible || map == null || !map.isReady()) return true;
        // Access observers and lifecycle refreshes own the permission/service checks.
        boolean available = previouslyReady && runtime.hasConsent() && fix != null;
        android.graphics.Point device = projected(available ? fix.coordinate : null);
        boolean wasVisible = ui.reticle.getVisibility() == View.VISIBLE;
        boolean showScale = levelCamera && device != null && ui.deviceSymbol.getDrawable() != null
                && context.kind == InspectorMapContext.Kind.DEVICE && drawing == null;
        ui.indexDevice(device, showScale, dialNorth);
        boolean visible = ui.reticle.getVisibility() == View.VISIBLE;
        if (wasVisible != visible) {
            if (visible) map.setDeviceHeading(null);
            showHeading(available && currentSample() ? bearing : null);
        }
        if (signalOnPlacement && pendingFocus == null && device != null) {
            signalOnPlacement = false;
            if (currentSample()) ui.reticle.signalFix();
        }
        ui.indexSelection(projected(context.point));
        return true;
    }

    private android.graphics.Point projected(GeoPoint point) {
        if (point == null || !runtime.hasConsent()) return null;
        try {
            return map.screenPosition(point);
        } catch (LocationProblem problem) {
            mapError = problem;
            return null;
        }
    }
    private void positionMapControls() {
        if (reviewMap != null || map == null || ui.mapPage.getHeight() <= 0) return;
        int bottom = ui.mapFooterBottom();
        if (footerHeight == ui.mapPage.getHeight() && footerBottom == bottom) return;
        footerHeight = ui.mapPage.getHeight(); footerBottom = bottom;
        map.positionControlsAbove(bottom);
        map.layers.logo(com.baidu.mapapi.map.LogoPosition.logoPostionRightBottom);
        map.layers.scalePosition(new android.graphics.Point(ui.dp(16),
                Math.max(0, ui.mapPage.getHeight() - bottom - ui.dp(20))));
    }
    private InspectorRoutePlan displayedRoute;
    private InspectorViews routeViewsOwner;
    private void renderRoute(InspectorRoutePlan route) {
        ui.readings.content.setVisibility(route == null ? View.VISIBLE : View.GONE);
        if (displayedRoute == route && routeViewsOwner == ui) return;
        displayedRoute = route; routeViewsOwner = ui;
        ui.routeJourney.removeAllViews(); ui.routeTimeline.removeAllViews();
        ui.routeJourney.setVisibility(route != null && route.mode == pv_plan_transit ? View.VISIBLE : View.GONE);
        ui.routeTimeline.setVisibility(route == null ? View.GONE : View.VISIBLE);
        InspectorActionButton.style(ui.primary, ui, route == null, false, 10, InspectorActionButton.Elevation.ON_FACE);
        if (route == null) return;
        InspectorRouteCards views = new InspectorRouteCards(this, new InspectorToolLayout(ui, ui.toolPages[0]));
        ui.routeJourney.addView(views.journey(route)); ui.routeTimeline.addView(views.timeline(route));
        ui.floating.scrollTo(0, 0);
    }

    private void render() {
        if (reviewMap != null) return;
        syncRange();
        if (!readingIdentity.equals(context.readingIdentity())) {
            readingIdentity = context.readingIdentity();
            ui.floating.scrollTo(0, 0);
        }
        refreshDrawing();
        if(map!=null) {
            bindDeviceSymbol();
            for(InspectorMapLab workspace:mapWorkspaces)workspace.drawings.select(drawing==null?context.objectID:null);
            if(geometryAccent==null||geometryAccent!=ui.accent){
                geometryAccent=ui.accent;
                for(InspectorMapLab workspace:mapWorkspaces)workspace.drawings.renderAll(map);
                if(drawing!=null)drawing.refreshAppearance();
            }
            GeoPoint point=drawing==null&&context.shape==null?context.point:null;
            if(point==null?renderedSelection!=null:renderedSelection==null||point.latitude!=renderedSelection.latitude||point.longitude!=renderedSelection.longitude||point.coordinateSystem!=renderedSelection.coordinateSystem){
                if(point==null)geometryRenderer.remove(map,InspectorGeometryRenderer.SELECTION);
                else geometryRenderer.marker(map,InspectorGeometryRenderer.SELECTION,point,false,true,context.name);
                renderedSelection=point;
            }
        }
        if (!mapPage)
            return;
        boolean allowed = runtime.hasConsent(), permission = runtime.hasForegroundPermission(),
                service = runtime.servicesEnabled();
        boolean available = allowed && permission && service && runtime.hasAccessKey();
        long age = fix == null ? 0 : sampleAge(fix);
        if (fresh && !requestPolicy.acceptsAge(age)) markPositionPrevious();
        boolean current = available && fresh && fix != null;
        int state = !allowed            ? pv_pending
                : !service              ? pv_off
                : !permission           ? pv_denied
                : locationError != null ? pv_failure
                : fix != null           ? (fresh ? pv_current : pv_previous)
                : mapRequests.running() ? pv_searching
                                        : pv_idle;
        boolean missingKey = allowed && mapError != null && "missingKey".equals(mapError.code);
        InspectorDrawing.Shape object=allowed?context.shape:null;
        boolean picked = (context.point != null || object != null) && allowed;
        InspectorHistoryDatabase.Record record = allowed ? context.record : null;
        boolean route = allowed && context.kind == InspectorMapContext.Kind.ROUTE;
        GeoPoint shown = picked ? context.point : route || fix == null ? null : fix.coordinate;
        InspectorAddress address = picked ? pickedAddress : deviceAddress;
        if (shown != null && record == null && foreground && mapVisible && map != null && allowed && (picked || available))
            address.update(map, shown, !picked, picked ? context.address : fix.details.address(), this::render);
        String addressTitle = address.result == null ? address.address : address.result.street != null
                ? address.result.street + (address.result.streetNumber == null ? "" : address.result.streetNumber)
                : address.result.district != null ? address.result.district : address.result.formatted;
        String title = ui.s(fix != null && allowed && (!service || !permission) ? pv_previous : missingKey ? pv_map_error : state);
        String subtitle = fix == null ? ui.s(pv_no_fix) : (state == pv_current ? "" : ui.s(state) + " · ") + fmt.age(fix, age);
        if (record != null) {
            title = fmt.historyOutcome(record.outcome);
            subtitle = fmt.historyTime(record.fields.containsKey("sampledAtMs") ? Long.parseLong(record.fields.get("sampledAtMs")) : record.receivedAtMs);
        } else if (route) { title = fmt.duration(context.route.line.getDuration()); subtitle = context.route.summary(this);
        } else if (object != null) {
            title=object.name;
            if(object.type==0 && object.star!=null && object.star.name.isEmpty() && object.star.points.get(0).name.isEmpty()
                    && object.star.detail().isEmpty() && address.address!=null) title=address.address;
            subtitle=object.type==0?(context.address==null||context.address.isEmpty()?addressTitle==null?ui.s(pv_point_shape):addressTitle:context.address):object.type==3?ui.s(pv_circle_shape)+" · "+java.math.BigDecimal.valueOf(object.radiusMeters).stripTrailingZeros().toPlainString()+" m":ui.s(object.type==1?pv_line_shape:pv_polygon_shape)+" · "+ui.s(pv_geometry_point_count,object.points.size());
        } else if (picked) {
            title = context.name != null ? context.name : addressTitle != null ? addressTitle : ui.s(pv_selection);
            subtitle = context.address != null ? context.address : address.result != null && address.result.description != null ? address.result.description : ui.s(pv_manual_selection);
        } else if ((!allowed || !permission) && !providesAccessControls()) subtitle = ui.s(pv_permission_hint);
        else if (!allowed) subtitle = ui.s(pv_map_notice);
        else if (mapError == null && state == pv_failure && fix != null)
            subtitle = ui.s(pv_previous) + " · " + fmt.age(fix, age);
        else if (mapError != null || locationError != null) subtitle = ui.s(pv_map_update_failed);
        else {
            if (available && addressTitle != null) title = addressTitle;
        }
        if (picked && record == null && shown != null) {
            subtitle = ui.s(pv_map_reference_unavailable);
            if (fix != null && shown.coordinateSystem == fix.coordinate.coordinateSystem)
                subtitle = ui.s(current ? pv_map_current_distance : pv_map_previous_distance) + " · " + fmt.distance(shown.distanceTo(fix.coordinate));
        }
        ui.title.setText(title); ui.subtitle.setText(subtitle); ui.title.setTextSize(route ? 25 : 20);
        renderRoute(route ? context.route : null);
        ui.showMapNotice(map == null);
        ui.blankTitle.setText(allowed ? pv_map_error : pv_map_blank); ui.blankNote.setText(allowed ? pv_no_fix : pv_map_notice);
        ui.mode.setText(object!=null ? object.star==null?pv_drawn_object:pv_star_saved : record != null ? pv_history_position : route ? pv_route_preview : picked ? pv_map_selected_place
                : allowed && service && permission ? pv_live_location : pv_permission_state);
        ui.modeIcon.setImageResource(picked ? R.drawable.pv_pin : route ? R.drawable.pv_map : R.drawable.pv_pulse);
        ui.liveDot.setVisibility(picked || route ? View.GONE : View.VISIBLE);
        ui.liveDot.setBackground(ui.shape(current ? ui.success : ui.muted, 3, false));
        ui.subtitle.setPadding(picked || route ? 0 : ui.dp(6), 0, 0, 0);
        boolean details = allowed && (route || object != null || shown != null || mapError != null || locationError != null);
        ui.header.setEnabled(details); ui.arrow.setVisibility(details ? View.VISIBLE : View.GONE);
        Double accuracy = record != null ? record.fields.containsKey("accuracyMeters") ? Double.valueOf(record.fields.get("accuracyMeters")) : null
                : picked || route || fix == null ? null : fix.horizontalAccuracyMeters;
        ui.accuracyMetric.setVisibility(accuracy != null && (picked || permission && service) ? View.VISIBLE : View.GONE);
        if (accuracy != null) ui.readout.setText(ui.measurement(String.format(java.util.Locale.getDefault(), "%.0f", accuracy), "m", 15));
        ui.disclosure.setContentDescription(ui.s(expanded ? pv_collapse : pv_expand) + ". " + title + ". " + subtitle + (shown == null ? "" : ". " + fmt.point(shown)));
        ui.disclosure(expanded); ui.disclosureHint.setVisibility(details ? View.VISIBLE : View.GONE);
        if (!details) ui.sheet.collapse();
        java.util.List<android.util.Pair<Integer,String>> fields = new java.util.ArrayList<>(), technical = new java.util.ArrayList<>();
        InspectorFormat.MapSample sample = null;
        if(object!=null&&(object.type==2||object.type==3)){
            try{fields.add(android.util.Pair.create(pv_region_area,InspectorRegionGeometry.area(this,object)));}
            catch(LocationProblem ex){technical.add(android.util.Pair.create(pv_region_area,fmt.problem(ex)));}
        }
        if (object != null && object.type == 1) {
            try { fields.add(android.util.Pair.create(pv_geometry_length, fmt.distance(InspectorRegionGeometry.length(object)))); }
            catch (LocationProblem error) { technical.add(android.util.Pair.create(pv_geometry_length, fmt.problem(error))); }
        }
        if (record != null) {
            fields.add(android.util.Pair.create(pv_history_sampled, record.fields.containsKey("sampledAtMs") ? fmt.historyTime(Long.parseLong(record.fields.get("sampledAtMs"))) : ui.s(pv_field_absent)));
            fields.add(android.util.Pair.create(pv_history_received, fmt.historyTime(record.receivedAtMs)));
            if (context.original.coordinateSystem != shown.coordinateSystem) technical.add(android.util.Pair.create(pv_history_original_coordinate, fmt.point(context.original)));
            technical.add(android.util.Pair.create(pv_history_native_outcome, record.outcome));
            technical.add(android.util.Pair.create(pv_history_record_id, record.id));
        } else if (picked) {
            boolean updating = context.drawing != null && context.drawing.isChanging(context.objectID);
            ui.readings.range.setEnabled(!updating);
            ui.readings.radius.setEnabled(!updating);
            if (!updating && !pendingArea && ui.readings.range.isChecked() != referenceArea) ui.readings.range.setChecked(referenceArea);
            ui.readings.radius.setText(radiusLabel());
            ui.readings.radius.setContentDescription(ui.s(pv_target_range) + " " + radiusLabel());
            if (fix != null && context.point!=null && context.point.coordinateSystem == fix.coordinate.coordinateSystem) {
                fields.add(android.util.Pair.create(pv_map_reference_time, fmt.age(fix, age)));
                fields.add(android.util.Pair.create(pv_map_reference_accuracy, fmt.accuracy(fix)));
            }
            if (context.identifier != null) technical.add(android.util.Pair.create(pv_place_identifier, context.identifier));
        } else if (allowed && fix != null && !route) {
            sample = fmt.mapSample(fix, current ? bearing : null, observationKeys);
        }
        if (!picked && !route && (mapError != null || locationError != null)) technical.add(android.util.Pair.create(pv_map_native_error, fmt.problem(mapError != null ? mapError : locationError)));
        else if (mapError != null && "drawing".equals(mapError.stage)) technical.add(android.util.Pair.create(pv_map_native_error, fmt.problem(mapError)));
        String spoken = context.point!=null ? fmt.point(context.point) : object!=null?object.name:fmt.sample(fix);
        if (picked) for (android.util.Pair<Integer,String> field : fields) spoken += "\n" + fmt.row(field.first, field.second);
        ui.readings.update(allowed ? shown : null, picked, spoken, allowed ? fields : java.util.Collections.emptyList(), technical, sample);
        ui.geometryActions.setVisibility(object==null?View.GONE:View.VISIBLE);
        ui.geometryTest.setVisibility(object!=null&&(object.type==2||object.type==3)?View.VISIBLE:View.GONE);
        ui.readings.showGeometry(object!=null&&object.type!=0);
        ui.readings.placeStar(object == null ? null : ui.geometryActions);
        ui.readings.star.setEnabled(!savingStar && (context.drawing == null || !context.drawing.isChanging(context.objectID)));
        ui.geometryEdit.setText(pv_map_edit_object); ui.geometryRemove.setText(pv_map_delete_object);
        ui.geometryEdit.setContentDescription(ui.s(object!=null&&object.type==0?pv_star_edit_point:pv_drawing_edit));
        ui.geometryRemove.setContentDescription(ui.s(pv_remove_object));
        ui.readings.starLabel(context.star != null ? pv_unstar : pv_star, context.star != null);
        ui.readings.rangeActions.setVisibility(picked && context.point!=null && record == null ? View.VISIBLE : View.GONE);
        ui.readings.rangeVisibility.setVisibility(layerVisible(InspectorDrawing.Layer.RANGES) ? View.GONE : View.VISIBLE);
        ui.readings.radius.setVisibility(referenceArea ? View.VISIBLE : View.GONE);
        boolean showsAddress = record == null && shown != null;
        String fullAddress = picked && context.address != null ? context.address : address.address;
        String region = showsAddress && address.result != null && fullAddress != null
                && fullAddress.equals(address.result.formatted) ? address.region : null;
        ui.readings.setAddress(showsAddress ? fullAddress : null, showsAddress ? ui.s(address.statusLabel()) : null,
                region, title, address.failed());
        ui.readings.arrange(picked, record != null, object != null);
        int returnText = picked && !current ? pv_end_selection : pv_return_device;
        boolean refreshing = mapRequests.waitingForCenter();
        ui.recenterLabel.setText(returnText);
        ui.targetIcon.setImageResource(picked && !current ? R.drawable.pv_pin : R.drawable.pv_target);
        ui.recenterLabel.setVisibility(picked ? View.VISIBLE : View.GONE);
        ui.targetIcon.setVisibility(refreshing ? View.INVISIBLE : View.VISIBLE);
        ui.targetProgress.setVisibility(refreshing ? View.VISIBLE : View.GONE);
        ui.recenter.setEnabled(!refreshing);
        ui.recenter.setContentDescription(ui.s(refreshing ? pv_refreshing_location : picked ? returnText : pv_recenter));
        updateCompass();
        int action = !allowed                               ? pv_grant
                : !service                                  ? pv_system_settings
                : !permission                               ? pv_enable
                : mapError != null || locationError != null ? pv_retry
                                                            : 0;
        if ((!allowed || !permission || !service) && !providesAccessControls())
            action = 0;
        if (missingKey)
            action = pv_health;
        if (picked)
            action = 0;
        if (route) action = pv_remove_route;
        ui.retry.setVisibility(action == pv_retry ? View.VISIBLE : View.GONE);
        ui.primary.setVisibility(action == 0 || action == pv_retry ? View.GONE : View.VISIBLE);
        ui.spaceMapSummary(expanded, route);
        if (action != 0)
            ui.primary.setText(action);
    }
}

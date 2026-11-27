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
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.function.Consumer;
import android.widget.LinearLayout;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Subclass to supply the host's existing runtime. The default entry observes diagnostics passively. */
public abstract class PuntiviaInspectorActivity extends Activity {
    protected abstract PuntiviaLocation provideRuntime();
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
    protected boolean offerPrivacyOnLaunch() {
        return true;
    }
    protected void requestPrivacy(Consumer<Boolean> decision) {
        decision.accept(false);
    }
    /** Presents the host's own privacy copy using the standalone inspector's surface and typography. */
    protected final void showPrivacyNotice(
            String title, String message, String confirm, String later, Consumer<Boolean> decision) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout panel = ui.column();
        panel.setBackground(ui.shape(ui.surface, 20, false));
        panel.setPadding(ui.dp(19), ui.dp(19), ui.dp(19), ui.dp(19));
        android.widget.TextView heading = ui.text(21, ui.ink, true);
        heading.setText(title);
        panel.addView(heading);
        android.widget.TextView body = ui.text(13, ui.sub, false);
        body.setText(message);
        body.setLineSpacing(ui.dp(3), 1);
        body.setPadding(0, ui.dp(9), 0, ui.dp(15));
        panel.addView(body);
        for (boolean agree : new boolean[] {true, false}) {
            android.widget.TextView button = ui.text(14, agree ? ui.dockText : ui.ink, true);
            button.setGravity(android.view.Gravity.CENTER);
            button.setText(agree ? confirm : later);
            button.setMinimumHeight(ui.dp(48));
            button.setFocusable(true);
            button.setBackground(ui.shape(agree ? ui.dock : ui.wash, 13, true));
            button.setTag(agree ? "puntivia.consentAllow" : "puntivia.consentLater");
            button.setOnClickListener(v -> {
                dialog.dismiss();
                decision.accept(agree);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (!agree)
                params.topMargin = ui.dp(7);
            panel.addView(button, params);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(panel);
        dialog.setContentView(scroll);
        android.view.Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setDimAmount(.36f);
        dialog.setOnCancelListener(d -> decision.accept(false));
        dialog.show();
        window.setLayout(Math.min(ui.dp(330), Math.max(ui.dp(160), ui.root.getWidth() - ui.dp(52))), -2);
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
    InspectorFormat fmt;
    InspectorTools tools;
    private PuntiviaMap map;
    private Subscription mapWatch, diagnostics, privacyChanges;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        public void run() {
            if (foreground && mapPage) {
                render();
                main.postDelayed(this, 1000);
            }
        }
    };
    boolean coldTools;
    private boolean foreground, mapPage, prompted, expanded, explicitWatch, active, fresh, failedMap;
    private boolean centerOnNextFix = true;
    private GeoPoint pendingFocus;
    private boolean focusScheduled;
    private Subscription accessChanges, headingWatch;
    private Double bearing;
    private final InspectorAddress deviceAddress = new InspectorAddress(),
                                   pickedAddress = new InspectorAddress();
    private LocationFix fix;
    private PuntiviaMap.BasemapPlace selectedPlace;
    LocationFix displayedFix() { return fix; }
    private GeoPoint selected;
    private boolean pendingReference, overseasReference;
    private LocationProblem locationError, mapError;
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        runtime = provideRuntime();
        ui = new InspectorViews(this);
        fmt = new InspectorFormat(this);
        tools = new InspectorTools(this);
        coldTools = state == null ? standaloneMap() && consumeColdLaunch() : state.getBoolean("coldTools");
        mapPage = state == null ? standaloneMap() && !coldTools : state.getBoolean("map");
        expanded = state != null && state.getBoolean("expanded");
        prompted = runtime.hasConsent() || !offerPrivacyOnLaunch()
                || (state != null && state.getBoolean("prompted"));
        setContentView(ui.root);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        View decor = getWindow().getDecorView();
        if (!dark)
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        ui.root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars =
                        insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                ui.insets(bars.left, bars.top, bars.right, bars.bottom);
            } else
                ui.insets(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : insets.consumeSystemWindowInsets();
        });
        if (Build.VERSION.SDK_INT >= 30)
            getWindow().setDecorFitsSystemWindows(false);
        else
            decor.setSystemUiVisibility(decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        ui.tab[0].setOnClickListener(v -> showPage(true));
        ui.tab[1].setOnClickListener(v -> showPage(false));
        ui.sheet.bind(expanded, show -> {
            expanded = show;
            render();
        });
        ui.recenter.setOnClickListener(v -> recenter());
        ui.north.setOnClickListener(v -> {
            if (map != null)
                map.resetNorth();
            updateCompass();
        });
        ui.chipControl.setOnClickListener(v -> {
            showPage(false);
            tools.openSystemsFromMap();
        });
        ui.readings.radius.setOnClickListener(v -> editRadius(this::render));
        ui.readings.range.setOnClickListener(v -> { toggleArea(); render(); });
        ui.readings.copy.setOnClickListener(v -> {
            GeoPoint point = selected != null ? selected : fix != null ? fix.coordinate : null;
            if (point != null)
                copyCoordinates(point);
        });
        ui.readings.address.setOnClickListener(v -> {
            InspectorAddress address = selected == null ? deviceAddress : pickedAddress;
            if (address.failed) {
                address.clear();
                render();
            }
        });
        ui.card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionMapControls());
        ui.primary.setOnClickListener(v -> primary());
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
        ui.select(mapPage);
        tools.open(InspectorTools.Page.HOME);
        accessChanges = runtime.observeAccess(stateNow -> refresh());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tools != null) tools.maps.resume();
        foreground = true;
        refresh();
    }
    @Override
    protected void onPause() {
        foreground = false;
        tools.maps.pause();
        tools.stopSearch();
        stopMapWatch();
        tools.stopOwned();
        pauseMap();
        main.removeCallbacks(tick);
        super.onPause();
    }
    private boolean mapVisible, previouslyReady;
    private void copyCoordinates(GeoPoint point) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText(ui.s(pv_coordinates), fmt.point(point)));
        if (Build.VERSION.SDK_INT < 33)
            Toast.makeText(this, pv_copied, Toast.LENGTH_SHORT).show();
    }

    private void pauseMap() {
        deviceAddress.clear();
        pickedAddress.clear();
        if (mapVisible && map != null)
            map.onPause();
        mapVisible = false;
    }
    @Override
    protected void onDestroy() {
        tools.maps.close();
        tools.services.clear();
        accessChanges.close();
        diagnostics.close();
        privacyChanges.close();
        closeMap();
        super.onDestroy();
    }
    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("map", mapPage);
        out.putBoolean("expanded", expanded);
        out.putBoolean("prompted", prompted);
    }
    @Override
    public void onBackPressed() {
        if (!mapPage && tools.page != InspectorTools.Page.HOME)
            tools.back();
        else if (!mapPage && standaloneMap())
            showPage(true);
        else
            super.onBackPressed();
    }
    void showPage(boolean toMap) {
        if (mapPage == toMap) {
            if (!toMap)
                tools.open(InspectorTools.Page.HOME);
            return;
        }
        if (!toMap) {
            stopMapWatch();
            pauseMap();
        } else {
            tools.maps.close();
            tools.services.leave();
            tools.stopSearch();
            tools.stopOwned();
        }
        mapPage = toMap;
        ui.select(toMap);
        if (!toMap)
            tools.open(InspectorTools.Page.HOME);
        refresh();
    }
    protected final void refreshAuthorization() {
        refresh();
    }

    void refresh() {
        if (!foreground)
            return;
        if (!runtime.hasConsent())
            clearPrivate();
        if (!runtime.hasForegroundPermission() || !runtime.servicesEnabled()) {
            tools.services.clear();
            deviceAddress.clear();
            stopMapWatch();
            tools.stopOwned();
            if (map != null)
                map.clearLocation();
        }
        boolean permitted = ready();
        if (permitted && !previouslyReady)
            locationError = null;
        previouslyReady = permitted;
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
                if ((standaloneMap() || explicitWatch) && ready() && !active && locationError == null)
                    startMapWatch();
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
                showPage(false);
                tools.open(InspectorTools.Page.HEALTH);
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
        // The runtime closes the old map synchronously when consent is withdrawn.
        closeMap();
        stopMapWatch();
        tools.clear();
        fix = null;
        selected = null;
        selectedPlace = null;
        pendingReference = false;
        locationError = null;
        mapError = null;
        failedMap = false;
    }
    private void closeMap() {
        pauseMap();
        if (map != null)
            map.close();
        map = null;
        centerOnNextFix = true;

        pendingFocus = null;
    }
    private void ensureMap() {
        if (map == null && !failedMap) {
            try {
                map = new PuntiviaMap(this, runtime, new PuntiviaMap.Listener() {
                    public void onTap(GeoPoint p) {
                        select(p);
                    }
                    public void onPlace(PuntiviaMap.BasemapPlace place) {
                        select(place.coordinate, place);
                    }
                    public void onError(LocationProblem problem) {
                        mapError = problem;
                        render();
                    }
                    public void onReady() {
                        scheduleFocus();
                    }
                    public void onLongPress(GeoPoint p) {
                        select(p);
                    }
                    public void onCameraChanged() {
                        updateCompass();
                    }
                    public void onCameraGesture() {
                        centerOnNextFix = false;
                        pendingFocus = null;

                    }
                });
                map.setZoomControlsVisible(false);
                positionMapControls();
                if (satellite)
                    map.setBasemap(PuntiviaMap.Basemap.SATELLITE);
                java.util.Locale locale = getResources().getConfiguration().getLocales().get(0);
                map.setLabelLanguage("zh".equals(locale.getLanguage()) ? PuntiviaMap.LabelLanguage.CHINESE
                                                                         : PuntiviaMap.LabelLanguage.ENGLISH);
                map.setDarkAppearance(
                        (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                        == Configuration.UI_MODE_NIGHT_YES);
                ui.mapSlot.addView(map.view());
            } catch (LocationProblem e) {
                failedMap = true;
                mapError = e;
            }
        }
        if (map != null && !mapVisible) {
            map.onResume();
            mapVisible = true;
        }
        if (pendingReference && map != null) {
            pendingReference = false;
            boolean bd = runtime.coordinateSystem == CoordinateSystem.BD09LL;
            select(overseasReference ? new GeoPoint(35.68124, 139.76712, CoordinateSystem.WGS84)
                                     : new GeoPoint(bd ? 39.91510 : 39.90882, bd ? 116.40390 : 116.39747,
                                               runtime.coordinateSystem));
        }
    }
    boolean satellite, referenceArea;
    Integer referenceRadiusMeters;
    String radiusLabel() { return referenceRadiusMeters == null ? "—" : referenceRadiusMeters + " m"; }
    void toggleBasemap() {
        satellite = !satellite;
        if (map != null)
            map.setBasemap(satellite ? PuntiviaMap.Basemap.SATELLITE : PuntiviaMap.Basemap.STANDARD);
    }
    void toggleArea() {
        if (referenceRadiusMeters == null) {
            editRadius(() -> { referenceArea = true; updateArea(); render(); });
            return;
        }
        referenceArea = !referenceArea;
        updateArea();
    }
    void editRadius(Runnable changed) {
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if (referenceRadiusMeters != null) input.setText(String.valueOf(referenceRadiusMeters));
        input.selectAll();
        input.setContentDescription(getString(pv_target_range));
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this).setTitle(pv_target_range)
                .setView(input).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(-1).setOnClickListener(view -> {
            try {
                setReferenceRadius(Integer.parseInt(input.getText().toString()));
                dialog.dismiss();
                changed.run();
            } catch (IllegalArgumentException error) { input.setError(getString(pv_radius_positive)); }
        }));
        dialog.show();
        input.requestFocus();
    }
    void setReferenceRadius(int meters) {
        if (meters < 1) throw new IllegalArgumentException("Radius must be positive");
        referenceRadiusMeters = meters;
        updateArea();
    }
    private void updateArea() {
        if (map == null)
            return;
        if (referenceArea && selected != null && referenceRadiusMeters != null)
            map.setTargetArea(selected, referenceRadiusMeters);
        else
            map.clearTargetArea();
    }
    private void select(GeoPoint point) { select(point, null); }
    private void select(GeoPoint point, PuntiviaMap.BasemapPlace place) {
        if (map == null)
            return;
        centerOnNextFix = false;
        try {
            map.setPoint(point, false);
            pickedAddress.clear();
            selected = point;
            selectedPlace = place;
            updateArea();
            pendingFocus = point;
            scheduleFocus();
            ui.floating.scrollTo(0, 0);
        } catch (LocationProblem e) {
            mapError = e;
        }
        render();
    }
    void showReference(boolean overseas) {
        overseasReference = overseas;
        pendingReference = true;
        showPage(true);
    }
    private void stopMapWatch() {
        if (headingWatch != null)
            headingWatch.close();
        headingWatch = null;
        bearing = null;
        if (map != null && runtime.hasConsent())
            map.setDeviceHeading(null);
        active = false;
        fresh = false;
        if (mapWatch != null)
            mapWatch.close();
        mapWatch = null;
    }
    private void startMapWatch() {
        active = true;
        try {
            Subscription request = runtime.watch(90000, 30000, com.sandrox.puntivia.location.LocationRequestSnapshot.Origin.MAP,
                    state
                    -> {
                        if (state == PuntiviaLocation.Freshness.STALE) {
                            fresh = false;
                            if (map != null)
                                map.setDeviceHeading(null);
                            render();
                        }
                    },
                    new PuntiviaLocation.Listener() {
                        public void onFix(LocationFix sample) {
                            if (!active)
                                return;
                            fix = sample;
                            fresh = true;
                            locationError = null;
                            try {
                                displayFix(sample);
                            } catch (LocationProblem e) {
                                mapError = e;
                            }
                            render();
                        }
                        public void onError(LocationProblem e) {
                            stopMapWatch();
                            locationError = e;
                            render();
                        }
                    });
            if (active) {
                mapWatch = request;
                headingWatch = runtime.observeDeviceHeading(value -> {
                    bearing = value;
                    if (map != null && runtime.hasConsent())
                        map.setDeviceHeading(fresh ? value : null);
                });
            } else
                request.close();
        } catch (LocationProblem e) {
            active = false;
            locationError = e;
        }
    }
    private void displayFix(LocationFix sample) {
        if (map == null)
            return;
        boolean center = centerOnNextFix && sampleAge(sample) < 30;
        map.setLocationFix(sample, false);
        map.setDeviceHeading(sampleAge(sample) < 30 ? bearing : null);
        if (center) {
            centerOnNextFix = false;
            pendingFocus = sample.coordinate;
            scheduleFocus();
        }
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
                        GeoPoint target = pendingFocus;
                        if (map == null || target == null || !mapPage || !foreground)
                            return true;
                        pendingFocus = null;
                        try {
                            map.moveCamera(target, null,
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
        return ready() && fresh && fix != null && sampleAge(fix) < 30;
    }

    private void recenter() {
        if (selected != null) {
            if (map != null)
                map.clearPoint();
            selected = null;
            selectedPlace = null;
            updateArea();
            pickedAddress.clear();
            pendingFocus = null;
            centerOnNextFix = false;
            if (!usableFix()) {
                render();
                return;
            }
        }
        centerOnNextFix = true;
        explicitWatch = true;
        locationError = null;
        if (!ready()) {
            accessAction();
            return;
        }
        if (fix != null && fresh && sampleAge(fix) < 30) {
            try {
                displayFix(fix);
            } catch (LocationProblem e) {
                mapError = e;
            }
        }
        refresh();
    }
    private void primary() {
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

    private void updateCompass() {
        if (ui == null)
            return;
        float angle = map == null ? 0 : map.northAngle();
        GeoPoint center = map == null ? null : map.centerPoint();
        ui.mapSlot.setContentDescription(center == null ? ui.s(pv_map) : fmt.row(pv_map, fmt.point(center)));
        ui.placeMarker(ui.deviceMarker,
                projected(map != null && ready() && fix != null ? fix.coordinate : null), false);
        ui.placeMarker(ui.selectedMarker, projected(selected), true);
        ui.needle.setRotation(angle);
        ui.north.setContentDescription(ui.s(pv_north_reset) + " · " + Math.round(angle) + "°");
        ui.north.setVisibility(map == null ? View.GONE : View.VISIBLE);
    }

    private android.graphics.Point projected(GeoPoint point) {
        if (map == null || !runtime.hasConsent() || point == null || !map.isReady())
            return null;
        try {
            return map.screenPosition(point);
        } catch (LocationProblem ignored) {
            return null;
        }
    }
    private void positionMapControls() {
        if (map != null && ui.card.getTop() > 0)
            map.positionControlsAbove(ui.mapPage.getHeight() - ui.card.getTop() + ui.dp(10));
    }
    private void showAddress(
            android.widget.TextView label, InspectorAddress state, GeoPoint point, boolean device) {
        boolean visible =
                point != null && expanded && foreground && mapPage && map != null && runtime.hasConsent();
        ui.readings.addressRow.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible)
            return;
        state.update(map, point, device, this::render);
        label.setText(state.address != null ? state.address
                                            : ui.s(state.failed ? pv_address_missing : pv_address_loading));
        label.setContentDescription(fmt.row(pv_address, label.getText().toString()));
        label.setClickable(state.failed);
    }

    private void render() {
        if (!mapPage)
            return;
        boolean allowed = runtime.hasConsent(), permission = runtime.hasForegroundPermission(),
                service = runtime.servicesEnabled();
        long age = fix == null ? 0 : sampleAge(fix);
        int state = !allowed            ? pv_pending
                : !service              ? pv_off
                : !permission           ? pv_denied
                : locationError != null ? pv_failure
                : fix != null           ? (fresh && age < 30 ? pv_current : pv_previous)
                : active                ? pv_searching
                                        : pv_idle;
        boolean missingKey = allowed && mapError != null && "missingKey".equals(mapError.code);
        boolean picked = selected != null && allowed;
        GeoPoint shown = picked ? selected : fix == null ? null : fix.coordinate;
        String crs = shown == null ? runtime.coordinateSystem.identifier : shown.coordinateSystem.identifier;
        ui.chip.setText(crs.equals("bd09ll") ? "BD-09LL" : crs.equals("wgs84") ? "WGS-84" : "GCJ-02");
        ui.title.setText(picked ? pv_selection : missingKey ? pv_map_error : state);
        ui.blank.setVisibility(map == null ? View.VISIBLE : View.GONE);
        ui.blankTitle.setText(allowed ? pv_map_error : pv_map_blank);
        ui.blankNote.setText(allowed ? pv_no_fix : pv_map_notice);
        ui.mode.setText(picked                             ? pv_manual_selection
                        : allowed && service && permission ? pv_live_location
                                                           : pv_permission_state);
        ui.modeIcon.setImageResource(picked ? R.drawable.pv_pin : R.drawable.pv_pulse);
        ui.liveDot.setVisibility(picked ? View.GONE : View.VISIBLE);
        ui.liveDot.setBackground(ui.shape(usableFix() ? ui.success : ui.muted, 3, false));
        ui.subtitle.setPadding(picked ? 0 : ui.dp(6), 0, 0, 0);
        String subtitle = picked ? fmt.point(selected)
                : fix == null    ? ui.s(pv_no_fix)
                                 : fmt.age(fix, age);
        if (picked && foreground && map != null && mapVisible) {
            pickedAddress.update(map, selected, false, this::render);
            subtitle = selectedPlace != null && selectedPlace.name != null ? selectedPlace.name
                    + (selectedPlace.id == null ? "" : " · " + selectedPlace.id)
                    : pickedAddress.address != null ? pickedAddress.address
                    : pickedAddress.failed           ? fmt.point(selected)
                                                     : ui.s(pv_address_loading);
        } else if ((!allowed || !permission) && !providesAccessControls())
            subtitle = ui.s(pv_permission_hint);
        else if (!allowed)
            subtitle = ui.s(pv_map_notice);
        else if (mapError != null)
            subtitle = fmt.problem(mapError);
        else if (locationError != null)
            subtitle = fmt.problem(locationError);
        else if (permission && !precise())
            subtitle += " · " + ui.s(pv_approx);
        ui.subtitle.setText(subtitle);
        ui.accuracyMetric.setVisibility(
                !picked && fix != null && fix.horizontalAccuracyMeters != null && permission && service
                        ? View.VISIBLE
                        : View.GONE);
        if (fix != null && fix.horizontalAccuracyMeters != null)
            ui.readout.setText(ui.measurement(
                    String.format(java.util.Locale.getDefault(), "%.0f", fix.horizontalAccuracyMeters), "m",
                    22));
        ui.disclosure.setContentDescription(
                ui.s(expanded ? pv_collapse : pv_expand) + ". " + ui.title.getText() + ". " + subtitle);
        ui.disclosure(expanded);
        java.util.List<android.util.Pair<Integer, String>> fields = new java.util.ArrayList<>();
        if (allowed && shown != null)
            fields.add(android.util.Pair.create(pv_crs_label, ui.chip.getText().toString()));
        String spoken = picked ? fmt.point(selected) : fmt.sample(fix);
        if (picked) {
            ui.readings.range.setText(referenceArea ? pv_area_clear : pv_area_action);
            ui.readings.radius.setText(getString(pv_target_range) + "   " + radiusLabel() + "  ›");
            if (fix != null && ready() && selected.coordinateSystem == fix.coordinate.coordinateSystem) {
                fields.add(android.util.Pair.create(pv_target_distance, String.format(
                        java.util.Locale.getDefault(), "%.0f m", selected.distanceTo(fix.coordinate))));
                fields.add(android.util.Pair.create(pv_device_fix, ui.s(usableFix() ? pv_current : pv_previous)));
                fields.add(android.util.Pair.create(pv_device_time, fmt.age(fix, age)));
                fields.add(android.util.Pair.create(pv_source, fmt.source(fix.details)));
                fields.add(android.util.Pair.create(pv_accuracy, fmt.accuracy(fix)));
            }
            else fields.add(android.util.Pair.create(pv_target_distance, ui.s(pv_no_fix)));
            spoken += "\n" + fmt.row(pv_target_range, radiusLabel());
            for (android.util.Pair<Integer, String> field : fields) spoken += "\n" + fmt.row(field.first, field.second);
        } else if (!picked && allowed && fix != null)
            fields.addAll(fmt.observations(fix, usableFix() ? bearing : null));
        ui.readings.update(allowed ? shown : null, picked, spoken, fields);
        showAddress(ui.readings.address, picked ? pickedAddress : deviceAddress,
                picked ? selected
                        : permission && service && fix != null ? fix.coordinate
                                                               : null,
                !picked);
        int returnText = picked && !usableFix() ? pv_end_selection : pv_return_device;
        ui.recenterLabel.setText(returnText);
        ui.targetIcon.setImageResource(picked && !usableFix() ? R.drawable.pv_pin : R.drawable.pv_target);
        ui.recenterLabel.setVisibility(picked ? View.VISIBLE : View.GONE);
        ui.recenter.setContentDescription(ui.s(picked ? returnText : pv_recenter));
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
        ui.primary.setVisibility(action == 0 ? View.GONE : View.VISIBLE);
        if (action != 0)
            ui.primary.setText(action);
    }
}

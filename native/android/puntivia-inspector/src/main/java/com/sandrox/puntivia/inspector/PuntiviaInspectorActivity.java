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

import static com.sandrox.puntivia.inspector.R.string.*;

/** Subclass to supply the host's existing runtime. The default entry observes diagnostics passively. */
public abstract class PuntiviaInspectorActivity extends Activity {
    protected abstract PuntiviaLocation provideRuntime();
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
    protected boolean offerPrivacyOnLaunch() {
        return true;
    }
    protected void requestPrivacy(Consumer<Boolean> decision) {
        decision.accept(false);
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
    private boolean foreground, mapPage, prompted, expanded, explicitWatch, active, fresh, failedMap;
    private boolean centerOnNextFix = true;
    private final InspectorAddress deviceAddress = new InspectorAddress(), pickedAddress = new InspectorAddress();
    private LocationFix fix;
    private GeoPoint selected;
    private boolean pendingReference;
    private LocationProblem locationError, mapError;
    private final BroadcastReceiver serviceChanges = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        runtime = provideRuntime();
        ui = new InspectorViews(this);
        fmt = new InspectorFormat(this);
        tools = new InspectorTools(this);
        mapPage = state == null ? standaloneMap() && !consumeColdLaunch() : state.getBoolean("map");
        expanded = state != null && state.getBoolean("expanded");
        prompted =
                runtime.hasConsent() || !offerPrivacyOnLaunch() || (state != null && state.getBoolean("prompted"));
        setContentView(ui.root);
        getWindow().setStatusBarColor(ui.canvas);
        getWindow().setNavigationBarColor(ui.surface);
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
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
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
        ui.disclosure.setOnClickListener(v -> {
            expanded = !expanded;
            render();
        });
        ui.recenter.setOnClickListener(v -> recenter());
        ui.north.setOnClickListener(v -> { if (map != null) map.resetNorth(); updateCompass(); });
        ui.clearPoint.setOnClickListener(v -> {
            if (map != null) map.clearPoint();
            selected = null;
            pickedAddress.clear();
            render();
        });
        ui.copyPick.setOnClickListener(v -> { if (selected != null) copyCoordinates(selected); });
        ui.pickedAddress.setOnClickListener(v -> { if (pickedAddress.failed) { pickedAddress.clear(); render(); } });
        ui.deviceAddress.setOnClickListener(v -> { if (deviceAddress.failed) { deviceAddress.clear(); render(); } });
        ui.copy.setOnClickListener(v -> {
            if (fix == null)
                return;
            copyCoordinates(fix.coordinate);
        });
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
        IntentFilter filter = new IntentFilter(LocationManager.MODE_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(serviceChanges, filter, Context.RECEIVER_NOT_EXPORTED);
        else
            registerReceiver(serviceChanges, filter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        refresh();
    }
    @Override
    protected void onPause() {
        foreground = false;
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
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, pv_copied, Toast.LENGTH_SHORT).show();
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
        unregisterReceiver(serviceChanges);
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
            tools.open(InspectorTools.Page.HOME);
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
        } else
            tools.stopOwned();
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
                if (standaloneMap() && runtime.hasAccessKey() && !runtime.hasForegroundPermission() && !requestedAuthorization())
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
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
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
            if (mapPage) { showPage(false); tools.open(InspectorTools.Page.HEALTH); }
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
        startActivity(
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
    void clearPrivate() {
        stopMapWatch();
        closeMap();
        tools.clear();
        fix = null;
        selected = null;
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
    }
    private void ensureMap() {
        if (map == null && !failedMap) {
            try {
                map = new PuntiviaMap(this, runtime, new PuntiviaMap.Listener() {
                    public void onTap(GeoPoint p) {
                        select(p);
                    }
                    public void onError(LocationProblem problem) {
                        mapError = problem;
                        render();
                    }
                    public void onCameraChanged() { updateCompass(); }
                    public void onCameraGesture() {
                        centerOnNextFix = false;
                    }
                });
                map.setZoomControlsVisible(false);
                java.util.Locale locale = getResources().getConfiguration().getLocales().get(0);
                map.setLabelLanguage("zh".equals(locale.getLanguage()) ? PuntiviaMap.LabelLanguage.CHINESE
                                                                       : PuntiviaMap.LabelLanguage.ENGLISH);
                map.setDarkAppearance((getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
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
            select(new GeoPoint(bd ? 39.91510 : 39.90882, bd ? 116.40390 : 116.39747, runtime.coordinateSystem));
        }
    }
    private void select(GeoPoint point) {
        if (map == null)
            return;
        centerOnNextFix = false;
        expanded = true;
        try {
            map.setPoint(point, true);
            selected = point;
            ui.floating.scrollTo(0, 0);
        } catch (LocationProblem e) {
            mapError = e;
        }
        render();
    }
    void showReference() {
        pendingReference = true;
        showPage(true);
    }
    private void stopMapWatch() {
        active = false;
        fresh = false;
        if (mapWatch != null)
            mapWatch.close();
        mapWatch = null;
    }
    private void startMapWatch() {
        active = true;
        try {
            Subscription request = runtime.watch(90000, new PuntiviaLocation.Listener() {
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
                    active = false;
                    fresh = false;
                    locationError = e;
                    render();
                }
            });
            if (active)
                mapWatch = request;
            else
                request.close();
        } catch (LocationProblem e) {
            active = false;
            locationError = e;
        }
    }
    private void displayFix(LocationFix sample) {
        if (map == null) return;
        boolean center = centerOnNextFix && sampleAge(sample) < 30;
        map.setLocationFix(sample, center);
        if (center) centerOnNextFix = false;
    }

    private void recenter() {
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
        if (runtime.hasConsent() && !runtime.hasAccessKey()) { accessAction(); return; }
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
        if (ui == null) return;
        float angle = map == null ? 0 : map.northAngle();
        GeoPoint center = map == null ? null : map.centerPoint();
        ui.mapSlot.setContentDescription(center == null ? ui.s(pv_map) : fmt.row(pv_map, fmt.point(center)));
        ui.needle.setRotation(angle);
        ui.north.setContentDescription(ui.s(pv_north_reset) + " · " + Math.round(angle) + "°");
        ui.north.setVisibility(map == null ? View.GONE : View.VISIBLE);
    }

    private void showAddress(android.widget.TextView label, InspectorAddress state, GeoPoint point, boolean device) {
        boolean visible = point != null && expanded && foreground && mapPage && map != null && runtime.hasConsent();
        label.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        state.update(map, point, device, this::render);
        label.setText(fmt.row(pv_address, state.address != null ? state.address : ui.s(state.failed ? pv_address_missing : pv_address_loading)));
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
        ui.title.setText(missingKey ? pv_map_error : state);
        String subtitle = runtime.coordinateSystem.identifier;
        if (fix != null)
            subtitle = fmt.accuracy(fix) + "  ·  " + (age < 2 ? ui.s(pv_fresh) : age + " " + ui.s(pv_seconds))
                    + "  ·  " + runtime.coordinateSystem.identifier;
        if ((!allowed || !permission) && !providesAccessControls())
            subtitle = ui.s(pv_permission_hint);
        else if (!allowed)
            subtitle = ui.s(pv_map_notice);
        else if (mapError != null)
            subtitle = ui.s(pv_map_error) + " · " + fmt.problem(mapError);
        else if (locationError != null)
            subtitle = fmt.problem(locationError);
        else if (!precise() && permission)
            subtitle += " · " + ui.s(pv_approx);
        if (missingKey) subtitle = fmt.problem(mapError);
        ui.subtitle.setText(subtitle);
        ui.disclosure.setContentDescription(
                ui.s(expanded ? pv_collapse : pv_expand) + ". " + ui.title.getText() + ". " + subtitle);
        ui.arrow.setImageResource(expanded ? R.drawable.pv_up : R.drawable.pv_down);
        ui.details.setText(fmt.sample(fix));
        ui.details.setVisibility(expanded && allowed ? View.VISIBLE : View.GONE);
        boolean picked = expanded && selected != null && allowed;
        ui.pickedHeading.setVisibility(picked ? View.VISIBLE : View.GONE);
        ui.pickedActions.setVisibility(picked ? View.VISIBLE : View.GONE);
        ui.deviceHeading.setVisibility(expanded && allowed ? View.VISIBLE : View.GONE);
        ui.selection.setText(selected == null ? "" : fmt.point(selected));
        showAddress(ui.pickedAddress, pickedAddress, selected, false);
        showAddress(ui.deviceAddress, deviceAddress, permission && service && fix != null ? fix.coordinate : null, true);
        updateCompass();
        ui.selection.setVisibility(expanded && selected != null ? View.VISIBLE : View.GONE);
        ui.copy.setVisibility(expanded && fix != null ? View.VISIBLE : View.GONE);
        int action = !allowed                               ? pv_grant
                : !service                                  ? pv_system_settings
                : !permission                               ? pv_enable
                : mapError != null || locationError != null ? pv_retry
                                                            : 0;
        if ((!allowed || !permission || !service) && !providesAccessControls())
            action = 0;
        if (missingKey) action = pv_health;
        ui.primary.setVisibility(action == 0 ? View.GONE : View.VISIBLE);
        if (action != 0)
            ui.primary.setText(action);
    }
}

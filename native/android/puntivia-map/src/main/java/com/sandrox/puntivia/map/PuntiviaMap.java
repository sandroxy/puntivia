package com.sandrox.puntivia.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import com.baidu.mapapi.CoordType;
import com.baidu.mapapi.RequestAuthResultListener;
import com.baidu.mapapi.SDKInitializer;
import com.baidu.mapapi.map.BaiduMap;
import com.baidu.mapapi.map.Dot;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.Circle;
import com.baidu.mapapi.map.CircleOptions;
import com.baidu.mapapi.map.Stroke;
import com.sandrox.puntivia.location.LocationFix;
import com.baidu.mapapi.map.DotOptions;
import com.baidu.mapapi.map.MapPoi;
import com.baidu.mapapi.map.MapStatusUpdateFactory;
import com.baidu.mapapi.map.MapView;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.CoordinateSystem;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.PuntiviaLocation;
import com.sandrox.puntivia.location.Subscription;

/** Owns one map surface. Creating a map does not request the device location. */
public final class PuntiviaMap implements AutoCloseable {
    public interface Listener {
        void onTap(GeoPoint point);
        void onError(LocationProblem problem);
        default void onCameraGesture() {}
        default void onCameraChanged() {}
    }

    public interface AddressListener {
        void onAddress(String address);
        void onError(LocationProblem error);
    }

    private final Set<AddressRequest> addresses = new java.util.HashSet<>();
    private static Subscription privacyBinding;
    private static final Set<PuntiviaMap> openMaps = Collections.newSetFromMap(new WeakHashMap<>());
    private final PuntiviaLocation location;
    private final Listener listener;
    private final MapView surface;
    private final RequestAuthResultListener authentication;
    private Dot marker, locationDot, halo;
    private Circle accuracy;
    private boolean firstCenter = true;
    private boolean closed;

    public PuntiviaMap(Context context, PuntiviaLocation location, Listener listener) {
        PuntiviaLocation.requireMain();
        location.requireConsent();
        if (!location.hasAccessKey()) throw new LocationProblem("missingKey", "configuration", "Missing Android Baidu AK");
        this.location = location;
        this.listener = java.util.Objects.requireNonNull(listener);
        Context application = context.getApplicationContext();
        CoordType system = location.coordinateSystem == CoordinateSystem.GCJ02 ? CoordType.GCJ02 : CoordType.BD09LL;
        if (privacyBinding == null) {
            SDKInitializer.setAgreePrivacy(application, true);
            privacyBinding = location.onConsentWithdrawn(() -> {
                for (PuntiviaMap map : new ArrayList<>(openMaps)) map.close();
                SDKInitializer.setAgreePrivacy(application, false);
                privacyBinding.close();
                privacyBinding = null;
            });
        }
        if (SDKInitializer.isInitialized() && SDKInitializer.getCoordType() != system) {
            throw new LocationProblem("configurationConflict", "map", "Existing Baidu map uses a different coordinate system");
        }
        Handler main = new Handler(Looper.getMainLooper());
        authentication = (status, message) -> main.post(() -> {
            if (closed || status == 0 || RequestAuthResultListener.MESSAGE_AUTH_RESULT_NULL.equals(message)) return;
            LocationProblem failure = new LocationProblem("authenticationFailed", "mapAuthentication", status, "Baidu map authentication failed");
            location.recordMapFailure(failure);
            listener.onError(failure);
        });
        SDKInitializer.addAuthResultListener(authentication);
        try {
            if (!SDKInitializer.isInitialized()) SDKInitializer.initialize(application);
            SDKInitializer.setCoordType(system);
            if (SDKInitializer.getCoordType() != system) {
                throw new LocationProblem("configurationConflict", "map", "Baidu map rejected coordinate system");
            }
            surface = new MapView(context);
        } catch (RuntimeException | LinkageError failure) {
            SDKInitializer.removeAuthResultListener(authentication);
            if (failure instanceof LocationProblem) throw (LocationProblem) failure;
            LocationProblem problem = new LocationProblem(failure instanceof LinkageError ? "nativeDependencyUnavailable" : "providerFailed",
                    "mapInitialize", "Baidu map initialization failed");
            problem.initCause(failure);
            throw problem;
        }
        openMaps.add(this);
        surface.getMap().setOnMapStatusChangeListener(new BaiduMap.OnMapStatusChangeListener() {
            public void onMapStatusChangeStart(MapStatus status) {}
            public void onMapStatusChangeStart(MapStatus status, int reason) {
                if (!closed && reason == REASON_GESTURE) {
                    firstCenter = false;
                    listener.onCameraGesture();
                }
            }
            public void onMapStatusChange(MapStatus status) { if (!closed) listener.onCameraChanged(); }
            public void onMapStatusChangeFinish(MapStatus status) { if (!closed) listener.onCameraChanged(); }
        });
        surface.getMap().setOnMapClickListener(new BaiduMap.OnMapClickListener() {
            public void onMapClick(LatLng coordinate) { tapped(coordinate); }
            public void onMapPoiClick(MapPoi poi) { if (poi != null) tapped(poi.getPosition()); }
        });
    }

    private void tapped(LatLng coordinate) {
        if (closed || coordinate == null) return;
        GeoPoint point;
        try {
            point = new GeoPoint(coordinate.latitude, coordinate.longitude, location.coordinateSystem);
            location.requireSupportedPoint(point);
        } catch (IllegalArgumentException invalid) {
            listener.onError(new LocationProblem("invalidFix", "map", invalid.getMessage()));
            return;
        } catch (LocationProblem failure) {
            listener.onError(failure);
            return;
        }
        listener.onTap(point);
    }

    public View view() { return surface; }

    public enum LabelLanguage { CHINESE, ENGLISH }

    /** Requests translated basemap labels where the provider has local coverage. */
    public void setLabelLanguage(LabelLanguage language) {
        PuntiviaLocation.requireMain();
        java.util.Objects.requireNonNull(language);
        if (!closed) surface.getMap().setMapLanguage(language == LabelLanguage.ENGLISH
                ? com.baidu.mapapi.map.MapLanguage.ENGLISH : com.baidu.mapapi.map.MapLanguage.CHINESE);
    }

    public void setDarkAppearance(boolean dark) {
        PuntiviaLocation.requireMain();
        if (!closed) surface.getMap().setMapThemeMode(dark ? com.baidu.mapapi.map.BMThemeMode.MapThemeModeDark
                : com.baidu.mapapi.map.BMThemeMode.MapThemeModeDefault);
    }

    public void setZoomControlsVisible(boolean visible) {
        PuntiviaLocation.requireMain();
        if (!closed) surface.showZoomControls(visible);
    }

    public void setPoint(GeoPoint point, boolean center) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
        location.requireSupportedPoint(point);
        LatLng coordinate = new LatLng(point.latitude, point.longitude);
        if (marker == null) {
            marker = (Dot) surface.getMap().addOverlay(new DotOptions().center(coordinate).radius(dp(11)).color(0xffc45b27).zIndex(4));
        } else {
            marker.setCenter(coordinate);
        }
        if (center) {
            firstCenter = false;
            surface.getMap().setMapStatus(MapStatusUpdateFactory.newLatLng(coordinate));
        }
    }

    /** Updates the device layer independently of reference pins and map selections. */
    public void setLocationFix(LocationFix fix, boolean center) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
        location.requireSupportedPoint(fix.coordinate);
        LatLng point = new LatLng(fix.coordinate.latitude, fix.coordinate.longitude);
        BaiduMap map = surface.getMap();
        if (locationDot == null) {
            halo = (Dot) map.addOverlay(new DotOptions().center(point).radius(dp(9)).color(0xffffffff).zIndex(5));
            locationDot = (Dot) map.addOverlay(new DotOptions().center(point).radius(dp(6)).color(0xff126ab3).zIndex(6));
        } else {
            halo.setCenter(point);
            locationDot.setCenter(point);
        }
        if (fix.horizontalAccuracyMeters != null && fix.horizontalAccuracyMeters > 0) {
            int radius = Math.max(1, (int) Math.round(fix.horizontalAccuracyMeters));
            if (accuracy == null) accuracy = (Circle) map.addOverlay(new CircleOptions().center(point).radius(radius)
                    .fillColor(0x20126ab3).stroke(new Stroke(dp(1), 0x66126ab3)).zIndex(1));
            else { accuracy.setCenter(point); accuracy.setRadius(radius); }
        } else if (accuracy != null) { accuracy.remove(); accuracy = null; }
        if (center) {
            map.setMapStatus(firstCenter ? MapStatusUpdateFactory.newLatLngZoom(point, 16) : MapStatusUpdateFactory.newLatLng(point));
            firstCenter = false;
        }
    }

    private int dp(int value) { return Math.round(value * surface.getResources().getDisplayMetrics().density); }

    /** Looks up a supplied map coordinate independently of the location subscription. */
    public Subscription reverseGeocode(GeoPoint point, AddressListener listener) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "reverseGeocode", "Map is closed");
        location.requireSupportedPoint(point);
        java.util.Objects.requireNonNull(listener);
        AddressRequest request = null;
        try {
            request = new AddressRequest(addresses, listener);
            request.start(point);
            return request;
        } catch (RuntimeException cause) {
            if (request != null) request.close();
            LocationProblem problem = new LocationProblem("addressUnavailable", "reverseGeocode", "Address search failed");
            problem.initCause(cause);
            throw problem;
        }
    }

    public void clearPoint() {
        PuntiviaLocation.requireMain();
        if (marker != null) { marker.remove(); marker = null; }
    }

    /** Clockwise screen angle of geographic north, independent of device heading. */
    public float northAngle() {
        PuntiviaLocation.requireMain();
        if (closed) return 0;
        MapStatus status = surface.getMap().getMapStatus();
        return status == null ? 0 : -status.rotate;
    }

    public GeoPoint centerPoint() {
        PuntiviaLocation.requireMain();
        if (closed) return null;
        MapStatus status = surface.getMap().getMapStatus();
        if (status == null || status.target == null) return null;
        LatLng center = status.target;
        GeoPoint result = new GeoPoint(center.latitude, center.longitude, location.coordinateSystem);
        try { location.requireSupportedPoint(result); } catch (LocationProblem outside) { return null; }
        return result;
    }

    public void resetNorth() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        BaiduMap map = surface.getMap();
        map.setMapStatus(MapStatusUpdateFactory.newMapStatus(new MapStatus.Builder(map.getMapStatus()).rotate(0).build()));
    }

    public void clearLocation() {
        PuntiviaLocation.requireMain();
        if (closed || locationDot == null) return;
        locationDot.remove();
        halo.remove();
        if (accuracy != null) accuracy.remove();
        locationDot = halo = null;
        accuracy = null;
    }

    public void onResume() { if (!closed) surface.onResume(); }
    public void onPause() { if (!closed) surface.onPause(); }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        openMaps.remove(this);
        for (AddressRequest request : new ArrayList<>(addresses)) request.close();
        SDKInitializer.removeAuthResultListener(authentication);
        surface.getMap().setOnMapClickListener(null);
        surface.getMap().setOnMapStatusChangeListener(null);
        if (surface.getParent() instanceof ViewGroup) ((ViewGroup) surface.getParent()).removeView(surface);
        surface.onDestroy();
    }
}

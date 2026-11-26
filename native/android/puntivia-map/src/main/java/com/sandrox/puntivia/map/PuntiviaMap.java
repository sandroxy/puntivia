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
    }

    private static Subscription privacyBinding;
    private static final Set<PuntiviaMap> openMaps = Collections.newSetFromMap(new WeakHashMap<>());
    private final PuntiviaLocation location;
    private final Listener listener;
    private final MapView surface;
    private final RequestAuthResultListener authentication;
    private Dot marker;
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
            listener.onError(new LocationProblem("authenticationFailed", "mapAuthentication", status, "Baidu map authentication failed"));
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

    public void setPoint(GeoPoint point, boolean center) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
        location.requireSupportedPoint(point);
        LatLng coordinate = new LatLng(point.latitude, point.longitude);
        if (marker == null) {
            marker = (Dot) surface.getMap().addOverlay(new DotOptions().center(coordinate).radius(10).color(0xff176cc1));
        } else {
            marker.setCenter(coordinate);
        }
        if (center) surface.getMap().setMapStatus(MapStatusUpdateFactory.newLatLng(coordinate));
    }

    public void onResume() { if (!closed) surface.onResume(); }
    public void onPause() { if (!closed) surface.onPause(); }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        openMaps.remove(this);
        SDKInitializer.removeAuthResultListener(authentication);
        surface.getMap().setOnMapClickListener(null);
        if (surface.getParent() instanceof ViewGroup) ((ViewGroup) surface.getParent()).removeView(surface);
        surface.onDestroy();
    }
}

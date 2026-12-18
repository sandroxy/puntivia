package com.sandrox.puntivia.map;

import android.content.Context;
import android.graphics.Point;
import com.baidu.mapapi.map.Marker;
import com.baidu.mapapi.map.MarkerOptions;
import com.baidu.mapapi.map.BitmapDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import com.baidu.mapapi.RequestAuthResultListener;
import com.baidu.mapapi.SDKInitializer;
import com.baidu.mapapi.map.BaiduMap;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.Circle;
import com.baidu.mapapi.map.CircleOptions;
import com.baidu.mapapi.map.Stroke;
import com.sandrox.puntivia.location.LocationFix;
import com.baidu.mapapi.map.MapPoi;
import com.baidu.mapapi.map.MapStatusUpdate;
import com.baidu.mapapi.map.MapStatusUpdateFactory;
import com.baidu.mapapi.map.MapView;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.PuntiviaLocation;
import com.sandrox.puntivia.location.Subscription;

/** Owns one map surface. Creating a map does not request the device location. */
public final class PuntiviaMap implements Subscription {
    public enum SurfaceKind { STANDARD, TEXTURE }
    public static final class BasemapPlace {
        public final GeoPoint coordinate;
        public final String name, id;
        public final MapPoi.TrafficUGCType trafficEvent;
        BasemapPlace(GeoPoint coordinate, String name, String id, MapPoi.TrafficUGCType trafficEvent) {
            this.trafficEvent = trafficEvent;
            this.coordinate = coordinate;
            this.name = name == null || name.isEmpty() ? null : name;
            this.id = id == null || id.isEmpty() ? null : id;
        }
    }
    public interface Listener {
        void onTap(GeoPoint point);
        void onError(LocationProblem problem);
        default void onReady() {}
        default void onPlace(BasemapPlace place) { onTap(place.coordinate); }
        default void onObject(String identifier) {}
        default void onLongPress(GeoPoint point) {}
        default void onCameraGesture() {}
        default void onCameraChanged() {}
    }

    public interface AddressListener {
        void onAddress(String address);
        void onError(LocationProblem error);
    }

    public final MapObjects objects;
    public final MapLayers layers;
    public final MapRendering rendering;
    public final MapEvents events;
    private PuntiviaGeocoder geocoder;
    private final PuntiviaLocation location;
    private final Listener listener;
    private final MapSurface surface;
    private final RequestAuthResultListener authentication;
    private Marker marker;
    private GeoPoint selection;
    private BitmapDescriptor pinIcon;
    private Marker deviceMarker;
    private ImageView deviceMarkerView;
    private LatLng devicePosition;
    private Double deviceHeading;
    private BitmapDescriptor dotIcon;
    private float headingMapRotation;
    private BitmapDescriptor headingIcon;
    private Circle targetArea;
    private boolean ready;
    private boolean cameraGestureActive;
    private Circle accuracy;
    private boolean darkAppearance;

    private volatile boolean closed;

    public PuntiviaMap(Context context, PuntiviaLocation location, Listener listener) {
        this(context, location, listener, com.baidu.mapapi.map.BaiduMapOptions::new, SurfaceKind.STANDARD);
    }

    public PuntiviaMap(Context context, PuntiviaLocation location, Listener listener,
                       com.baidu.mapapi.map.BaiduMapOptions options, SurfaceKind surfaceKind) {
        this(context, location, listener, () -> java.util.Objects.requireNonNull(options), surfaceKind);
    }

    /** Creates camera options after the process coordinate system is initialized, before any view is attached. */
    public PuntiviaMap(Context context, PuntiviaLocation location, Listener listener, GeoPoint initialCenter, Float initialZoom) {
        this(context, location, listener, initialCenter, initialZoom, SurfaceKind.STANDARD);
    }

    /** Selects the native surface without deferring the initial camera until after the first frame. */
    public PuntiviaMap(Context context, PuntiviaLocation location, Listener listener, GeoPoint initialCenter,
                       Float initialZoom, SurfaceKind surfaceKind) {
        this(context, location, listener, () -> {
            if (initialCenter != null) location.requireSupportedPoint(initialCenter);
            if (initialZoom != null && (!Float.isFinite(initialZoom) || initialZoom < 4 || initialZoom > 22))
                throw new LocationProblem("invalidZoom", "camera", "Expected zoom between 4 and 22");
            com.baidu.mapapi.map.BaiduMapOptions options = new com.baidu.mapapi.map.BaiduMapOptions();
            if (initialCenter != null || initialZoom != null) {
                MapStatus.Builder status = new MapStatus.Builder();
                if (initialCenter != null) status.target(new LatLng(initialCenter.latitude, initialCenter.longitude));
                if (initialZoom != null) status.zoom(initialZoom);
                options.mapStatus(status.build());
            }
            return options;
        }, java.util.Objects.requireNonNull(surfaceKind));
    }

    private PuntiviaMap(Context context, PuntiviaLocation location, Listener listener,
                       java.util.function.Supplier<com.baidu.mapapi.map.BaiduMapOptions> options, SurfaceKind surfaceKind) {
        PuntiviaLocation.requireMain();
        location.requireConsent();
        if (!MapEngine.hasAccessKey(location)) throw new LocationProblem("missingKey", "configuration", "Missing Android Baidu AK");
        this.location = location;
        this.listener = java.util.Objects.requireNonNull(listener);
        Handler main = new Handler(Looper.getMainLooper());
        authentication = (status, message) -> main.post(() -> {
            if (closed || status == 0 || RequestAuthResultListener.MESSAGE_AUTH_RESULT_NULL.equals(message)) return;
            LocationProblem failure = new LocationProblem("authenticationFailed", "mapAuthentication", status, "Baidu map authentication failed");
            listener.onError(failure);
        });
        SDKInitializer.addAuthResultListener(authentication);
        try {
            MapEngine.prepare(context, location);
            surface = new MapSurface(context, options.get(), java.util.Objects.requireNonNull(surfaceKind));
        } catch (RuntimeException | LinkageError failure) {
            SDKInitializer.removeAuthResultListener(authentication);
            if (failure instanceof LocationProblem) throw (LocationProblem) failure;
            LocationProblem problem = new LocationProblem(failure instanceof LinkageError ? "nativeDependencyUnavailable" : "providerFailed",
                    "mapInitialize", "Baidu map initialization failed");
            problem.initCause(failure);
            throw problem;
        }
        objects = new MapObjects(this, location, surface);
        layers = new MapLayers(this, surface);
        rendering = new MapRendering(this, surface);
        events = new MapEvents(this, surface.getMap());
        MapEngine.users.add(this);
        surface.getMap().setOnMapStatusChangeListener(new BaiduMap.OnMapStatusChangeListener() {
            public void onMapStatusChangeStart(MapStatus status) { events.camera(MapEvents.Phase.START, status, null); }
            public void onMapStatusChangeStart(MapStatus status, int reason) {
                cameraGestureActive = reason == REASON_GESTURE;
                events.camera(MapEvents.Phase.START, status, reason);
                if (!closed && reason == REASON_GESTURE) listener.onCameraGesture();
            }
            public void onMapStatusChange(MapStatus status) {
                if (!closed) cameraChanged(status);
                events.camera(MapEvents.Phase.CHANGE, status, null);
            }
            public void onMapStatusChangeFinish(MapStatus status) {
                cameraGestureActive = false;
                if (!closed) cameraChanged(status);
                events.camera(MapEvents.Phase.FINISH, status, null);
            }
        });
        surface.getMap().setOnMapLoadedCallback(() -> { if (!closed) { ready = true; listener.onReady(); } });
        surface.getMap().setOnMapLongClickListener(coordinate -> dispatchPoint(coordinate, true));
        surface.getMap().setOnMarkerClickListener(pin -> {
            if (objectClicked(pin)) return true;
            if (pin != marker || selection == null) return false;
            listener.onTap(selection);
            return true;
        });
        surface.getMap().setOnCircleClickListener(this::objectClicked);
        surface.getMap().setOnArcClickListener(this::objectClicked);
        surface.getMap().setOnTextClickListener(this::objectClicked);
        surface.getMap().setOnGroundOverlayClickListener(this::objectClicked);
        surface.getMap().setOnPrismClickListener(this::objectClicked);
        surface.getMap().setOnPolygonClickListener(this::objectClicked);
        surface.getMap().setOnPolylineClickListener(this::objectClicked);
        surface.getMap().setOnMapClickListener(new BaiduMap.OnMapClickListener() {
            public void onMapClick(LatLng coordinate) { dispatchPoint(coordinate, false); }
            public void onMapPoiClick(MapPoi poi) {
                if (closed || poi == null || poi.getPosition() == null) return;
                LatLng position = poi.getPosition();
                try { listener.onPlace(new BasemapPlace(location.mapPoint(position.latitude, position.longitude), poi.getName(), poi.getUid(), poi.getTrafficUGCType())); }
                catch (LocationProblem error) { listener.onError(error); }
            }
        });
    }

    private boolean objectClicked(com.baidu.mapapi.map.Overlay object) {
        String id = objects.id(object);
        if (closed || id == null) return false;
        listener.onObject(id);
        return true;
    }

    private void dispatchPoint(LatLng coordinate, boolean longPress) {
        if (closed || coordinate == null) return;
        GeoPoint point;
        try {
            point = location.mapPoint(coordinate.latitude, coordinate.longitude);
        } catch (IllegalArgumentException invalid) {
            listener.onError(new LocationProblem("invalidFix", "map", invalid.getMessage()));
            return;
        } catch (LocationProblem failure) {
            listener.onError(failure);
            return;
        }
        if (longPress) listener.onLongPress(point); else listener.onTap(point);
    }

    /** Fits host points to the laid-out view. Padding is in density-independent pixels. */
    public void fit(java.util.List<GeoPoint> points, int paddingDp) {
        requireOpen();
        if (paddingDp < 0) throw new IllegalArgumentException("Invalid map bounds");
        int padding = dp(paddingDp);
        fit(points, new android.graphics.Rect(padding,padding,padding,padding));
    }
    /** Fits inside an unobscured viewport. Each Rect edge is an inset in native pixels, not a coordinate. */
    public void fit(java.util.List<GeoPoint> points, android.graphics.Rect insets) {
        requireOpen();
        if (points == null || points.isEmpty() || insets == null || Math.min(Math.min(insets.left,insets.top),Math.min(insets.right,insets.bottom)) < 0)
            throw new IllegalArgumentException("Invalid map bounds");
        com.baidu.mapapi.model.LatLngBounds.Builder bounds = new com.baidu.mapapi.model.LatLngBounds.Builder();
        for (GeoPoint point : points) {
            location.requireSupportedPoint(point);
            bounds.include(new LatLng(point.latitude, point.longitude));
        }
        if ((long)surface.view.getWidth() <= (long)insets.left + insets.right || (long)surface.view.getHeight() <= (long)insets.top + insets.bottom)
            throw new LocationProblem("invalidViewport", "map", "Map has insufficient visible area");
        updateCamera(MapStatusUpdateFactory.newLatLngBounds(bounds.build(),
                insets.left, insets.top, insets.right, insets.bottom), 0);
    }

    /** Actual camera zoom after the supplier has applied its bounds and constraints. */
    public float zoomLevel() { requireOpen(); return surface.getMap().getMapStatus().zoom; }

    public View view() { return surface.view; }

    /** Call before any map or search is initialized. The key is process-wide and is never recorded in diagnostics. */
    public static void configureAccessKey(PuntiviaLocation runtime, String key) { MapEngine.configureAccessKey(runtime, key); }

    public GeoPoint coordinateAt(Point screenPoint) {
        requireOpen();
        java.util.Objects.requireNonNull(screenPoint);
        com.baidu.mapapi.map.Projection projection = surface.getMap().getProjection();
        LatLng point = projection == null ? null : projection.fromScreenLocation(screenPoint);
        if (point == null) throw new LocationProblem("projectionUnavailable", "map", "No coordinate at the supplied screen point");
        return location.mapPoint(point.latitude, point.longitude);
    }

    public MapStatus cameraStatus() { requireOpen(); return surface.getMap().getMapStatus(); }

    /** The SDK status uses the process coordinate system. Duration is in milliseconds; zero applies immediately. */
    public void cameraStatus(MapStatus status, int durationMs) {
        requireOpen();
        if (durationMs < 0) throw new IllegalArgumentException("Expected a nonnegative duration");
        if (status == null) throw new IllegalArgumentException("A camera status is required");
        if (status.target != null) location.mapPoint(status.target.latitude, status.target.longitude);
        updateCamera(MapStatusUpdateFactory.newMapStatus(status), durationMs);
    }

    private void updateCamera(MapStatusUpdate update, int durationMs) {
        // In Baidu 9.0.0 a direct set during a fling can leave the next pinch unrecognized.
        // A zero-duration transition takes over the gesture without adding a visible animation.
        BaiduMap map = surface.getMap();
        if (durationMs > 0 || cameraGestureActive) map.animateMapStatus(update, durationMs);
        else map.setMapStatus(update);
    }

    public void viewportPadding(int left, int top, int right, int bottom) {
        requireOpen();
        if (Math.min(Math.min(left, top), Math.min(right, bottom)) < 0) throw new IllegalArgumentException("Expected nonnegative insets");
        surface.getMap().setViewPadding(left, top, right, bottom);
    }

    public void cameraBounds(com.baidu.mapapi.model.LatLngBounds bounds) {
        requireOpen(); surface.getMap().setMapStatusLimits(java.util.Objects.requireNonNull(bounds));
    }

    public void zoomRange(float minimum, float maximum) {
        requireOpen();
        if (!Float.isFinite(minimum) || !Float.isFinite(maximum) || minimum > maximum) throw new IllegalArgumentException("Invalid zoom range");
        surface.getMap().setMaxAndMinZoomLevel(maximum, minimum);
    }

    public Subscription snapshot(android.graphics.Rect region, java.util.function.Consumer<android.graphics.Bitmap> callback) {
        requireOpen();
        java.util.Objects.requireNonNull(callback);
        java.util.concurrent.atomic.AtomicBoolean active = new java.util.concurrent.atomic.AtomicBoolean(true);
        BaiduMap.SnapshotReadyCallback ready = bitmap -> {
            if (active.getAndSet(false) && !closed) callback.accept(bitmap);
        };
        if (region == null) surface.getMap().snapshot(ready); else surface.getMap().snapshotScope(region, ready);
        return () -> active.set(false);
    }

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
        if (closed) return;
        surface.getMap().setMapThemeMode(dark ? com.baidu.mapapi.map.BMThemeMode.MapThemeModeDark
                : com.baidu.mapapi.map.BMThemeMode.MapThemeModeDefault);
        if (darkAppearance == dark) return;
        darkAppearance = dark;
        if (accuracy != null) {
            accuracy.setStroke(accuracyStroke());
            accuracy.setFillColor(accuracyFill());
        }
    }

    // Keep the geographic boundary distinct from the warm device marker even at street scale.
    private Stroke accuracyStroke() { return new Stroke(dp(1), darkAppearance ? 0xad92d7f0 : 0xad235f85); }
    private int accuracyFill() { return darkAppearance ? 0x0ea1d5f2 : 0x0e6699bd; }

    /** Insets the supplier logo and scale above an overlay, in map-view pixels. */
    public void positionControlsAbove(int bottomPixels) {
        PuntiviaLocation.requireMain();
        if (!closed && bottomPixels >= 0 && bottomPixels != controlInset) {
            controlInset = bottomPixels;
            surface.view.setPadding(dp(14), 0, 0, bottomPixels);
            // MapView stores these insets without scheduling a layout for its scale or logo.
            surface.view.requestLayout();
        }
    }
    private int controlInset = -1;

    public void setZoomControlsVisible(boolean visible) {
        PuntiviaLocation.requireMain();
        if (!closed) surface.showZoomControls(visible);
    }

    public void setPoint(GeoPoint point, boolean center) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
        location.requireSupportedPoint(point);
        LatLng coordinate = new LatLng(point.latitude, point.longitude);
        selection = point;
        if (marker == null) {
            pinIcon = MapSymbols.selection(surface.view.getContext());
            marker = (Marker) surface.getMap().addOverlay(new MarkerOptions().position(coordinate)
                    .icon(pinIcon).anchor(0.5f, 1).zIndex(12));
        } else marker.setPosition(coordinate);
        if (center) updateCamera(MapStatusUpdateFactory.newLatLng(coordinate), 0);
    }

    /** Updates the device layer independently of reference pins and map selections. */
    public void setLocationFix(LocationFix fix, boolean center) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
        setDevicePoint(fix.coordinate, fix.horizontalAccuracyMeters, center);
    }

    /** A host can render a position obtained elsewhere without creating a location subscription. */
    public void setDevicePoint(GeoPoint coordinate, Double accuracyMeters, boolean center) {
        requireOpen();
        location.requireSupportedPoint(coordinate);
        if (accuracyMeters != null && (!Double.isFinite(accuracyMeters) || accuracyMeters < 0))
            throw new LocationProblem("invalidAccuracy", "map", "Accuracy must be finite and nonnegative");
        LatLng point = new LatLng(coordinate.latitude, coordinate.longitude);
        BaiduMap map = surface.getMap();
        boolean first = devicePosition == null;
        boolean moved = first || devicePosition.latitude != point.latitude
                || devicePosition.longitude != point.longitude;
        devicePosition = point;
        if (first || (deviceMarkerView == null && deviceMarker == null)) {
            showDeviceMarker();
        } else if (moved && deviceMarker != null) {
            deviceMarker.setPosition(point);
        }
        if (accuracyMeters != null && accuracyMeters > 0) {
            int radius = Math.max(1, (int) Math.round(accuracyMeters));
            if (accuracy == null) accuracy = (Circle) map.addOverlay(new CircleOptions().center(point).radius(radius)
                    .fillColor(accuracyFill()).stroke(accuracyStroke()).zIndex(1));
            else {
                if (moved) accuracy.setCenter(point);
                if (accuracy.getRadius() != radius) accuracy.setRadius(radius);
            }
        } else if (accuracy != null) { accuracy.remove(); accuracy = null; }
        if (center) updateCamera(MapStatusUpdateFactory.newLatLng(point), 0);
    }

    /** Returns coordinates in this view's pixels for host overlays and accessibility. */
    public Point screenPosition(GeoPoint point) {
        requireOpen();
        location.requireSupportedPoint(point);
        com.baidu.mapapi.map.Projection projection = surface.getMap().getProjection();
        return projection == null ? null : projection.toScreenLocation(new LatLng(point.latitude, point.longitude));
    }

    /**
     * Transfer the device symbol to a dedicated, host-positioned overlay. The host
     * centres the view at screenPosition and owns its visibility. The map owns its
     * image and rotation, and still draws accuracy geographically. Pass null to
     * restore the geographic marker. Clearing a fix empties the view until the next fix.
     */
    public void setDeviceMarkerView(ImageView view) {
        requireOpen();
        if (deviceMarkerView == view) return;
        clearDeviceMarker();
        deviceMarkerView = view;
        if (devicePosition != null) showDeviceMarker();
        else if (view != null) {
            view.setImageDrawable(null);
            view.setRotation(0);
        }
    }

    private void showDeviceMarker() {
        headingMapRotation = -northAngle();
        if (deviceMarkerView != null) {
            updateDeviceMarker(true);
        } else {
            // Above passive geometry, below edit handles and selected pins.
            deviceMarker = (Marker) surface.getMap().addOverlay(new MarkerOptions()
                    .position(devicePosition).icon(deviceIcon()).anchor(.5f, .5f)
                    .flat(false).clickable(false).rotate(deviceRotation()).zIndex(10));
        }
    }

    private void clearDeviceMarker() {
        if (deviceMarker != null) deviceMarker.remove();
        deviceMarker = null;
        if (deviceMarkerView != null) {
            deviceMarkerView.setImageDrawable(null);
            deviceMarkerView.setRotation(0);
        }
    }

    private BitmapDescriptor deviceIcon() {
        if (deviceHeading == null) {
            if (dotIcon == null) dotIcon = MapSymbols.device(surface.view.getContext(), false);
            return dotIcon;
        }
        if (headingIcon == null) headingIcon = MapSymbols.device(surface.view.getContext(), true);
        return headingIcon;
    }

    private float deviceRotation() {
        // Baidu rotates marker images counterclockwise. Device bearings are clockwise from north.
        return deviceHeading == null ? 0 : headingMapRotation - deviceHeading.floatValue();
    }

    private void cameraChanged(MapStatus status) {
        if (status != null && headingMapRotation != status.rotate) {
            headingMapRotation = status.rotate;
            if (deviceHeading != null) updateDeviceMarker(false);
        }
        listener.onCameraChanged();
    }

    /** Pass null to hide the orientation tip. Bearing is clockwise from geographic north. */
    public void setDeviceHeading(Double bearing) {
        requireOpen();
        if (bearing != null && (!Double.isFinite(bearing) || bearing < 0 || bearing >= 360))
            throw new LocationProblem("invalidHeading", "map", "Bearing must be in [0, 360)");
        if (java.util.Objects.equals(deviceHeading, bearing)) return;
        boolean changeIcon = deviceHeading == null || bearing == null;
        deviceHeading = bearing;
        updateDeviceMarker(changeIcon);
    }

    private void updateDeviceMarker(boolean changeIcon) {
        if (devicePosition == null) return;
        if (deviceMarkerView != null) {
            if (changeIcon) deviceMarkerView.setImageBitmap(deviceIcon().getBitmap());
            deviceMarkerView.setRotation(-deviceRotation());
        } else if (deviceMarker != null) {
            if (changeIcon) deviceMarker.setIcon(deviceIcon());
            deviceMarker.setRotate(deviceRotation());
        }
    }

    public enum Basemap { STANDARD, SATELLITE, BLANK }

    public boolean isReady() { PuntiviaLocation.requireMain(); return ready && !closed; }

    public void setBasemap(Basemap type) {
        requireOpen();
        switch (java.util.Objects.requireNonNull(type)) {
            case STANDARD: surface.getMap().setMapType(BaiduMap.MAP_TYPE_NORMAL); break;
            case SATELLITE: surface.getMap().setMapType(BaiduMap.MAP_TYPE_SATELLITE); break;
            case BLANK: surface.getMap().setMapType(BaiduMap.MAP_TYPE_NONE); break;
        }
    }

    /** Places the target at a view-local pixel. Changing a sheet later does not move the camera. */
    public void moveCamera(GeoPoint target, Float zoom, Point anchor, boolean animated) {
        requireOpen();
        location.requireSupportedPoint(target);
        if (zoom != null && (!Float.isFinite(zoom) || zoom < 4 || zoom > 22))
            throw new LocationProblem("invalidZoom", "camera", "Zoom must be between 4 and 22");
        BaiduMap map = surface.getMap();
        MapStatus.Builder status = new MapStatus.Builder(map.getMapStatus()).target(new LatLng(target.latitude, target.longitude));
        if (zoom != null) status.zoom(zoom);
        if (anchor != null) status.targetScreen(anchor);
        else if (surface.view.getWidth() > 0) status.targetScreen(new Point(surface.view.getWidth() / 2, surface.view.getHeight() / 2));

        updateCamera(MapStatusUpdateFactory.newMapStatus(status.build()), animated ? 300 : 0);
    }

    public void setTargetArea(GeoPoint center, double radiusMeters) {
        requireOpen();
        location.requireSupportedPoint(center);
        if (!Double.isFinite(radiusMeters) || radiusMeters < 1 || radiusMeters > Integer.MAX_VALUE)
            throw new LocationProblem("invalidRadius", "map", "Radius must be 1 to 2147483647 metres");
        LatLng position = new LatLng(center.latitude, center.longitude);
        int radius = (int)Math.round(radiusMeters);
        if (targetArea == null) targetArea = (Circle)surface.getMap().addOverlay(new CircleOptions().center(position)
                .radius(radius).fillColor(0x2032634e).stroke(new Stroke(dp(2), 0xbb32634e)).zIndex(0));
        else { targetArea.setCenter(position); targetArea.setRadius(radius); }
    }

    public void clearTargetArea() {
        requireOpen();
        if (targetArea != null) { targetArea.remove(); targetArea = null; }
    }

    void requireOpen() {
        PuntiviaLocation.requireMain();
        requireRenderingAccess();
    }
    void requireRenderingAccess() {
        if (closed) throw new LocationProblem("mapClosed", "map", "Map is closed");
    }

    private int dp(int value) { return Math.round(value * surface.view.getResources().getDisplayMetrics().density); }

    /** Looks up a supplied map coordinate independently of the location subscription. */
    public Subscription reverseGeocode(GeoPoint point, AddressListener listener) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "reverseGeocode", "Map is closed");
        java.util.Objects.requireNonNull(listener);
        return lookupAddress(point, new PuntiviaGeocoder.Listener() {
            public void onAddress(PlaceAddress value) { listener.onAddress(value.formatted); }
            public void onError(LocationProblem problem) { listener.onError(problem); }
        });
    }

    /** Looks up the structured address and nearby places for this point on the map. */
    public Subscription lookupAddress(GeoPoint point, PuntiviaGeocoder.Listener listener) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("mapClosed", "reverseGeocode", "Map is closed");
        if (geocoder == null) geocoder = new PuntiviaGeocoder(surface.view.getContext(), location);
        return geocoder.lookup(point, listener);
    }

    public void clearPoint() {
        PuntiviaLocation.requireMain();
        selection = null;
        if (marker != null) { marker.remove(); marker = null; }
        if (pinIcon != null) { pinIcon.recycle(); pinIcon = null; }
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
        try { return location.mapPoint(center.latitude, center.longitude); } catch (LocationProblem outside) { return null; }
    }

    public void resetNorth() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        BaiduMap map = surface.getMap();
        updateCamera(MapStatusUpdateFactory.newMapStatus(new MapStatus.Builder(map.getMapStatus()).rotate(0).build()), 0);
    }

    public void clearLocation() {
        PuntiviaLocation.requireMain();
        if (closed)
            return;
        removeDevice();
    }

    private void removeDevice() {
        devicePosition = null;
        deviceHeading = null;
        clearDeviceMarker();
        if (accuracy != null) accuracy.remove();
        accuracy = null;
    }

    public void onResume() { if (!closed) surface.onResume(); }
    public void onPause() {
        cameraGestureActive = false;
        if (!closed) surface.onPause();
    }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        MapEngine.users.remove(this);
        events.close();
        rendering.dispose();
        objects.dispose();
        surface.getMap().setOnCircleClickListener(null);
        surface.getMap().setOnArcClickListener(null);
        surface.getMap().setOnTextClickListener(null);
        surface.getMap().setOnGroundOverlayClickListener(null);
        surface.getMap().setOnPrismClickListener(null);
        surface.getMap().setOnPolygonClickListener(null);
        surface.getMap().setOnPolylineClickListener(null);
        if (geocoder != null) geocoder.close();
        SDKInitializer.removeAuthResultListener(authentication);
        removeDevice();
        deviceMarkerView = null;
        if (dotIcon != null) dotIcon.recycle();
        if (headingIcon != null)
            headingIcon.recycle();
        clearPoint();
        surface.getMap().setOnMarkerClickListener(null);
        surface.getMap().setOnMapLoadedCallback(null);
        surface.getMap().setOnMapLongClickListener(null);
        surface.getMap().setOnMapClickListener(null);
        surface.getMap().setOnMapStatusChangeListener(null);
        if (surface.view.getParent() instanceof ViewGroup) ((ViewGroup) surface.view.getParent()).removeView(surface.view);
        try {
            surface.onDestroy();
        } finally {
            OfflineMaps.releaseIfUnused();
        }
    }
}

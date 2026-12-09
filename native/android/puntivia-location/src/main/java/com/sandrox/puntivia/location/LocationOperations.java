package com.sandrox.puntivia.location;

import android.app.Notification;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.webkit.WebView;
import com.baidu.location.BDLocation;
import com.baidu.location.BDNotifyListener;
import com.baidu.location.LocationClient;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/** Services of the active client. Stops, restarts and consent withdrawal release all client-bound resources. */
public final class LocationOperations {
    public static final class StoredPosition {
        public final GeoPoint coordinate;
        public final Long sampledAtMs;
        public final long readAtMs;
        public final Double horizontalAccuracyMeters;
        public final LocationDetails.Source source;
        private StoredPosition(LocationFix fix, long readAt) {
            coordinate = fix.coordinate;
            sampledAtMs = fix.sampledAtMs;
            readAtMs = readAt;
            horizontalAccuracyMeters = fix.horizontalAccuracyMeters;
            source = fix.details.source;
        }
    }
    public static final class Hotspot {
        public final String identifier;
        public final int providerState;
        public final long receivedAtMs;
        Hotspot(String identifier, int state, long received) {
            this.identifier = identifier;
            providerState = state;
            receivedAtMs = received;
        }
    }
    private final PuntiviaLocation runtime;
    private final Set<Subscription> resources = new LinkedHashSet<>();
    private final Set<Consumer<Hotspot>> hotspotObservers = new LinkedHashSet<>();
    private Subscription background, assistant;
    LocationOperations(PuntiviaLocation owner) { runtime = owner; }

    /** Provider coverage for the supplied coordinate, independent of the host's map profile. */
    public boolean covers(GeoPoint point) {
        runtime.requireCoordinateTools();
        String conversion = point.coordinateSystem == CoordinateSystem.BD09LL ? BDLocation.BDLOCATION_BD09LL_TO_GCJ02
                : point.coordinateSystem == CoordinateSystem.WGS84 ? BDLocation.BDLOCATION_WGS84_TO_GCJ02 : "gcj02";
        return LocationClient.judgePtIsInChina(point.longitude, point.latitude, conversion);
    }

    /** Baidu's degree conversions. WGS-84 is a source only. */
    public GeoPoint convert(GeoPoint point, CoordinateSystem target) {
        runtime.requireCoordinateTools();
        Objects.requireNonNull(target);
        if (point.coordinateSystem == target) return point;
        if (target == CoordinateSystem.WGS84)
            throw new LocationProblem("unsupportedConversion", "coordinate", "The provider cannot return WGS-84");
        BDLocation value = input(point.latitude, point.longitude);
        if (point.coordinateSystem == CoordinateSystem.WGS84)
            value = LocationClient.getBDLocationInCoorType(value, BDLocation.BDLOCATION_WGS84_TO_GCJ02);
        if (target == CoordinateSystem.BD09LL)
            value = LocationClient.getBDLocationInCoorType(value, BDLocation.BDLOCATION_GCJ02_TO_BD09LL);
        else if (point.coordinateSystem == CoordinateSystem.BD09LL)
            value = LocationClient.getBDLocationInCoorType(value, BDLocation.BDLOCATION_BD09LL_TO_GCJ02);
        return new GeoPoint(value.getLatitude(), value.getLongitude(), target);
    }

    /** Baidu Mercator values are metres and cannot be supplied to APIs accepting GeoPoint. */
    public static final class MercatorPoint {
        public final double easting, northing;
        public MercatorPoint(double easting, double northing) {
            if (!Double.isFinite(easting) || !Double.isFinite(northing)) throw new IllegalArgumentException("Expected finite metres");
            this.easting = easting;
            this.northing = northing;
        }
    }

    public MercatorPoint project(GeoPoint point) {
        GeoPoint gcj = convert(point, CoordinateSystem.GCJ02);
        BDLocation value = LocationClient.getBDLocationInCoorType(input(gcj.latitude, gcj.longitude), BDLocation.BDLOCATION_GCJ02_TO_BD09);
        return new MercatorPoint(value.getLongitude(), value.getLatitude());
    }
    public GeoPoint unproject(MercatorPoint point) {
        runtime.requireCoordinateTools();
        BDLocation value = LocationClient.getBDLocationInCoorType(input(point.northing, point.easting), BDLocation.BDLOCATION_BD09_TO_GCJ02);
        return new GeoPoint(value.getLatitude(), value.getLongitude(), CoordinateSystem.GCJ02);
    }
    private static BDLocation input(double latitude, double longitude) {
        BDLocation value = new BDLocation();
        value.setLatitude(latitude);
        value.setLongitude(longitude);
        return value;
    }

    public String sdkVersion() { return runtime.sdkVersion(); }
    /** Reports Baidu's asynchronous startup state. A captured configuration alone does not mean the client is ready. */
    public boolean isClientStarted() { return runtime.activeClient().isStarted(); }
    /** Triggers the active provider. The return code describes submission; samples arrive on existing subscriptions. */
    public int requestLocation() { return runtime.activeClient().requestLocation(); }
    /** Returns Baidu's immediate request code. An offline fix is identified by the subsequent callback's source. */
    @SuppressWarnings("deprecation")
    public int requestOffline() { return runtime.activeClient().requestOfflineLocation(); }
    public StoredPosition readLastPosition() {
        BDLocation location = runtime.activeClient().getLastKnownLocation();
        long readAt = System.currentTimeMillis();
        return location == null ? null : new StoredPosition(runtime.decode(location, readAt), readAt);
    }

    public Subscription observeHotspot(Consumer<Hotspot> observer) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        hotspotObservers.add(Objects.requireNonNull(observer));
        return () -> { PuntiviaLocation.requireMain(); hotspotObservers.remove(observer); };
    }
    public boolean requestHotspot() { return runtime.activeClient().requestHotSpotState(); }
    void hotspot(String identifier, int state, long receivedAt) {
        Hotspot value = new Hotspot(identifier, state, receivedAt);
        for (Consumer<Hotspot> observer : new ArrayList<>(hotspotObservers)) observer.accept(value);
    }
    void revoke() { hotspotObservers.clear(); }

    /** The host starts in foreground and supplies a visible notification with its own channel. */
    public Subscription startBackground(int notificationId, Notification notification) {
        LocationClient client = runtime.activeWatchClient();
        if (notificationId <= 0 || notification == null) throw new IllegalArgumentException("A notification and positive ID are required");
        if (background != null) throw new LocationProblem("alreadyActive", "background", "Background delivery is already active");
        client.enableLocInForeground(notificationId, notification);
        background = bind(() -> { background = null; client.disableLocInForeground(true); });
        return background;
    }

    /** Binds the host's trusted WebView. The host owns navigation and per-origin permissions. */
    public Subscription bindAssistant(WebView view) {
        LocationClient client = runtime.activeClient();
        if (assistant != null) throw new LocationProblem("alreadyActive", "assistant", "A WebView is already bound");
        client.enableAssistantLocation(Objects.requireNonNull(view));
        assistant = bind(() -> { assistant = null; client.disableAssistantLocation(); });
        return assistant;
    }

    /** Android's proximity reminder has a separate lifecycle from geographic fence monitoring. */
    public Subscription remind(GeoPoint center, float radiusMeters, Consumer<Double> distanceMeters) {
        Objects.requireNonNull(distanceMeters);
        return openReminder(center, radiusMeters, event -> distanceMeters.accept(event.distanceMeters));
    }

    public static final class ReminderEvent {
        public final BDLocation location;
        public final double distanceMeters;
        public final long receivedAtMs;

        private ReminderEvent(BDLocation location, float distance, long received) {
            this.location = BaiduLocationSnapshot.copy(location);
            distanceMeters = distance;
            receivedAtMs = received;
        }
    }

    /** Main-thread handle. Updating the target rearms Baidu's limited reminder count. */
    public final class Reminder implements Subscription {
        private final LocationClient client;
        private final BDNotifyListener listener;
        private boolean closed;

        private Reminder(GeoPoint center, float radiusMeters, Consumer<ReminderEvent> observer) {
            client = runtime.activeClient();
            listener = new BDNotifyListener() {
                @Override public void onNotify(BDLocation location, float distance) {
                    ReminderEvent event = new ReminderEvent(location, distance, System.currentTimeMillis());
                    runtime.onMain(() -> { if (!closed) observer.accept(event); });
                }
            };
            update(center, radiusMeters);
            client.registerNotify(listener);
            resources.add(this);
        }

        public void update(GeoPoint center, float radiusMeters) {
            runtime.requireSupportedPoint(center);
            if (closed) throw new LocationProblem("closed", "reminder", "The reminder is closed");
            if (!Float.isFinite(radiusMeters) || radiusMeters <= 0) throw new IllegalArgumentException("A positive radius is required");
            listener.SetNotifyLocation(center.latitude, center.longitude, radiusMeters, center.coordinateSystem.identifier);
        }

        @Override public void close() {
            PuntiviaLocation.requireMain();
            if (closed) return;
            closed = true;
            resources.remove(this);
            client.removeNotifyEvent(listener);
        }
    }

    public Reminder openReminder(GeoPoint center, float radiusMeters, Consumer<ReminderEvent> observer) {
        return new Reminder(center, radiusMeters, Objects.requireNonNull(observer));
    }

    public static Intent wifiSettings() {
        return new Intent(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS);
    }
    private Subscription bind(Runnable close) {
        Subscription handle = new Subscription() {
            public void close() {
                PuntiviaLocation.requireMain();
                if (resources.remove(this)) close.run();
            }
        };
        resources.add(handle);
        return handle;
    }
    void stop() { for (Subscription handle : new ArrayList<>(resources)) handle.close(); }
}

package com.sandrox.puntivia.location;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Parcel;
import com.baidu.geofence.GeoFence;
import com.baidu.geofence.GeoFenceClient;
import com.baidu.geofence.model.DPoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/** Owns a foreground fence-monitoring session. A single POI query may create multiple fences. */
public final class GeofenceMonitor implements Subscription {
    public enum Stage { CREATED, STATE, FAILED }
    public enum Actions {
        ENTER(GeoFenceClient.GEOFENCE_IN), EXIT(GeoFenceClient.GEOFENCE_OUT), STAY(GeoFenceClient.GEOFENCE_STAYED),
        ENTER_EXIT(GeoFenceClient.GEOFENCE_IN_OUT), ENTER_STAY(GeoFenceClient.GEOFENCE_IN_STAYED),
        EXIT_STAY(GeoFenceClient.GEOFENCE_OUT_STAYED), ALL(GeoFenceClient.GEOFENCE_IN_OUT_STAYED);
        private final int nativeValue;
        Actions(int value) { nativeValue = value; }
    }
    public static final class Fence {
        /** Detached SDK object, including geometry, POI metadata and triggering location when available. */
        public final GeoFence providerValue;
        public final String id, requestId, label;
        public final int providerType, providerStatus;
        private Fence(GeoFence value, String label) {
            Parcel parcel = Parcel.obtain();
            try {
                value.writeToParcel(parcel, 0);
                parcel.setDataPosition(0);
                providerValue = GeoFence.CREATOR.createFromParcel(parcel);
            } finally {
                parcel.recycle();
            }
            id = value.getFenceId();
            requestId = value.getCustomId();
            this.label = label;
            providerType = value.getType();
            providerStatus = value.getStatus();
        }
    }
    public static final class Event {
        public final Fence fence;
        public final Stage stage;
        public final String requestId, fenceId, label;
        public final Integer providerStatus;
        /** Native failure code; successful location types remain in the fence's BDLocation. */
        public final Integer errorCode;
        public final long receivedAtMs;
        private Event(Stage stage, String requestId, String fenceId, String label, Integer status, Integer error, long received, GeoFence nativeFence) {
            fence = nativeFence == null ? null : new Fence(nativeFence, label);
            this.stage = stage;
            this.requestId = requestId;
            this.fenceId = fenceId;
            this.label = label;
            providerStatus = status;
            errorCode = error;
            receivedAtMs = received;
        }
    }
    private final PuntiviaLocation runtime;
    private final Context context;
    private final Consumer<Event> listener;
    private final GeoFenceClient client;
    private final Map<String, String> labels = new HashMap<>();
    private final Subscription withdrawal;
    private boolean closed;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (closed || !intent.hasExtra(GeoFence.BUNDLE_KEY_FENCESTATUS)) return;
            String request = intent.getStringExtra(GeoFence.BUNDLE_KEY_CUSTOMID);
            String id = intent.getStringExtra(GeoFence.BUNDLE_KEY_FENCEID);
            int status = intent.getIntExtra(GeoFence.BUNDLE_KEY_FENCESTATUS, GeoFence.STATUS_UNKNOWN);
            // The SDK also puts successful BDLocation types (for example 161) in this extra.
            Integer error = status == GeoFence.STATUS_LOCFAIL && intent.hasExtra(GeoFence.BUNDLE_KEY_LOCERRORCODE)
                    ? intent.getIntExtra(GeoFence.BUNDLE_KEY_LOCERRORCODE, 0) : null;
            if (status != GeoFence.STATUS_LOCFAIL && find(id) == null) return;
            listener.accept(new Event(status == GeoFence.STATUS_LOCFAIL ? Stage.FAILED : Stage.STATE,
                    request, id, labels.get(request), status, error, System.currentTimeMillis(),
                    intent.getParcelableExtra(GeoFence.BUNDLE_KEY_FENCE)));
        }
    };

    GeofenceMonitor(PuntiviaLocation runtime, Context context, Consumer<Event> listener) {
        this.runtime = runtime;
        this.context = context;
        this.listener = Objects.requireNonNull(listener);
        runtime.requireCoordinateTools();
        if (!runtime.hasAccessKey()) throw new LocationProblem("missingAK", "geofence", "A host location credential is required");
        if (!runtime.hasForegroundPermission()) throw new LocationProblem("permissionDenied", "geofence", "Location permission is required");
        client = new GeoFenceClient(context);
        String action = context.getPackageName() + ".puntivia.fence." + UUID.randomUUID();
        client.createPendingIntent(action);
        client.setGeoFenceListener((fences, code, request) -> {
            long received = System.currentTimeMillis();
            List<GeoFence> added = fences == null ? Collections.emptyList() : new ArrayList<>(fences);
            runtime.onMain(() -> created(added, code, request, received));
        });
        IntentFilter filter = new IntentFilter(action);
        String permission = context.getPackageName() + ".permission.PUNTIVIA_FENCE";
        // Baidu sends implicit PendingIntents. Android 14 filters non-exported receivers even
        // for the same UID; the host's signature permission still restricts their senders.
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, permission, null, Context.RECEIVER_EXPORTED);
        else context.registerReceiver(receiver, filter, permission, null);
        withdrawal = runtime.onConsentWithdrawn(this::close);
    }

    private void created(List<GeoFence> fences, int code, String request, long received) {
        if (closed) { client.removeGeoFence(); return; }
        if (!labels.containsKey(request)) {
            for (GeoFence fence : fences) client.removeGeoFence(fence);
            return;
        }
        String label = labels.get(request);
        if (code != GeoFence.ADDGEOFENCE_SUCCESS) {
            labels.remove(request);
            listener.accept(new Event(Stage.FAILED, request, null, label, null, code, received, null));
            return;
        }
        for (GeoFence fence : fences) {
            if (!closed && request.equals(fence.getCustomId()) && find(fence.getFenceId()) != null)
                listener.accept(new Event(Stage.CREATED, request, fence.getFenceId(), label, null, null, received, fence));
        }
    }

    private void check() {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (closed) throw new LocationProblem("closed", "geofence", "The geofence session is closed");
    }
    private String submit(String label, Consumer<String> add) {
        check();
        if (label == null || label.trim().isEmpty()) throw new IllegalArgumentException("A fence label is required");
        String id = UUID.randomUUID().toString();
        labels.put(id, label);
        try { add.accept(id); }
        catch (RuntimeException failure) { labels.remove(id); throw failure; }
        return id;
    }
    private DPoint nativePoint(GeoPoint point) {
        runtime.requireSupportedPoint(point);
        return new DPoint(point.latitude, point.longitude);
    }
    private static void radius(float value) {
        if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException("A positive radius in metres is required");
    }
    public String circle(String label, GeoPoint center, float radiusMeters) {
        radius(radiusMeters);
        DPoint point = nativePoint(center);
        return submit(label, id -> client.addGeoFence(point, center.coordinateSystem.identifier, radiusMeters, id));
    }
    public String polygon(String label, List<GeoPoint> vertices) {
        if (vertices.isEmpty()) throw new IllegalArgumentException("Three distinct vertices are required");
        CoordinateSystem crs = vertices.get(0).coordinateSystem;
        List<DPoint> points = new ArrayList<>();
        HashSet<String> unique = new HashSet<>();
        for (GeoPoint vertex : vertices) {
            if (vertex.coordinateSystem != crs) throw new IllegalArgumentException("Use one coordinate system for all vertices");
            points.add(nativePoint(vertex));
            unique.add(vertex.latitude + "," + vertex.longitude);
        }
        if (unique.size() < 3) throw new IllegalArgumentException("Three distinct vertices are required");
        return submit(label, id -> client.addGeoFence(new ArrayList<>(points), crs.identifier, id));
    }
    public String district(String label, String district) {
        return submit(label, id -> client.addGeoFence(district, id));
    }
    public String placesInCity(String label, String keyword, String category, String city, int limit) {
        if (limit < 1) throw new IllegalArgumentException("A positive result limit is required");
        return submit(label, id -> client.addGeoFence(keyword, category, city, limit, id));
    }
    public String nearbyPlaces(String label, String keyword, String category, GeoPoint center, float radiusMeters, int limit) {
        if (limit < 1) throw new IllegalArgumentException("A positive result limit is required");
        radius(radiusMeters);
        DPoint point = nativePoint(center);
        return submit(label, id -> client.addGeoFence(keyword, category, point, center.coordinateSystem.identifier, radiusMeters, limit, id));
    }

    public List<Fence> fences() {
        check();
        List<Fence> result = new ArrayList<>();
        List<GeoFence> current = client.getAllGeoFence();
        if (current != null) for (GeoFence value : current) {
            if (labels.containsKey(value.getCustomId())) result.add(new Fence(value, labels.get(value.getCustomId())));
        }
        return Collections.unmodifiableList(result);
    }
    private GeoFence find(String id) {
        List<GeoFence> current = client.getAllGeoFence();
        if (current != null && id != null) for (GeoFence value : current) {
            if (id.equals(value.getFenceId()) && labels.containsKey(value.getCustomId())) return value;
        }
        return null;
    }
    public boolean remove(String fenceId) {
        check();
        GeoFence fence = find(fenceId);
        if (fence == null) return false;
        // The single-fence remover in 9.7 does not stop location after the last item.
        if (client.getAllGeoFence().size() == 1) {
            client.removeGeoFence();
            return true;
        }
        return client.removeGeoFence(fence);
    }

    /** Removes this monitor's registrations and pending requests while retaining its listener. */
    public void clear() {
        check();
        labels.clear();
        client.removeGeoFence();
    }
    public void setActions(Actions value) { check(); client.setActivateAction(value.nativeValue); }
    public void setStaySeconds(int seconds) {
        check();
        if (seconds <= 0) throw new IllegalArgumentException("A positive stay time is required");
        client.setStayTime(seconds);
    }
    public void setTriggerCounts(int enter, int exit, int stay) {
        check();
        if (Math.min(Math.min(enter, exit), stay) < 0) throw new IllegalArgumentException("Use non-negative trigger counts");
        client.setTriggerCount(enter, exit, stay);
    }
    public void setHighAccuracy(boolean value) { check(); client.isHighAccuracyLoc(value); }
    public void setPaused(boolean value) { check(); if (value) client.pauseGeoFence(); else client.resumeGeoFence(); }
    public boolean isPaused() { check(); return client.isPause(); }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        withdrawal.close();
        context.unregisterReceiver(receiver);
        labels.clear();
        // removeGeoFence() owns this instance's list and stops its positioning client. clear() resets shared counters.
        client.pauseGeoFence();
        client.removeGeoFence();
    }
}

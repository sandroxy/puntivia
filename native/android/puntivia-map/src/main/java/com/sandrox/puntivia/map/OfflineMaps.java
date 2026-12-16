package com.sandrox.puntivia.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.baidu.mapapi.map.offline.*;
import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Device-installed basemap packages. No download or removal takes place when opening the catalog. */
public final class OfflineMaps implements Subscription {
    public interface Listener { void onChange(int type, int state, long receivedAtMs); }
    public enum Action { DOWNLOAD, UPDATE, PAUSE, REMOVE }
    // MKOfflineMap and MapView share the native engine. Repeatedly destroying and
    // reopening the catalog under a live map can invalidate its network callbacks.
    private static MKOfflineMap shared;
    private static volatile long lastSubscription;
    private final MKOfflineMap client;
    private final PuntiviaLocation runtime;
    private final long subscription;
    private Listener listener;
    private boolean closed;
    public OfflineMaps(Context context, PuntiviaLocation runtime, Listener listener) {
        MapEngine.prepare(context, runtime);
        this.runtime = runtime;
        this.listener = listener;
        subscription = ++lastSubscription;
        if (shared == null) shared = openClient();
        client = shared;
        MapEngine.users.add(this);
    }
    private static MKOfflineMap openClient() {
        MKOfflineMap source = new MKOfflineMap();
        Handler main = new Handler(Looper.getMainLooper());
        if (!source.init((type, state) -> {
            // SDK callbacks may arrive off the main thread. A later subscriber
            // must not receive a queued event from a previous owner.
            long through = lastSubscription;
            long received = System.currentTimeMillis();
            main.post(() -> {
                if (source != shared) return;
                for (Subscription user : new ArrayList<>(MapEngine.users)) {
                    if (!(user instanceof OfflineMaps)) continue;
                    OfflineMaps session = (OfflineMaps) user;
                    if (session.subscription <= through && session.listener != null)
                        session.listener.onChange(type, state, received);
                }
            });
        })) throw new LocationProblem("providerFailed", "offlineMap", "Unable to open offline maps");
        return source;
    }
    /** Only a map surface or an open catalog can keep the offline client alive. */
    static void releaseIfUnused() {
        if (shared == null) return;
        for (Subscription user : MapEngine.users) {
            if (user instanceof OfflineMaps || user instanceof PuntiviaMap) return;
        }
        MKOfflineMap retired = shared;
        shared = null;
        retired.destroy();
    }
    private void requireOpen() {
        PuntiviaLocation.requireMain(); runtime.requireConsent();
        if (closed) throw new LocationProblem("closed", "offlineMap", "Offline maps are closed");
    }
    public List<MKOLSearchRecord> cities(String name) {
        requireOpen();
        List<MKOLSearchRecord> result = name == null || name.isEmpty() ? client.getOfflineCityList() : client.searchCity(name);
        return copy(result);
    }
    public List<MKOLUpdateElement> installed() { requireOpen(); return copy(client.getAllUpdateInfo()); }
    public List<MKOLSearchRecord> hotCities() { requireOpen(); return copy(client.getHotCityList()); }
    public MKOLUpdateElement cityState(int cityId) { requireOpen(); return client.getUpdateInfo(cityId); }
    public boolean apply(Action action, int cityId) {
        requireOpen();
        switch (action) {
            case DOWNLOAD: return client.start(cityId);
            case UPDATE: return client.update(cityId);
            case PAUSE: return client.pause(cityId);
            case REMOVE: return client.remove(cityId);
            default: throw new IllegalArgumentException("Unknown offline map action");
        }
    }
    private static <T> List<T> copy(List<T> values) {
        return values == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(values));
    }
    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        listener = null;
        MapEngine.users.remove(this);
        releaseIfUnused();
    }
}

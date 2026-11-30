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
    private final MKOfflineMap client;
    private final PuntiviaLocation runtime;
    private boolean closed;
    public OfflineMaps(Context context, PuntiviaLocation runtime, Listener listener) {
        MapEngine.prepare(context, runtime);
        this.runtime = runtime;
        client = new MKOfflineMap();
        Handler main = new Handler(Looper.getMainLooper());
        if (!client.init((type, state) -> {
            long received = System.currentTimeMillis();
            main.post(() -> { if (!closed && listener != null) listener.onChange(type, state, received); });
        })) throw new LocationProblem("providerFailed", "offlineMap", "Unable to open offline maps");
        MapEngine.users.add(this);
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
        client.destroy(); MapEngine.users.remove(this);
    }
}

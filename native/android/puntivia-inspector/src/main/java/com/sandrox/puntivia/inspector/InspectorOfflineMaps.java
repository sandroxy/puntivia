package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.os.*;
import com.baidu.mapapi.map.offline.*;
import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.map.OfflineMaps;
import java.util.*;

/** Native package snapshots remain independent of the visible page. */
final class InspectorOfflineMaps {
    static final class City {
        final int id;
        final String name, province;
        final long bytes;
        final List<City> children = new ArrayList<>();
        City(MKOLSearchRecord value) {
            this(value, null);
        }
        City(MKOLSearchRecord value, String province) {
            this.province = province;
            id = value.cityID;
            name = value.cityName;
            bytes = value.dataSize;
            if (value.childCities != null)
                for (MKOLSearchRecord child : value.childCities)
                    children.add(new City(child, value.cityType == 1 ? value.cityName : province));
        }
        City(MKOLUpdateElement value) {
            province = null;
            id = value.cityID;
            name = value.cityName;
            bytes = 0;
        }
    }
    static final class Package {
        final City city;
        final int status, progress;
        final long bytes, updateBytes;
        final boolean update;
        Package(City city, MKOLUpdateElement value) {
            this.city = city;
            status = value.status;
            progress = value.ratio;
            bytes = value.size;
            updateBytes = value.serversize;
            update = value.update;
        }
        int statusLabel() {
            switch (status) {
                case MKOLUpdateElement.DOWNLOADING:
                    return pv_offline_downloading;
                case MKOLUpdateElement.WAITING:
                    return pv_offline_waiting;
                case MKOLUpdateElement.SUSPENDED:
                    return pv_offline_paused;
                case MKOLUpdateElement.FINISHED:
                    return update ? pv_offline_update_available : pv_offline_available;
                case MKOLUpdateElement.eOLDSMd5Error:
                    return pv_offline_validation_failed;
                case MKOLUpdateElement.eOLDSNetError:
                    return pv_offline_network_failed;
                case MKOLUpdateElement.eOLDSIOError:
                    return pv_offline_storage_failed;
                case MKOLUpdateElement.eOLDSWifiError:
                    return pv_offline_wifi_failed;
                case MKOLUpdateElement.eOLDSFormatError:
                    return pv_offline_format_failed;
                case MKOLUpdateElement.eOLDSInstalling:
                    return pv_offline_importing;
                default:
                    return pv_offline_unknown;
            }
        }
        OfflineMaps.Action primary() {
            switch (status) {
                case 1:
                case 2:
                    return OfflineMaps.Action.PAUSE;
                case 3:
                case 5:
                case 6:
                case 7:
                case 8:
                case 9:
                    return OfflineMaps.Action.DOWNLOAD;
                case 4:
                    return update ? OfflineMaps.Action.UPDATE : null;
                default:
                    return null;
            }
        }
        int actionLabel() {
            switch (status) {
                case 1:
                case 2:
                    return pv_pause_package;
                case 3:
                    return pv_offline_resume;
                case 4:
                    return pv_update_package;
                default:
                    return pv_offline_retry;
            }
        }
    }
    private final PuntiviaInspectorActivity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private OfflineMaps client;
    private boolean queued;
    private final Runnable refreshTask = this::refreshPublished;
    private void refreshPublished() {
        queued = false;
        perform(this::refresh);
        changed.run();
    }
    private final Map<Integer, City> known = new HashMap<>();
    List<City> catalog = new ArrayList<>(), popular = new ArrayList<>(), results = new ArrayList<>();
    List<Package> packages = new ArrayList<>();
    String query = "", error;
    final Runnable changed;
    private Runnable searchTask;
    InspectorOfflineMaps(PuntiviaInspectorActivity host) {
        this.host = host;
        changed = host::refreshTaskPages;
    }
    String name(City city) {
        if (!"ProvinceMap".equalsIgnoreCase(city.name))
            return city.name;
        String province = city.province;
        if (province == null && known.containsKey(city.id))
            province = known.get(city.id).province;
        return province == null ? host.ui.s(pv_offline_province_unknown)
                                : String.format(host.ui.s(pv_offline_province_package), province);
    }
    void open() {
        if (!host.runtime.hasConsent())
            return;
        perform(() -> {
            if (client == null) {
                client = new OfflineMaps(host, host.runtime, (type, state, time) -> scheduleRefresh());
            }
            catalog = cities(client.cities(null));
            popular = cities(client.hotCities());
            remember(catalog);
            remember(popular);
            refresh();
            search(query);
        });
        changed.run();
    }
    private List<City> cities(List<MKOLSearchRecord> values) {
        List<City> result = new ArrayList<>();
        for (MKOLSearchRecord value : values)
            result.add(new City(value));
        return result;
    }
    private void remember(List<City> values) {
        for (City city : values) {
            known.put(city.id, city);
            remember(city.children);
        }
    }
    private void refresh() {
        if (client == null)
            return;
        List<Package> updated = new ArrayList<>();
        for (MKOLUpdateElement value : client.installed())
            updated.add(new Package(
                known.containsKey(value.cityID) ? known.get(value.cityID) : new City(value), value));
        updated.sort(Comparator.comparingInt(value -> value.city.id));
        packages = updated;
    }
    private void scheduleRefresh() {
        if (queued)
            return;
        queued = true;
        main.postDelayed(refreshTask, 200);
    }
    void search(String value) {
        query = value;
        if (searchTask != null)
            main.removeCallbacks(searchTask);
        if (value.trim().isEmpty()) {
            results = new ArrayList<>();
            changed.run();
            return;
        }
        searchTask = () -> {
            perform(() -> results = client == null ? new ArrayList<>() : cities(client.cities(query.trim())));
            changed.run();
        };
        main.postDelayed(searchTask, 250);
    }
    Package find(int id) {
        for (Package value : packages)
            if (value.city.id == id)
                return value;
        return null;
    }
    boolean apply(OfflineMaps.Action action, City city) {
        if (client == null) {
            error = host.ui.s(pv_offline_unavailable);
            changed.run();
            return false;
        }
        try {
            if (!client.apply(action, city.id)) {
                error = host.ui.s(pv_offline_rejected);
                changed.run();
                return false;
            }
            refresh();
            error = null;
            scheduleRefresh();
            changed.run();
            return true;
        } catch (RuntimeException failure) {
            error = failure instanceof LocationProblem ? host.fmt.problem((LocationProblem) failure)
                                                       : failure.getMessage();
            changed.run();
            return false;
        }
    }
    private void perform(Runnable work) {
        try {
            work.run();
            error = null;
        } catch (RuntimeException failure) {
            error = failure instanceof LocationProblem ? host.fmt.problem((LocationProblem) failure)
                                                       : failure.getMessage();
        }
    }
    void close() {
        main.removeCallbacks(refreshTask);
        if (searchTask != null)
            main.removeCallbacks(searchTask);
        queued = false;
        if (client != null)
            client.close();
        client = null;
        catalog.clear();
        popular.clear();
        results.clear();
        packages.clear();
        known.clear();
    }
}

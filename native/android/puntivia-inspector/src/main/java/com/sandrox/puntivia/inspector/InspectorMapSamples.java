package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.location.LocationDetails;
import com.sandrox.puntivia.location.LocationFix;
import java.util.LinkedHashMap;
import java.util.Objects;

/** Only the retained map crosses watch boundaries. Provider delivery and request history stay intact. */
final class InspectorMapSamples {
    // Bound metadata, not positioning frequency or the distance between fixes.
    private static final int RECENT_NETWORK_IDS = 32;
    private final LinkedHashMap<String, NetworkSample> recent = new LinkedHashMap<>();
    private Long latestTime, previousWatchTime;

    private static final class NetworkSample {
        final long watch;
        final GeoPoint point;
        final Double accuracy;

        NetworkSample(long watch, GeoPoint point, Double accuracy) {
            this.watch = watch;
            this.point = point;
            this.accuracy = accuracy;
        }

        boolean matches(GeoPoint other, Double radius) {
            return point.coordinateSystem == other.coordinateSystem && point.latitude == other.latitude
                    && point.longitude == other.longitude && Objects.equals(accuracy, radius);
        }
    }

    void beginWatch() { previousWatchTime = latestTime; }

    void clear() {
        recent.clear();
        latestTime = previousWatchTime = null;
    }

    boolean accept(long watch, LocationFix fix) {
        LocationDetails details = fix.details;
        String id = details.supplement() == null ? null : details.supplement().locationId;
        return accept(watch, fix.sampledAtMs, details.source, id, fix.coordinate, fix.horizontalAccuracyMeters);
    }

    boolean accept(long watch, Long sampledAt, LocationDetails.Source source, String id, GeoPoint point, Double accuracy) {
        if (sampledAt != null && previousWatchTime != null && sampledAt <= previousWatchTime) return false;
        // An untimed Wi-Fi estimate can return on the next subscription with just a network label.
        // Satellite fixes can reuse an ID. Never compare them by ID, coordinates or accuracy.
        boolean network = source == LocationDetails.Source.NETWORK || source == LocationDetails.Source.WIFI
                || source == LocationDetails.Source.CELLULAR;
        if (network && id != null && !id.trim().isEmpty()) {
            NetworkSample old = recent.get(id);
            if (sampledAt == null && old != null && old.watch != watch && old.matches(point, accuracy)) return false;
            recent.remove(id);
            recent.put(id, new NetworkSample(watch, point, accuracy));
            if (recent.size() > RECENT_NETWORK_IDS) recent.remove(recent.keySet().iterator().next());
        }
        if (sampledAt != null) latestTime = sampledAt;
        return true;
    }
}

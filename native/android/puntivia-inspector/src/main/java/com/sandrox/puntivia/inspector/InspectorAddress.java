package com.sandrox.puntivia.inspector;

import android.location.Location;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;

/** Address of one visible point. The moving device can trigger at most two searches a minute. */
final class InspectorAddress {
    private GeoPoint anchor;
    private Subscription request;
    private long nextSearch;
    String address;
    PlaceAddress result;
    boolean failed;

    void clear() {
        if (request != null) request.close();
        request = null;
        anchor = null;
        address = null;
        result = null;
        failed = false;
        nextSearch = 0;
    }

    void update(PuntiviaMap map, GeoPoint point, boolean device, Runnable changed) {
        if (anchor != null) {
            if (anchor == point) return;
            float[] distance = new float[1];
            Location.distanceBetween(anchor.latitude, anchor.longitude, point.latitude, point.longitude, distance);
            if (device && distance[0] <= 50) return;
        }
        long earliest = nextSearch;
        clear();
        nextSearch = earliest;
        long now = SystemClock.elapsedRealtime();
        if (now < earliest) return;
        anchor = point;
        nextSearch = device ? now + 30000 : 0;
        try {
            request = map.lookupAddress(point, new PuntiviaGeocoder.Listener() {
                public void onAddress(PlaceAddress value) {
                    if (anchor == point) {
                        result = value;
                        address = value.formatted;
                        request = null;
                        changed.run();
                    }
                }
                public void onError(LocationProblem error) {
                    if (anchor == point) {
                        failed = true;
                        request = null;
                        changed.run();
                    }
                }
            });
        } catch (LocationProblem error) { failed = true; }
    }
}

package com.sandrox.puntivia.inspector;

import android.location.Location;
import android.os.SystemClock;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;

/** One bounded address cache per context. Throttling never masquerades as an active query. */
final class InspectorAddress {
    enum State { WAITING, QUERYING, AVAILABLE, FAILED }
    interface Lookup { Subscription start(PuntiviaGeocoder.Listener listener); }
    private GeoPoint anchor;
    private Subscription request;
    private long nextSearch, generation;
    String address, region;
    PlaceAddress result;
    State state = State.WAITING;
    boolean failed() { return state == State.FAILED; }
    int statusLabel() {
        switch (state) {
        case QUERYING: return R.string.pv_address_loading;
        case AVAILABLE: return R.string.pv_address_empty;
        case FAILED: return R.string.pv_address_missing;
        default: return R.string.pv_address_pending;
        }
    }
    private void discard() {
        generation++;
        if (request != null) request.close();
        request = null; anchor = null; address = null; region = null; result = null; state = State.WAITING;
    }
    void clear() { discard(); nextSearch = 0; }
    void pause() {
        if (state != State.QUERYING) return;
        generation++; if (request != null) request.close(); request = null; state = State.WAITING;
    }
    void update(PuntiviaMap map, GeoPoint point, boolean device, String knownAddress, Runnable changed) {
        update(point, device, knownAddress, SystemClock.elapsedRealtime(), listener -> map.lookupAddress(point, listener), changed);
    }
    void update(GeoPoint point, boolean device, String knownAddress, long now, Lookup lookup, Runnable changed) {
        boolean same = anchor != null && anchor.coordinateSystem == point.coordinateSystem
                && anchor.latitude == point.latitude && anchor.longitude == point.longitude;
        boolean nearby = false;
        if (device && anchor != null && anchor.coordinateSystem == point.coordinateSystem) {
            float[] distance = new float[1];
            Location.distanceBetween(anchor.latitude, anchor.longitude, point.latitude, point.longitude, distance);
            nearby = distance[0] <= 50;
        }
        if (!same && !nearby) discard();
        if (knownAddress != null && !knownAddress.trim().isEmpty()) {
            if (!same || state == State.QUERYING) discard();
            anchor = point; address = knownAddress.trim(); state = State.AVAILABLE;
            return;
        }
        if ((same || nearby) && state != State.WAITING) return;
        if (now < nextSearch) return;
        anchor = point; state = State.QUERYING;
        nextSearch = device ? now + 30000 : 0;
        long expected = generation;
        try {
            Subscription handle = lookup.start(new PuntiviaGeocoder.Listener() {
                public void onAddress(PlaceAddress value) {
                    if (generation != expected) return;
                    result = value; address = value.formatted; region = InspectorAddressLines.region(value);
                    request = null; state = State.AVAILABLE;
                    changed.run();
                }
                public void onError(LocationProblem error) {
                    if (generation != expected) return;
                    request = null; state = State.FAILED; changed.run();
                }
            });
            if (generation == expected && state == State.QUERYING) request = handle;
            else handle.close();
        } catch (LocationProblem error) { state = State.FAILED; }
    }
}

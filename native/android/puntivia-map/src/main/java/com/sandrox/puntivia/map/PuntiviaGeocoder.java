package com.sandrox.puntivia.map;

import android.content.Context;
import com.sandrox.puntivia.location.*;
import java.util.*;

/** Owns independent searches without a map view, a system location grant or a positioning request. */
public final class PuntiviaGeocoder implements Subscription {
    public interface Listener {
        void onAddress(PlaceAddress value);
        void onError(LocationProblem error);
    }
    private final PuntiviaLocation runtime;
    private final Set<AddressRequest> pending = new HashSet<>();
    private boolean closed;

    public PuntiviaGeocoder(Context context, PuntiviaLocation runtime) {
        MapEngine.prepare(context, runtime);
        this.runtime = runtime;
        MapEngine.users.add(this);
    }

    public Subscription lookup(GeoPoint point, Listener listener) {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("geocoderClosed", "reverseGeocode", "Geocoder is closed");
        runtime.requireSupportedPoint(point);
        Objects.requireNonNull(listener);
        AddressRequest request = null;
        try {
            request = new AddressRequest(pending, listener);
            request.start(point);
            return request;
        } catch (RuntimeException cause) {
            if (request != null) request.close();
            LocationProblem error = new LocationProblem("addressUnavailable", "reverseGeocode", "Unable to start address search");
            error.initCause(cause);
            throw error;
        }
    }

    public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        for (AddressRequest request : new ArrayList<>(pending)) request.close();
        MapEngine.users.remove(this);
    }
}

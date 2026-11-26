package com.sandrox.puntivia.map;

import android.os.Handler;
import android.os.Looper;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.geocode.*;
import com.sandrox.puntivia.location.*;
import java.util.Set;

/** One Baidu search per point, so a late reply cannot be attributed to another selection. */
final class AddressRequest implements Subscription, OnGetGeoCoderResultListener {
    private final GeoCoder search = GeoCoder.newInstance();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<AddressRequest> pending;
    private PuntiviaGeocoder.Listener listener;
    private final Runnable deadline = () -> finish(null, null, "deadline expired");

    AddressRequest(Set<AddressRequest> pending, PuntiviaGeocoder.Listener listener) {
        this.pending = pending;
        this.listener = listener;
    }

    private Subscription authentication;
    void start(GeoPoint point) {
        pending.add(this);
        main.postDelayed(deadline, 15000);
        search.setOnGetGeoCodeResultListener(this);
        authentication = MapEngine.awaitSearch(status -> authenticated(point, status));
    }

    private void authenticated(GeoPoint point, int status) {
        if (listener == null || authentication == null) return;
        authentication.close();
        authentication = null;
        if (status != 0) {
            PuntiviaGeocoder.Listener receiver = listener;
            close();
            receiver.onError(new LocationProblem("authenticationFailed", "reverseGeocodeAuthentication", status, "Baidu search authentication failed"));
            return;
        }
        try {
            boolean sent = search.reverseGeoCode(new ReverseGeoCodeOption().location(new LatLng(point.latitude, point.longitude)));
            if (!sent) finish(null, null, "request declined");
        } catch (RuntimeException error) { finish(null, null, "request unavailable"); }
    }

    @Override public void onGetGeoCodeResult(GeoCodeResult result) {}

    @Override public void onGetReverseGeoCodeResult(ReverseGeoCodeResult result) {
        PlaceAddress address = result != null && result.error == SearchResult.ERRORNO.NO_ERROR ? new PlaceAddress(result) : null;
        Integer status = result == null || result.status == 0 ? null : result.status;
        String reason = result == null || result.error == null ? "no result" : result.error.name();
        main.post(() -> finish(address, status, reason));
    }

    private void finish(PlaceAddress address, Integer code, String reason) {
        PuntiviaGeocoder.Listener receiver = listener;
        if (receiver == null) return;
        close();
        if (address == null || address.formatted == null) {
            receiver.onError(new LocationProblem("addressUnavailable", "reverseGeocode", code, "Address unavailable: " + reason));
        } else receiver.onAddress(address);
    }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (listener == null) return;
        listener = null;
        if (authentication != null) authentication.close();
        authentication = null;
        main.removeCallbacks(deadline);
        pending.remove(this);
        if (search != null) search.destroy();
    }
}

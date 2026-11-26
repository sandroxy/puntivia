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
    private final Runnable deadline = () -> finish(null, null);

    AddressRequest(Set<AddressRequest> pending, PuntiviaGeocoder.Listener listener) {
        this.pending = pending;
        this.listener = listener;
    }

    void start(GeoPoint point) {
        pending.add(this);
        main.postDelayed(deadline, 15000);
        search.setOnGetGeoCodeResultListener(this);
        boolean sent = search.reverseGeoCode(new ReverseGeoCodeOption().location(new LatLng(point.latitude, point.longitude)));
        if (!sent) main.post(deadline);
    }

    @Override public void onGetGeoCodeResult(GeoCodeResult result) {}

    @Override public void onGetReverseGeoCodeResult(ReverseGeoCodeResult result) {
        PlaceAddress address = result != null && result.error == SearchResult.ERRORNO.NO_ERROR ? new PlaceAddress(result) : null;
        Integer status = result == null || result.status == 0 ? null : result.status;
        main.post(() -> finish(address, status));
    }

    private void finish(PlaceAddress address, Integer code) {
        PuntiviaGeocoder.Listener receiver = listener;
        if (receiver == null) return;
        close();
        if (address == null || address.formatted == null) {
            receiver.onError(new LocationProblem("addressUnavailable", "reverseGeocode", code, "Address unavailable"));
        } else receiver.onAddress(address);
    }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (listener == null) return;
        listener = null;
        main.removeCallbacks(deadline);
        pending.remove(this);
        if (search != null) search.destroy();
    }
}

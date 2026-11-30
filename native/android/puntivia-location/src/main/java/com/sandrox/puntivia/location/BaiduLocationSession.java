package com.sandrox.puntivia.location;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.baidu.location.BDAbstractLocationListener;
import com.baidu.location.BDLocation;
import com.baidu.location.LocationClient;
import com.baidu.location.LocationClientOption;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * An independent native acquisition. Every SDK outcome is delivered without freshness or accuracy filtering.
 * Call and close on the main thread. This session never replaces the shared runtime's current fix.
 */
public final class BaiduLocationSession implements Subscription {
    public enum Output {
        GCJ02("gcj02"), BD09LL("bd09ll"), BD09MC("bd09");
        public final String sdkValue;
        Output(String sdkValue) { this.sdkValue = sdkValue; }
    }

    public interface Listener {
        /** The sample retains Baidu's status and coordinate type. BD09MC values are metres. */
        void onSample(BDLocation sample, long receivedAtMs);
        void onError(LocationProblem problem);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LocationClient client;
    private final BDAbstractLocationListener receiver;
    private final Listener listener;
    private final boolean single;
    private final BaiduLocationSettings settings;
    private Subscription withdrawal;
    private boolean closed;
    private final Runnable deadline = () -> fail(new LocationProblem("timeout", "providerSession", "No provider outcome before deadline"));

    BaiduLocationSession(Context context, PuntiviaLocation runtime, Output output, boolean single,
                         BaiduLocationSettings settings, long timeoutMs, Listener listener) {
        runtime.requireCoordinateTools();
        if (!runtime.hasAccessKey()) throw new LocationProblem("missingKey", "configuration", "Missing Android Baidu AK");
        if (!runtime.hasForegroundPermission()) throw new LocationProblem("permissionDenied", "permission", "Foreground location permission is required");
        if (!runtime.servicesEnabled()) throw new LocationProblem("servicesDisabled", "permission", "System location is disabled");
        if (timeoutMs <= 0) throw new IllegalArgumentException("A positive first outcome timeout is required");
        this.listener = Objects.requireNonNull(listener);
        this.single = single;
        this.settings = Objects.requireNonNull(settings);
        LocationClientOption options = settings.makeOptions(single, runtime.coordinateSystem);
        options.setCoorType(Objects.requireNonNull(output).sdkValue);
        try {
            client = new LocationClient(context, options);
        } catch (Exception error) {
            LocationProblem problem = new LocationProblem("providerFailed", "providerSession", "Unable to create Baidu client");
            problem.initCause(error);
            throw problem;
        }
        receiver = new BDAbstractLocationListener() {
            @Override public void onReceiveLocation(BDLocation location) {
                long received = System.currentTimeMillis();
                BDLocation sample = BaiduLocationSnapshot.copy(location);
                main.post(() -> receive(sample, received));
            }
        };
        try {
            client.registerLocationListener(receiver);
            withdrawal = runtime.onConsentWithdrawn(() -> fail(new LocationProblem("consentRequired", "privacy", "Location consent was withdrawn")));
            main.postDelayed(deadline, timeoutMs);
            client.start();
        } catch (RuntimeException error) {
            close();
            throw error;
        }
    }

    private void receive(BDLocation sample, long received) {
        if (closed) return;
        main.removeCallbacks(deadline);
        if (sample == null) {
            fail(new LocationProblem("emptyResult", "providerSession", "Baidu returned no location outcome"));
            return;
        }
        if (settings.indoor() && sample.getFloor() != null) client.startIndoorMode();
        if (single) close();
        listener.onSample(sample, received);
    }

    /** Returns the native submission code. Results arrive on this session's listener. */
    public int requestLocation() {
        requireOpen();
        return client.requestLocation();
    }

    public Map<BaiduLocationSettings.Option, String> effectiveSettings() {
        requireOpen();
        return Collections.unmodifiableMap(settings.read(client.getLocOption()));
    }

    public String outputCoordinateType() {
        requireOpen();
        return client.getLocOption().getCoorType();
    }

    private void requireOpen() {
        PuntiviaLocation.requireMain();
        if (closed) throw new LocationProblem("closed", "providerSession", "The provider session is closed");
    }

    private void fail(LocationProblem problem) {
        if (closed) return;
        close();
        listener.onError(problem);
    }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        main.removeCallbacks(deadline);
        if (withdrawal != null) withdrawal.close();
        client.unRegisterLocationListener(receiver);
        if (settings.indoor()) client.stopIndoorMode();
        client.stop();
    }
}

package com.sandrox.puntivia.location;

import android.Manifest;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.baidu.location.BDAbstractLocationListener;
import com.baidu.location.BDLocation;
import com.baidu.location.LocationClient;
import com.baidu.location.LocationClientOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Application-scoped configuration with main-thread foreground subscriptions. */
public final class PuntiviaLocation {
    public interface Listener {
        void onFix(LocationFix fix);
        void onError(LocationProblem problem);
    }

    public interface Diagnostics {
        void onStage(String stage, long attempt, long elapsedMs, Integer nativeCode);
    }

    private static PuntiviaLocation shared;
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final java.util.Map<Object, java.util.function.Consumer<Boolean>> consentObservers = new java.util.LinkedHashMap<>();
    private final Set<Runnable> revocations = new LinkedHashSet<>();
    private final FixRequests requests = new FixRequests(this::stopProvider);
    public final CoordinateSystem coordinateSystem;
    private boolean consent;
    private boolean nativeLibraryLoaded;
    private LocationClient provider;
    private BDAbstractLocationListener receiver;
    private BaiduSampleOrder sampleOrder;
    private long requestId;
    private long attempt;
    private long startedAt;
    private Diagnostics diagnostics;
    private final DiagnosticJournal journal = new DiagnosticJournal();
    private final java.util.Map<Object, Runnable> observers = new java.util.LinkedHashMap<>();

    public java.util.List<DiagnosticEvent> recentDiagnostics() {
        requireMain();
        return journal.snapshot();
    }

    /** Invalidation is delivered on the main thread. Observing never starts a provider. */
    public Subscription observeDiagnostics(Runnable changed) {
        requireMain();
        Object token = new Object();
        observers.put(token, Objects.requireNonNull(changed));
        return () -> { requireMain(); observers.remove(token); };
    }

    /** Map authentication can run independently of positioning. */
    public void recordMapFailure(LocationProblem error) {
        requireMain();
        record(error.stage, 0, 0, error.nativeCode, true);
    }

    private PuntiviaLocation(Context context, CoordinateSystem coordinateSystem) {
        this.context = context.getApplicationContext();
        this.coordinateSystem = Objects.requireNonNull(coordinateSystem);
    }

    public static PuntiviaLocation configure(Context context) {
        return configure(context, CoordinateSystem.GCJ02);
    }

    public static PuntiviaLocation configure(Context context, CoordinateSystem system) {
        requireMain();
        if (shared == null) shared = new PuntiviaLocation(context, system);
        if (shared.coordinateSystem != system) {
            throw new LocationProblem("configurationConflict", "configure", "Coordinate system already selected for this process");
        }
        return shared;
    }

    public static void requireMain() {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Call Puntivia on the main thread");
    }

    public void setDiagnostics(Diagnostics diagnostics) {
        requireMain();
        this.diagnostics = diagnostics;
    }

    /** Observe host privacy changes without initializing either SDK. */
    public Subscription observeConsent(java.util.function.Consumer<Boolean> observer) {
        requireMain();
        Object token = new Object();
        consentObservers.put(token, Objects.requireNonNull(observer));
        return () -> { requireMain(); consentObservers.remove(token); };
    }

    private void consentChanged() {
        boolean granted = consent;
        for (Object token : new ArrayList<>(consentObservers.keySet())) main.post(() -> {
            java.util.function.Consumer<Boolean> observer = consentObservers.get(token);
            if (observer != null) observer.accept(granted);
        });
    }

    public boolean hasConsent() { return consent; }

    public void setConsent(boolean granted) {
        requireMain();
        if (consent == granted) return;
        if (granted) {
            LocationClient.setAgreePrivacy(true);
            consent = true;
            consentChanged();
            return;
        }
        consent = false;
        for (Runnable close : new ArrayList<>(revocations)) close.run();
        stopProvider();
        LocationClient.setAgreePrivacy(false);
        requests.failAll(new LocationProblem("consentRequired", "privacy", "Location consent was withdrawn"));
        consentChanged();
    }

    /** Optional native modules release their own SDK resources on withdrawal. */
    public Subscription onConsentWithdrawn(Runnable close) {
        requireMain();
        requireConsent();
        revocations.add(close);
        return () -> { requireMain(); revocations.remove(close); };
    }

    public void requireConsent() {
        if (!consent) throw new LocationProblem("consentRequired", "privacy", "Location SDK consent is required");
    }

    private void requireNativeLibrary() {
        if (nativeLibraryLoaded) return;
        try {
            // The vendor loader can swallow a linker error and fail later on a background callback.
            System.loadLibrary("locSDK8b");
            nativeLibraryLoaded = true;
        } catch (UnsatisfiedLinkError error) {
            LocationProblem failure = new LocationProblem("nativeDependencyUnavailable", "initialize", "Unable to load Baidu location library");
            failure.initCause(error);
            throw failure;
        }
    }

    public void requireSupportedPoint(GeoPoint point) {
        requireMain();
        requireConsent();
        if (point.coordinateSystem != coordinateSystem) {
            throw new LocationProblem("coordinateSystemMismatch", "map", "Point belongs to a different coordinate system");
        }
        requireNativeLibrary();
        // The coverage query takes longitude first and a conversion identifier for BD-09.
        String conversion = coordinateSystem == CoordinateSystem.BD09LL ? "bd09ll2gcj" : "gcj02";
        if (!LocationClient.judgePtIsInChina(point.longitude, point.latitude, conversion)) {
            throw new LocationProblem("coordinateSystemUnavailable", "map", "Point is outside supported coverage");
        }
    }

    public boolean hasAccessKey() { return hasAccessKey(context); }

    public static boolean hasAccessKey(Context context) {
        try {
            ApplicationInfo app = context.getPackageManager().getApplicationInfo(context.getPackageName(), PackageManager.GET_META_DATA);
            Object key = app.metaData == null ? null : app.metaData.get("com.baidu.lbsapi.API_KEY");
            if (key instanceof Integer) key = context.getResources().getString((Integer) key);
            return key instanceof String && !((String) key).trim().isEmpty();
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean hasForegroundPermission() {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public boolean servicesEnabled() {
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (android.os.Build.VERSION.SDK_INT >= 28) return manager.isLocationEnabled();
        return manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    public Subscription locate(long timeoutMs, Listener listener) { return request(true, timeoutMs, listener); }
    public Subscription watch(long firstFixTimeoutMs, Listener listener) { return request(false, firstFixTimeoutMs, listener); }

    private Subscription request(boolean once, long timeoutMs, Listener listener) {
        requireMain();
        Objects.requireNonNull(listener);
        if (timeoutMs <= 0) throw new LocationProblem("invalidTimeout", "configuration", "First fix timeout must be positive");
        requireConsent();
        if (!hasAccessKey()) throw new LocationProblem("missingKey", "configuration", "Missing Android Baidu AK");
        if (!hasForegroundPermission()) throw new LocationProblem("permissionDenied", "permission", "Foreground location permission is required");
        if (!servicesEnabled()) throw new LocationProblem("servicesDisabled", "permission", "System location is disabled");
        requireNativeLibrary();
        long id = ++requestId;
        Runnable deadline = () -> {
            trace("firstFixTimeout", null);
            requests.expire(id);
        };
        requests.add(id, once, new FixRequests.Listener() {
            public void fix(LocationFix fix) { listener.onFix(fix); }
            public void failed(LocationProblem problem) { listener.onError(problem); }
        }, () -> main.removeCallbacks(deadline));
        main.postDelayed(deadline, timeoutMs);
        if (provider == null) startProvider();
        return () -> { requireMain(); requests.cancel(id); };
    }

    private void startProvider() {
        long generation = ++attempt;
        sampleOrder = new BaiduSampleOrder();
        startedAt = SystemClock.elapsedRealtime();
        trace("initializing", null);
        try {
            LocationClientOption options = new LocationClientOption();
            options.setCoorType(coordinateSystem.identifier);
            options.setLocationMode(LocationClientOption.LocationMode.Hight_Accuracy);
            options.setOpenGps(true);
            options.setScanSpan(1000);
            provider = new LocationClient(context, options);
            receiver = new BDAbstractLocationListener() {
                @Override public void onReceiveLocation(BDLocation location) {
                    long receivedAt = System.currentTimeMillis();
                    main.post(() -> {
                        if (generation == attempt && provider != null && consent) receive(location, receivedAt);
                    });
                }
            };
            provider.registerLocationListener(receiver);
            provider.start();
            trace("providerStarted", null);
        } catch (Exception error) {
            LocationProblem problem = new LocationProblem("providerFailed", "initialize", error.getClass().getSimpleName());
            problem.initCause(error);
            trace(problem.stage, problem.nativeCode, true);
            requests.failAll(problem);
        }
    }

    private void receive(BDLocation location, long receivedAt) {
        Integer raw = location == null ? null : location.getLocType();
        trace("providerCallback", raw);
        LocationFix fix;
        try {
            BaiduLocationResult.requireSuccess(raw);
            fix = BaiduLocationResult.decode(coordinateSystem, raw, location.getLocationWhere(), location.getCoorType(),
                    location.getLatitude(), location.getLongitude(), location.hasRadius(), location.getRadius(),
                    location.getTimeStamp(), receivedAt, LocationDetails.from(location));
        } catch (LocationProblem problem) {
            if (BaiduLocationResult.temporarilyUnavailable(raw)) {
                trace("providerUnavailable", raw);
                requests.rejectSample(problem, false);
                return;
            }
            if ("coordinateSystemUnavailable".equals(problem.code)) {
                trace("coordinateRejected", raw);
                requests.rejectSample(problem, true);
                return;
            }
            trace(problem.code, raw, true);
            requests.failAll(problem);
            return;
        }
        String rejection = sampleOrder.record(raw, fix.sampledAtMs, location.getTime());
        if (rejection != null) {
            trace(rejection, raw);
            return;
        }
        trace("fixAccepted", raw);
        requests.deliver(fix);
    }

    private void stopProvider() {
        LocationClient previous = provider;
        BDAbstractLocationListener listener = receiver;
        provider = null;
        receiver = null;
        if (previous != null) {
            if (listener != null) previous.unRegisterLocationListener(listener);
            previous.stop();
            trace("providerStopped", null);
        }
    }

    private void trace(String stage, Integer rawCode) {
        trace(stage, rawCode, stage.equals("providerUnavailable") || stage.equals("coordinateRejected") || stage.equals("firstFixTimeout"));
    }

    private void trace(String stage, Integer rawCode, boolean failure) {
        Diagnostics observer = diagnostics;
        long generation = attempt;
        long elapsed = SystemClock.elapsedRealtime() - startedAt;
        record(stage, generation, elapsed, rawCode, failure);
        if (observer != null) main.post(() -> {
            if (diagnostics == observer) observer.onStage(stage, generation, elapsed, rawCode);
        });
    }

    private void record(String stage, long generation, long elapsed, Integer code, boolean failure) {
        journal.record(new DiagnosticEvent(stage, generation, elapsed, System.currentTimeMillis(), code, failure));
        for (Object key : new ArrayList<>(observers.keySet())) main.post(() -> {
            Runnable active = observers.get(key);
            if (active != null) active.run();
        });
    }
}

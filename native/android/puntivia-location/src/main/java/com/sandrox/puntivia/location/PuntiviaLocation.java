package com.sandrox.puntivia.location;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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
    private final DeviceHeading heading;
    public final LocationOperations operations;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RequestHistory history = new RequestHistory(main);
    private final ProviderObservationStream observationStream = new ProviderObservationStream(main::post);
    public java.util.List<LocationRequestSnapshot> requestHistory() { requireMain(); return history.snapshots(); }
    /** Immutable request transitions on the main thread; observing never starts positioning.
     * Closing or withdrawing consent suppresses queued deliveries. Storage remains host-owned. */
    public Subscription observeRequests(java.util.function.Consumer<LocationRequestSnapshot> observer) {
        requireMain(); return history.observe(observer);
    }
    private final java.util.Map<Object, java.util.function.Consumer<Boolean>> consentObservers = new java.util.LinkedHashMap<>();
    private final Set<Runnable> revocations = new LinkedHashSet<>();
    private final FixRequests requests = new FixRequests(this::stopProvider);
    public final CoordinateSystem coordinateSystem;
    public final boolean allowsOverseas;
    private boolean consent, withdrawingConsent, regrantRequested;
    private long consentRevision, stoppedElapsed;
    private boolean nativeLibraryLoaded;
    private LocationClient provider;
    private BDAbstractLocationListener receiver;
    private BaiduSampleOrder sampleOrder;
    public enum RecoveryPolicy {
        PASSIVE, REQUEST_AND_RESTART;
        /** Kept for callers that already selected the same silent-provider recovery policy. */
        @Deprecated public static final RecoveryPolicy LEGACY_WATCHDOG = REQUEST_AND_RESTART;
        RecoveryAction action(long silenceMs) {
            if (this == PASSIVE || silenceMs < 15000) return RecoveryAction.NONE;
            return silenceMs < 45000 ? RecoveryAction.REQUEST : RecoveryAction.RESTART;
        }
    }
    enum RecoveryAction { NONE, REQUEST, RESTART }
    public enum IndoorState { OFF, AWAITING_BUILDING, REQUESTED, DECLINED }
    private BaiduLocationSettings singleSettings = BaiduLocationSettings.initial(), watchSettings = BaiduLocationSettings.initial();
    private BaiduLocationSettings activeSettings;
    private boolean providerSingle;
    private ProviderConfiguration lastConfiguration;
    private final java.util.ArrayDeque<ProviderConfiguration> configurations = new java.util.ArrayDeque<>();
    private int callbacks, accepted;
    public java.util.List<ProviderConfiguration> configurations() {
        requireMain(); return new ArrayList<>(configurations);
    }
    public boolean hasActiveRequests() { requireMain(); return !handles.isEmpty(); }
    public int callbacksInAttempt() { requireMain(); return callbacks; }
    public int fixesInAttempt() { requireMain(); return accepted; }
    private ProviderObservation lastCallback, lastAccepted;
    private DiagnosticEvent lastSdkDiagnostic;
    private IndoorState indoorState = IndoorState.OFF;
    private RecoveryPolicy policy = RecoveryPolicy.PASSIVE;
    private long lastSuccessElapsed;
    private final Set<RequestHandle> handles = new LinkedHashSet<>();
    private final Runnable recoveryTick = this::checkRecovery;
    private final Runnable retrySingle = () -> {
        if (provider == null || !providerSingle || !consent) return;
        if (!provider.isStarted()) restartProvider(true, activeSettings);
        else trace("singleRetry", provider.requestLocation());
    };
    private final Runnable forgetObservations = this::clearObservations;

    public BaiduLocationSettings settings(boolean single) { requireMain(); return single ? singleSettings : watchSettings; }
    /** Changes apply when a new provider starts. Existing subscribers retain their effective configuration. */
    public void setSettings(boolean single, BaiduLocationSettings settings) {
        requireMain();
        Objects.requireNonNull(settings);
        if (single) singleSettings = settings; else watchSettings = settings;
    }
    public ProviderConfiguration lastConfiguration() { requireMain(); return lastConfiguration; }
    public ProviderObservation lastCallback() { requireMain(); return lastCallback; }
    public ProviderObservation lastAccepted() { requireMain(); return lastAccepted; }
    public DiagnosticEvent lastSdkDiagnostic() {
        requireMain();
        if (lastSdkDiagnostic != null && System.currentTimeMillis() - lastSdkDiagnostic.recordedAtMs > 300000)
            lastSdkDiagnostic = null;
        return lastSdkDiagnostic;
    }
    public IndoorState indoorState() { requireMain(); return indoorState; }
    public RecoveryPolicy recoveryPolicy() { requireMain(); return policy; }
    public void setRecoveryPolicy(RecoveryPolicy value) {
        requireMain();
        policy = Objects.requireNonNull(value);
        scheduleRecovery();
    }
    private void scheduleRecovery() {
        main.removeCallbacks(recoveryTick);
        if (provider != null && !providerSingle && policy == RecoveryPolicy.REQUEST_AND_RESTART)
            main.postDelayed(recoveryTick, 5000);
    }
    private void checkRecovery() {
        if (provider == null || !consent || providerSingle || policy != RecoveryPolicy.REQUEST_AND_RESTART) return;
        long silence = SystemClock.elapsedRealtime() - lastSuccessElapsed;
        RecoveryAction action = policy.action(silence);
        if (action == RecoveryAction.RESTART) {
            trace("recoveryRestart", null);
            restartProvider(false, activeSettings);
        } else {
            if (action == RecoveryAction.REQUEST) trace("recoveryRequest", provider.requestLocation());
            scheduleRecovery();
        }
    }
    private void clearObservations() {
        lastAccepted = lastCallback = null;
        lastSdkDiagnostic = null;
        notifyObservers();
    }
    private final class RequestHandle implements Subscription {
        final long id;
        ProviderConfiguration configuration;
        RequestHandle(long id) { this.id = id; }
        public ProviderConfiguration configuration() { requireMain(); return configuration; }
        public Long requestId() { return id; }
        public void close() {
            requireMain();
            if (!handles.remove(this)) return;
            history.finish(id, LocationRequestSnapshot.State.CANCELLED, null);
            requests.cancel(id);
            notifyObservers();
        }
    }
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

    /**
     * Observes each processed provider callback, including rejected samples, with its captured configuration.
     * Delivery is asynchronous on the main thread; registration starts no provider and replays no earlier data.
     * Close on the main thread to suppress queued deliveries. Withdrawal also invalidates queued payloads.
     * The host owns any storage; this stream does not persist locations.
     */
    public Subscription observeProviderObservations(java.util.function.BiConsumer<ProviderObservation, ProviderConfiguration> observer) {
        requireMain();
        Subscription handle = observationStream.observe(observer);
        return () -> { requireMain(); handle.close(); };
    }

    /** Map authentication can run independently of positioning. */
    public void recordMapFailure(LocationProblem error) {
        requireMain();
        record(error.stage, 0, 0, error.nativeCode, true);
    }

    private PuntiviaLocation(Context context, CoordinateSystem coordinateSystem, boolean allowsOverseas) {
        this.allowsOverseas = allowsOverseas;
        this.context = context.getApplicationContext();
        heading = new DeviceHeading(this.context);
        operations = new LocationOperations(this);
        this.coordinateSystem = Objects.requireNonNull(coordinateSystem);
    }

    public static PuntiviaLocation configure(Context context) {
        return configure(context, CoordinateSystem.GCJ02);
    }

    public static PuntiviaLocation configure(Context context, CoordinateSystem system) {
        requireMain();
        return configure(context, system, false);
    }

    /** Use WGS-84 outside the domestic profile only when the host explicitly opts in. */
    public static PuntiviaLocation configure(Context context, CoordinateSystem system, boolean allowsOverseas) {
        requireMain();
        if (system == CoordinateSystem.WGS84) throw new IllegalArgumentException("Choose a domestic coordinate system");
        if (shared == null) shared = new PuntiviaLocation(context, system, allowsOverseas);
        if (shared.coordinateSystem != system || shared.allowsOverseas != allowsOverseas) {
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

    /** A close callback may change consent. Finish revoking every old consumer before applying its final choice. */
    public void setConsent(boolean granted) {
        requireMain();
        if (withdrawingConsent) {
            regrantRequested = granted;
            return;
        }
        if (consent == granted) return;
        consentRevision++;
        if (granted) {
            LocationClient.setAgreePrivacy(true);
            consent = true;
            consentChanged();
            return;
        }
        consent = false;
        withdrawingConsent = true;
        regrantRequested = false;
        try {
            withdrawConsent();
        } finally {
            withdrawingConsent = false;
            consentChanged();
        }
        if (regrantRequested) setConsent(true);
    }

    private void withdrawConsent() {
        observationStream.invalidate();
        heading.revoke();
        operations.revoke();
        lastConfiguration = null;
        configurations.clear();
        history.clear();
        callbacks = accepted = 0;
        clearObservations();
        journal.clear();
        RuntimeException failure = null;
        for (Runnable close : new ArrayList<>(revocations)) {
            try { close.run(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error) failure.addSuppressed(error);
            }
        }
        stopProvider();
        LocationClient.setAgreePrivacy(false);
        requests.failAll(new LocationProblem("consentRequired", "privacy", "Location consent was withdrawn"));
        if (failure != null) throw failure;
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

    void requireCoordinateTools() {
        requireMain();
        requireConsent();
        requireNativeLibrary();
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
        if (point.coordinateSystem != coordinateSystem && !(allowsOverseas && point.coordinateSystem == CoordinateSystem.WGS84))
            throw new LocationProblem("coordinateSystemMismatch", "map", "Point belongs to a different coordinate system");
        if (mapPoint(point.latitude, point.longitude).coordinateSystem != point.coordinateSystem)
            throw new LocationProblem("coordinateSystemMismatch", "map", "Point does not match the geographic coverage of its coordinate system");
    }

    /** Tags coordinates returned by the map SDK using the process coverage policy. */
    public GeoPoint mapPoint(double latitude, double longitude) {
        requireMain();
        requireConsent();
        GeoPoint point = new GeoPoint(latitude, longitude, coordinateSystem);
        requireNativeLibrary();
        String conversion = coordinateSystem == CoordinateSystem.BD09LL ? "bd09ll2gcj" : "gcj02";
        if (LocationClient.judgePtIsInChina(longitude, latitude, conversion)) return point;
        if (allowsOverseas) return new GeoPoint(latitude, longitude, CoordinateSystem.WGS84);
        throw new LocationProblem("coordinateSystemUnavailable", "map", "Point is outside the domestic profile");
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

    /** Creates a separate monitor; closing it releases only this monitor's registrations. */
    public GeofenceMonitor openGeofences(java.util.function.Consumer<GeofenceMonitor.Event> listener) {
        return new GeofenceMonitor(this, context, listener);
    }

    /** Explicit independent SDK session, including native metre-based output. */
    public BaiduLocationSession openProviderSession(BaiduLocationSession.Output output, boolean single,
            BaiduLocationSettings settings, long firstOutcomeTimeoutMs, BaiduLocationSession.Listener listener) {
        return new BaiduLocationSession(context, this, output, single, settings, firstOutcomeTimeoutMs, listener);
    }

    public LocationAccess accessState() { requireMain(); return LocationAccess.read(context); }

    /** Delivers the initial snapshot and subsequent changes on the main thread. */
    public Subscription observeAccess(java.util.function.Consumer<LocationAccess> listener) {
        requireMain();
        return LocationAccess.observe(context, listener);
    }

    public boolean hasForegroundPermission() { return accessState().permission != LocationAccess.Permission.NONE; }
    public boolean servicesEnabled() { return accessState().servicesEnabled; }

    public Subscription locate(long timeoutMs, Listener listener) { return request(true, timeoutMs, LocationRequestSnapshot.Origin.CALLER, listener); }
    public Subscription watch(long firstFixTimeoutMs, Listener listener) { return request(false, firstFixTimeoutMs, LocationRequestSnapshot.Origin.CALLER, listener); }

    public Subscription locate(long timeoutMs, LocationRequestSnapshot.Origin origin, Listener listener) {
        return request(true, timeoutMs, origin, listener);
    }
    public Subscription watch(long firstFixTimeoutMs, LocationRequestSnapshot.Origin origin, Listener listener) {
        return request(false, firstFixTimeoutMs, origin, listener);
    }

    public enum Freshness { STALE, RECOVERED }

    /** Silence after a delivered fix is nonterminal. Each watch owns its threshold and timer. */
    public Subscription watch(long firstFixTimeoutMs, long staleAfterMs,
                              java.util.function.Consumer<Freshness> changed, Listener listener) {
        return watch(firstFixTimeoutMs, staleAfterMs, LocationRequestSnapshot.Origin.CALLER, changed, listener);
    }
    public Subscription watch(long firstFixTimeoutMs, long staleAfterMs, LocationRequestSnapshot.Origin origin,
                              java.util.function.Consumer<Freshness> changed, Listener listener) {
        requireMain();
        if (staleAfterMs <= 0) throw new LocationProblem("invalidTimeout", "configuration", "Stale interval must be positive");
        Objects.requireNonNull(changed);
        Objects.requireNonNull(listener);
        class MonitoredWatch implements Listener {
            boolean stale;
            final Runnable late = () -> {
                stale = true;
                trace("watchStale", null);
                changed.accept(Freshness.STALE);
            };
            public void onFix(LocationFix fix) {
                main.removeCallbacks(late);
                main.postDelayed(late, staleAfterMs);
                boolean recovered = stale;
                stale = false;
                if (recovered) trace("watchRecovered", null);
                listener.onFix(fix);
                if (recovered && active) changed.accept(Freshness.RECOVERED);
            }
            boolean active = true;
            void stop() { active = false; main.removeCallbacks(late); }
            public void onError(LocationProblem error) { stop(); listener.onError(error); }
        }
        MonitoredWatch watch = new MonitoredWatch();
        Subscription subscription = request(false, firstFixTimeoutMs, origin, watch);
        return new Subscription() {
            public Long requestId() { return subscription.requestId(); }
            public ProviderConfiguration configuration() { return subscription.configuration(); }
            public void close() { requireMain(); watch.stop(); subscription.close(); }
        };
    }

    private Subscription request(boolean once, long timeoutMs, LocationRequestSnapshot.Origin origin, Listener listener) {
        requireMain();
        Objects.requireNonNull(listener);
        if (timeoutMs <= 0) throw new LocationProblem("invalidTimeout", "configuration", "First fix timeout must be positive");
        requireConsent();
        if (!hasAccessKey()) throw new LocationProblem("missingKey", "configuration", "Missing Android Baidu AK");
        LocationAccess access = accessState();
        if (access.permission == LocationAccess.Permission.NONE) throw new LocationProblem("permissionDenied", "permission", "Foreground location permission is required");
        if (!access.servicesEnabled) throw new LocationProblem("servicesDisabled", "permission", "System location is disabled");
        requireNativeLibrary();
        long id = ++requestId;
        history.open(id, once, timeoutMs, Objects.requireNonNull(origin));
        RequestHandle handle = new RequestHandle(id);
        handles.add(handle);
        Runnable deadline = () -> {
            trace("firstFixTimeout", null);
            requests.expire(id);
        };
        requests.add(id, once, new FixRequests.Listener() {
            public void fix(LocationFix fix) {
                history.delivered(id, lastAccepted);
                if (once) handles.remove(handle);
                listener.onFix(fix);
            }
            public void failed(LocationProblem problem) {
                history.finish(id, LocationRequestSnapshot.State.FAILED, problem);
                handles.remove(handle);
                listener.onError(problem);
            }
        }, () -> main.removeCallbacks(deadline));
        main.postDelayed(deadline, timeoutMs);
        if (provider == null) {
            sampleOrder = new BaiduSampleOrder();
            startProvider(once, settings(once));
        } else if (!once && providerSingle) {
            restartProvider(false, watchSettings);
        } else {
            handle.configuration = lastConfiguration;
            history.bind(id, attempt, lastConfiguration);
            trace("joinedProvider", null);
        }
        return handle;
    }

    /**
     * Observes the natural top edge in degrees east of true north while positioning is active. Null means unavailable.
     */
    public Subscription observeDeviceHeading(java.util.function.Consumer<Double> listener) {
        requireMain();
        requireConsent();
        return heading.observe(java.util.Objects.requireNonNull(listener));
    }

    private void restartProvider(boolean single, BaiduLocationSettings settings) {
        stopProvider();
        startProvider(single, settings);
    }
    private void startProvider(boolean single, BaiduLocationSettings settings) {
        main.removeCallbacks(forgetObservations);
        long generation = ++attempt;
        long privacy = consentRevision;
        providerSingle = single;
        lastConfiguration = null;
        activeSettings = settings;
        callbacks = accepted = 0;
        lastCallback = null;
        lastSuccessElapsed = SystemClock.elapsedRealtime();
        startedAt = SystemClock.elapsedRealtime();
        for (RequestHandle handle : handles) {
            handle.configuration = null;
            history.bind(handle.id, attempt, null);
        }
        trace("initializing", null);
        try {
            LocationClientOption options = settings.makeOptions(single, coordinateSystem);
            provider = new LocationClient(context, options);
            lastConfiguration = new ProviderConfiguration(attempt, single, settings,
                    coordinateSystem, settings.read(provider.getLocOption()), provider.getVersion());
            if (configurations.size() == 8) configurations.removeFirst();
            configurations.addLast(lastConfiguration);
            for (RequestHandle handle : handles) {
                handle.configuration = lastConfiguration;
                history.bind(handle.id, attempt, lastConfiguration);
            }
            receiver = new BDAbstractLocationListener() {
                @Override public void onConnectHotSpotMessage(String identifier, int state) {
                    long received = System.currentTimeMillis();
                    main.post(() -> { if (attempt == generation && consent && provider != null) operations.hotspot(identifier, state, received); });
                }
                @Override public void onLocDiagnosticMessage(int type, int diagnostic, String message) {
                    long recorded = System.currentTimeMillis();
                    long elapsed = SystemClock.elapsedRealtime() - startedAt;
                    main.post(() -> {
                        // A diagnostic can follow the terminal location callback from the same SDK delivery.
                        if (generation != attempt || privacy != consentRevision || !consent) return;
                        if (provider == null && SystemClock.elapsedRealtime() - stoppedElapsed > 5000) return;
                        lastSdkDiagnostic = new DiagnosticEvent("sdkDiagnostic", generation, elapsed,
                                recorded, type, false, diagnostic, message);
                        journal.record(new DiagnosticEvent("sdkDiagnostic", generation, elapsed, recorded,
                                type, false, diagnostic, null));
                        notifyObservers();
                    });
                }
                @Override public void onReceiveLocation(BDLocation location) {
                    long receivedAt = System.currentTimeMillis();
                    main.post(() -> {
                        if (generation == attempt && provider != null && consent) receive(location, receivedAt);
                    });
                }
            };
            provider.registerLocationListener(receiver);
            provider.start();
            indoorState = settings.indoor() ? IndoorState.AWAITING_BUILDING : IndoorState.OFF;
            scheduleRecovery();
            trace("providerStarted", null);
        } catch (Exception error) {
            LocationProblem problem = new LocationProblem("providerFailed", "initialize", error.getClass().getSimpleName());
            problem.initCause(error);
            trace(problem.stage, problem.nativeCode, true);
            requests.failAll(problem);
        }
    }

    private void observed(BDLocation raw, long received, String outcome) {
        observed(raw, received, outcome, null);
    }
    private void observed(BDLocation raw, long received, String outcome, GeoPoint point) {
        callbacks++;
        lastCallback = new ProviderObservation(attempt, callbacks, raw, received, outcome, LocationAccess.permission(context), point, history.activeIDs(attempt));
        history.observed(lastCallback);
        observationStream.publish(lastCallback, lastConfiguration);
        if (providerSingle && (outcome.equals("providerUnavailable") || outcome.equals("coordinateRejected") ||
                outcome.equals("networkCacheReplay") || outcome.equals("sampleTimeRepeated") || outcome.equals("sampleOutOfOrder"))) {
            main.removeCallbacks(retrySingle);
            main.postDelayed(retrySingle, 1200);
        }
        if ("fixAccepted".equals(outcome)) {
            accepted++;
            lastAccepted = lastCallback;
            lastSuccessElapsed = SystemClock.elapsedRealtime();
        }
    }
    LocationClient activeClient() {
        requireMain();
        requireConsent();
        if (provider == null) throw new LocationProblem("noActiveClient", "provider", "Start a native location request first");
        return provider;
    }

    String sdkVersion() {
        requireCoordinateTools();
        if (provider != null) return provider.getVersion();
        try {
            LocationClient idle = new LocationClient(context);
            try { return idle.getVersion(); }
            finally { idle.stop(); }
        } catch (Exception error) {
            LocationProblem failure = new LocationProblem("providerFailed", "version", "Unable to initialize Baidu version query");
            failure.initCause(error);
            throw failure;
        }
    }
    LocationClient activeWatchClient() {
        LocationClient client = activeClient();
        if (providerSingle) throw new LocationProblem("noActiveWatch", "background", "Start a continuous request first");
        return client;
    }
    void onMain(Runnable action) { main.post(action); }

    LocationFix decode(BDLocation location, long receivedAt) {
        Integer raw = location == null ? null : location.getLocType();
        BaiduLocationResult.requireSuccess(raw);
        CoordinateSystem expected = allowsOverseas
                ? mapPoint(location.getLatitude(), location.getLongitude()).coordinateSystem : coordinateSystem;
        return BaiduLocationResult.decode(expected, raw, location.getLocationWhere(), location.getCoorType(),
                location.getLatitude(), location.getLongitude(), location.hasRadius(), location.getRadius(),
                location.getTimeStamp(), receivedAt, LocationDetails.from(location));
    }

    private void receive(BDLocation location, long receivedAt) {
        Integer raw = location == null ? null : location.getLocType();
        trace("providerCallback", raw);
        LocationFix fix;
        try {
            fix = decode(location, receivedAt);
        } catch (IllegalArgumentException invalid) {
            observed(location, receivedAt, "invalidFix");
            trace("invalidFix", raw, true);
            requests.failAll(new LocationProblem("invalidFix", "location", raw, "Invalid provider coordinates"));
            return;
        } catch (LocationProblem problem) {
            if (BaiduLocationResult.temporarilyUnavailable(raw)) {
                // A network answer can fail while the already-running GNSS provider is still acquiring a fix.
                if (!hasForegroundPermission() || !servicesEnabled()) {
                    String code = !hasForegroundPermission() ? "permissionDenied" : "servicesDisabled";
                    observed(location, receivedAt, code);
                    trace(code, raw, true);
                    requests.failAll(new LocationProblem(code, "permission", raw, "System location access changed"));
                    return;
                }
                observed(location, receivedAt, "providerUnavailable");
                trace("providerUnavailable", raw);
                requests.rejectSample(problem, false);
                return;
            }
            if ("coordinateSystemUnavailable".equals(problem.code)) {
                observed(location, receivedAt, "coordinateRejected");
                trace("coordinateRejected", raw);
                requests.rejectSample(problem, true);
                return;
            }
            observed(location, receivedAt, problem.code);
            trace(problem.code, raw, true);
            requests.failAll(problem);
            return;
        }
        String rejection = sampleOrder.record(raw, fix.sampledAtMs, location.getTime(), location.getDelayTime());
        if (rejection != null) {
            observed(location, receivedAt, rejection, fix.coordinate);
            trace(rejection, raw);
            return;
        }
        if (indoorState == IndoorState.AWAITING_BUILDING && fix.details.floor != null) {
            indoorState = provider.startIndoorMode() ? IndoorState.REQUESTED : IndoorState.DECLINED;
            trace(indoorState == IndoorState.REQUESTED ? "indoorRequested" : "indoorDeclined", null);
        }
        observed(location, receivedAt, "fixAccepted", fix.coordinate);
        trace("fixAccepted", raw);
        heading.position(fix);
        requests.deliver(fix);
    }

    private void stopProvider() {
        main.removeCallbacks(recoveryTick);
        main.removeCallbacks(retrySingle);
        heading.stop();
        operations.stop();
        LocationClient previous = provider;
        BDAbstractLocationListener listener = receiver;
        provider = null;
        receiver = null;
        if (previous != null) {
            stoppedElapsed = SystemClock.elapsedRealtime();
            if (indoorState == IndoorState.REQUESTED) previous.stopIndoorMode();
            indoorState = IndoorState.OFF;
            if (listener != null) previous.unRegisterLocationListener(listener);
            previous.stop();
            main.removeCallbacks(forgetObservations);
            main.postDelayed(forgetObservations, 300000);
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
        notifyObservers();
    }
    private void notifyObservers() {
        for (Object key : new ArrayList<>(observers.keySet())) main.post(() -> {
            Runnable active = observers.get(key);
            if (active != null) active.run();
        });
    }
}

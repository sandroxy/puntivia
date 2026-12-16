package com.sandrox.puntivia.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.baidu.mapapi.RequestAuthResultListener;
import java.util.function.IntConsumer;
import com.baidu.mapapi.CoordType;
import com.baidu.mapapi.SDKInitializer;
import com.sandrox.puntivia.location.*;
import java.util.*;

final class MapEngine {
    static final Set<Subscription> users = Collections.newSetFromMap(new WeakHashMap<>());
    private static Subscription privacy;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Set<IntConsumer> waiting = new LinkedHashSet<>();
    private static RequestAuthResultListener authListener;
    private static boolean engineResponded;
    private static boolean joinedRunningEngine;
    private static int generation;
    private static String configuredKey;

    static boolean hasAccessKey(PuntiviaLocation runtime) { return configuredKey != null || runtime.hasAccessKey(); }

    static void configureAccessKey(PuntiviaLocation runtime, String key) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (key == null || key.trim().isEmpty()) throw new IllegalArgumentException("A nonempty map key is required");
        if (key.equals(configuredKey)) return;
        if (SDKInitializer.isInitialized()) throw new LocationProblem("configurationConflict", "mapKey", "The map engine is already initialized");
        SDKInitializer.setApiKey(key);
        configuredKey = key;
    }

    /** The SDK broadcasts a new result only once. Late searches reuse this consent scope's observed result. */
    private static void observeEngine(PuntiviaLocation runtime) {
        int current = ++generation;
        joinedRunningEngine = SDKInitializer.isInitialized();
        authListener = (status, message) -> {
            if (RequestAuthResultListener.MESSAGE_AUTH_RESULT_NULL.equals(message)) return;
            main.post(() -> {
                if (generation != current) return;
                engineResponded = true;
                if (status != 0) runtime.recordMapFailure(new LocationProblem("authenticationFailed", "mapAuthentication", status, "Baidu map authentication failed"));
                for (IntConsumer next : new ArrayList<>(waiting)) {
                    if (waiting.remove(next)) next.accept(status);
                }
            });
        };
        SDKInitializer.addAuthResultListener(authListener);
    }

    static Subscription awaitSearch(IntConsumer consumer) {
        waiting.add(consumer);
        if (engineResponded || joinedRunningEngine) {
            // A new user request can use an already initialized engine, including after a previous failure.
            // Only a result received while waiting may terminate this request with an authentication error.
            main.post(() -> {
                if (waiting.remove(consumer)) consumer.accept(0);
            });
        }
        return () -> waiting.remove(consumer);
    }


    static void prepare(Context context, PuntiviaLocation runtime) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (!hasAccessKey(runtime)) throw new LocationProblem("missingKey", "configuration", "Missing Baidu AK");
        Context app = context.getApplicationContext();
        CoordType system = runtime.coordinateSystem == CoordinateSystem.GCJ02 ? CoordType.GCJ02 : CoordType.BD09LL;
        if (privacy == null) {
            SDKInitializer.setAgreePrivacy(app, true);
            observeEngine(runtime);
            privacy = runtime.onConsentWithdrawn(() -> {
                for (Subscription user : new ArrayList<>(users)) user.close();
                OfflineMaps.releaseIfUnused();
                ++generation;
                SDKInitializer.removeAuthResultListener(authListener);
                authListener = null;
                engineResponded = false;
                waiting.clear();
                SDKInitializer.setAgreePrivacy(app, false);
                privacy.close();
                privacy = null;
            });
        }
        try {
            if (SDKInitializer.isInitialized() && SDKInitializer.getCoordType() != system)
                throw new LocationProblem("configurationConflict", "map", "Existing Baidu map uses another coordinate system");
            if (!SDKInitializer.isInitialized()) SDKInitializer.initialize(app);
            SDKInitializer.setCoordType(system);
            if (SDKInitializer.getCoordType() != system)
                throw new LocationProblem("configurationConflict", "map", "Baidu rejected the coordinate system");
        } catch (LocationProblem error) {
            throw error;
        } catch (RuntimeException error) {
            LocationProblem failure = new LocationProblem("providerFailed", "mapInitialize", "Unable to initialize Baidu map engine");
            failure.initCause(error);
            throw failure;
        } catch (LinkageError error) {
            LocationProblem failure = new LocationProblem("nativeDependencyUnavailable", "mapInitialize", "Baidu map library unavailable");
            failure.initCause(error);
            throw failure;
        }
    }
    private MapEngine() {}
}

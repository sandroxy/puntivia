package com.sandrox.puntivia.map;

import android.content.Context;
import com.baidu.mapapi.CoordType;
import com.baidu.mapapi.SDKInitializer;
import com.sandrox.puntivia.location.*;
import java.util.*;

final class MapEngine {
    static final Set<Subscription> users = Collections.newSetFromMap(new WeakHashMap<>());
    private static Subscription privacy;

    static void prepare(Context context, PuntiviaLocation runtime) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (!runtime.hasAccessKey()) throw new LocationProblem("missingKey", "configuration", "Missing Baidu AK");
        Context app = context.getApplicationContext();
        CoordType system = runtime.coordinateSystem == CoordinateSystem.GCJ02 ? CoordType.GCJ02 : CoordType.BD09LL;
        if (privacy == null) {
            SDKInitializer.setAgreePrivacy(app, true);
            privacy = runtime.onConsentWithdrawn(() -> {
                for (Subscription user : new ArrayList<>(users)) user.close();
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
        } catch (LinkageError error) {
            LocationProblem failure = new LocationProblem("nativeDependencyUnavailable", "mapInitialize", "Baidu map library unavailable");
            failure.initCause(error);
            throw failure;
        }
    }
    private MapEngine() {}
}

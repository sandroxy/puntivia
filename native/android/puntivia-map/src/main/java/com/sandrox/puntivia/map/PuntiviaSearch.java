package com.sandrox.puntivia.map;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.core.RouteStep;
import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Each search owns its native delegate, timeout and cancellation, including alternative route results. */
public final class PuntiviaSearch implements Subscription {
    public interface Listener<T extends SearchResult> {
        void onResult(T result);
        void onError(LocationProblem error);
    }
    static final class Call {
        final BooleanSupplier start;
        final Runnable destroy;
        Call(BooleanSupplier start, Runnable destroy) { this.start = start; this.destroy = destroy; }
    }
    interface Prepare { Call prepare(Consumer<SearchResult> results); }
    public static final class Query<T extends SearchResult> {
        public final String operation;
        final Class<T> resultType;
        final Prepare factory;
        Query(String operation, Class<T> type, Prepare factory) {
            this.operation = operation; resultType = type; this.factory = factory;
        }
    }
    private final PuntiviaLocation runtime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Pending<?>> pending = new HashSet<>();
    private boolean closed;
    public PuntiviaSearch(Context context, PuntiviaLocation runtime) {
        this.runtime = runtime;
        MapEngine.prepare(context, runtime);
        MapEngine.users.add(this);
    }
    public GeoPoint coordinateOf(LatLng point) { return runtime.mapPoint(point.latitude, point.longitude); }
    /** Reads MapQueries route geometry in the active map coordinate system without mutating SDK results. */
    public java.util.List<GeoPoint> routeCoordinatesOf(RouteStep step) {
        java.util.List<LatLng> nativePoints=Objects.requireNonNull(step).getWayPoints();
        if(nativePoints==null)return java.util.Collections.emptyList();
        java.util.List<GeoPoint> points=new ArrayList<>();
        for(LatLng point:nativePoints){
            if(point==null)throw new LocationProblem("invalidGeometry","route","Route geometry contains a missing point");
            points.add(coordinateOf(point));
        }
        return java.util.Collections.unmodifiableList(points);
    }
    public <T extends SearchResult> Subscription submit(Query<T> query, long timeoutMs, Listener<T> listener) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (closed) throw new LocationProblem("closed", "mapSearch", "Search client is closed");
        if (timeoutMs <= 0) throw new IllegalArgumentException("A positive search timeout is required");
        Pending<T> request = new Pending<>(Objects.requireNonNull(query), Objects.requireNonNull(listener));
        pending.add(request);
        main.postDelayed(request.deadline, timeoutMs);
        request.auth = MapEngine.awaitSearch(request::begin);
        return request;
    }
    private final class Pending<T extends SearchResult> implements Subscription {
        final Query<T> query;
        final Listener<T> listener;
        final Runnable deadline = () -> fail("timeout", null, "Map search timed out");
        Subscription auth;
        Call call;
        Pending(Query<T> query, Listener<T> listener) { this.query = query; this.listener = listener; }
        void begin(int status) {
            if (!pending.contains(this)) return;
            if (status != 0) { fail("authenticationFailed", status, "Map authentication failed"); return; }
            try {
                call = query.factory.prepare(result -> main.post(() -> receive(result)));
                if (!call.start.getAsBoolean()) fail("requestDeclined", null, "The SDK declined the search");
            } catch (RuntimeException error) { fail("providerFailed", null, error.getClass().getSimpleName()); }
        }
        void receive(SearchResult result) {
            if (!pending.contains(this)) return;
            if (!query.resultType.isInstance(result)) { fail("invalidResponse", null, "Unexpected search response"); return; }
            // Failed service responses also contain useful structured data, including ambiguous route endpoints.
            close();
            listener.onResult(query.resultType.cast(result));
        }
        void fail(String code, Integer raw, String message) {
            if (!pending.contains(this)) return;
            close();
            listener.onError(new LocationProblem(code, query.operation, raw, message));
        }
        @Override public void close() {
            PuntiviaLocation.requireMain();
            if (!pending.remove(this)) return;
            main.removeCallbacks(deadline);
            if (auth != null) auth.close();
            if (call != null) call.destroy.run();
        }
    }
    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        for (Pending<?> request : new ArrayList<>(pending)) request.close();
        MapEngine.users.remove(this);
    }
}

package com.sandrox.puntivia.navigation;

import android.app.Activity;
import android.view.View;
import com.baidu.mapapi.bikenavi.BikeNavigateHelper;
import com.baidu.mapapi.bikenavi.adapter.*;
import com.baidu.mapapi.bikenavi.model.BikeRoutePlanError;
import com.baidu.mapapi.bikenavi.model.BikeRouteResult;
import com.baidu.mapapi.bikenavi.params.BikeNaviLaunchParam;
import com.baidu.mapapi.bikenavi.params.BikeRouteNodeInfo;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.walknavi.WalkNavigateHelper;
import com.baidu.mapapi.walknavi.adapter.*;
import com.baidu.mapapi.walknavi.model.WalkRoutePlanError;
import com.baidu.mapapi.walknavi.model.WalkRouteResult;
import com.baidu.mapapi.walknavi.params.WalkNaviLaunchParam;
import com.baidu.mapapi.walknavi.params.WalkRouteNodeInfo;
import com.baidu.platform.comapi.walknavi.WalkNaviModeSwitchListener;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.MapUtilities;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * One foreground walking or cycling engine. Call on the main thread and close from the
 * owning activity on destruction, including after a cancelled plan or an abandoned view.
 */
public final class NavigationSession implements Subscription {
    public enum Mode { WALKING, CYCLING }
    public enum Stage { OPEN, INITIALIZING, PLANNING, CHOOSING, CALCULATING, PLANNED, GUIDING, EXIT_REQUESTED, EXITED, FAILED, CLOSED }
    public static final class Event {
        public final Stage stage;
        public final String failure;
        public final Throwable cause;
        public final long receivedAtMs;
        Event(Stage stage, String failure, Throwable cause) {
            this.stage = stage;
            this.failure = failure;
            this.cause = cause;
            receivedAtMs = System.currentTimeMillis();
        }
    }
    public interface Listener { void onEvent(Event event); }
    /** Runs on the provider's playback thread. Return the host player's actual queue result. */
    public interface Speaker { int speak(String text, boolean interrupt); }

    private static NavigationSession owner;
    private final Activity activity;
    private final PuntiviaLocation runtime;
    private final NavigationLifetime lifetime;
    private final MapUtilities engine;
    private final WalkNavigateHelper walk;
    private final BikeNavigateHelper bike;
    private final Subscription withdrawal;
    private final Listener listener;
    private Stage stage = Stage.OPEN;
    private boolean initialized, released;
    private volatile Speaker speaker;
    private View view;
    private List<WalkRouteResult> walking;
    private List<BikeRouteResult> cycling;

    public NavigationSession(Activity activity, PuntiviaLocation runtime, Mode mode, Listener listener) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (owner != null) throw problem("navigationBusy");
        this.activity = Objects.requireNonNull(activity);
        if (activity.isFinishing() || activity.isDestroyed()) throw problem("inactiveHost");
        this.runtime = runtime;
        this.listener = Objects.requireNonNull(listener);
        Objects.requireNonNull(mode);
        engine = new MapUtilities(activity, runtime);
        try {
            walk = mode == Mode.WALKING ? WalkNavigateHelper.getInstance() : null;
            bike = mode == Mode.CYCLING ? BikeNavigateHelper.getInstance() : null;
            lifetime = new NavigationLifetime(activity, this::close, () -> fail("timeout", null));
            try { withdrawal = runtime.onConsentWithdrawn(this::close); }
            catch (RuntimeException | LinkageError error) { lifetime.close(); throw error; }
            owner = this;
        } catch (RuntimeException | LinkageError error) {
            engine.close();
            throw error;
        }
    }

    private static LocationProblem problem(String code) { return new LocationProblem(code, "navigation", code); }
    public Stage stage() { PuntiviaLocation.requireMain(); return stage; }

    private void require(Stage expected) {
        PuntiviaLocation.requireMain();
        runtime.requireConsent();
        if (released || stage != expected) throw problem("invalidState");
        if (expected != Stage.GUIDING && (activity.isFinishing() || activity.isDestroyed())) throw problem("inactiveHost");
    }

    private boolean emit(Stage value) {
        stage = value;
        lifetime.notifyHost(() -> listener.onEvent(new Event(value, null, null)));
        return !released && stage == value;
    }

    private void onMain(Stage expected, Runnable callback) {
        lifetime.post(() -> { if (stage == expected) callback.run(); });
    }

    private void fail(String detail, Throwable cause) {
        if (released) return;
        stage = Stage.FAILED;
        try { listener.onEvent(new Event(stage, detail, cause)); }
        finally { close(); }
    }

    private LatLng node(GeoPoint point) {
        runtime.requireSupportedPoint(point);
        return new LatLng(point.latitude, point.longitude);
    }

    /** The deadline covers initialization and planning, never time spent choosing a route. */
    public void plan(GeoPoint start, GeoPoint end, boolean alternatives, long timeoutMs) {
        require(Stage.OPEN);
        if (start.coordinateSystem != end.coordinateSystem) throw problem("coordinateSystemMismatch");
        LatLng from = node(start), to = node(end);
        lifetime.arm(timeoutMs);
        if (!emit(Stage.INITIALIZING)) return;
        Runnable ready = () -> {
            if (!emit(Stage.PLANNING)) return;
            try { requestRoute(from, to, alternatives); }
            catch (RuntimeException | LinkageError error) { fail("planFailed", error); }
        };
        initialized = true;
        try {
            if (walk != null) walk.initNaviEngine(activity, new IWEngineInitListener() {
                public void engineInitSuccess() { onMain(Stage.INITIALIZING, ready); }
                public void engineInitFail() { engineFailed(); }
            });
            else bike.initNaviEngine(activity, new IBEngineInitListener() {
                public void engineInitSuccess() { onMain(Stage.INITIALIZING, ready); }
                public void engineInitFail() { engineFailed(); }
            });
        } catch (RuntimeException | LinkageError error) { fail("engineInitFailed", error); }
    }

    private void engineFailed() { onMain(Stage.INITIALIZING, () -> fail("engineInitFailed", null)); }
    private void routeFailed(Stage expected, Enum<?> error) {
        onMain(expected, () -> fail(error == null ? "planFailed" : error.name(), null));
    }

    private void requestRoute(LatLng from, LatLng to, boolean alternatives) {
        if (walk != null) {
            WalkRouteNodeInfo a = new WalkRouteNodeInfo(), b = new WalkRouteNodeInfo();
            a.setLocation(from);
            b.setLocation(to);
            walk.routePlanWithParams(new WalkNaviLaunchParam().startNodeInfo(a).endNodeInfo(b)
                    .routeLineMode(alternatives ? WalkNaviLaunchParam.ROUTE_PLAN_MULTI : WalkNaviLaunchParam.ROUTE_PLAN_SINGLE),
                    new IWRoutePlanListener() {
                        public void onRoutePlanStart() {}
                        public void onRoutePlanSuccess() { onMain(Stage.PLANNING, () -> planned(alternatives)); }
                        public void onRoutePlanFail(WalkRoutePlanError error) { routeFailed(Stage.PLANNING, error); }
                    });
        } else {
            BikeRouteNodeInfo a = new BikeRouteNodeInfo(), b = new BikeRouteNodeInfo();
            a.setLocation(from);
            b.setLocation(to);
            bike.routePlanWithParams(new BikeNaviLaunchParam().startNodeInfo(a).endNodeInfo(b)
                    .routeLineMode(alternatives ? BikeNaviLaunchParam.ROUTE_PLAN_MULTI : BikeNaviLaunchParam.ROUTE_PLAN_SINGLE),
                    new IBRoutePlanListener() {
                        public void onRoutePlanStart() {}
                        public void onRoutePlanSuccess() { onMain(Stage.PLANNING, () -> planned(alternatives)); }
                        public void onRoutePlanFail(BikeRoutePlanError error) { routeFailed(Stage.PLANNING, error); }
                    });
        }
    }

    private void planned(boolean alternatives) {
        lifetime.disarm();
        if (alternatives) {
            try {
                if (walk != null) walking = routes(walk.getWalkPlanRoute());
                else cycling = routes(bike.getBikePlanRoute());
            } catch (RuntimeException | LinkageError error) { fail("planReadFailed", error); return; }
            if (walking == null && cycling == null) { fail("missingRoutes", null); return; }
        }
        emit(alternatives ? Stage.CHOOSING : Stage.PLANNED);
    }

    private static <T> List<T> routes(List<T> values) {
        if (values == null || values.isEmpty()) return null;
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    public List<WalkRouteResult> walkingAlternatives() {
        require(Stage.CHOOSING);
        if (walking == null) throw problem("wrongMode");
        return walking;
    }
    public List<BikeRouteResult> cyclingAlternatives() {
        require(Stage.CHOOSING);
        if (cycling == null) throw problem("wrongMode");
        return cycling;
    }

    /** The selection is usable only after the engine's separate calculation result. */
    public void selectAlternative(int index, long timeoutMs) {
        require(Stage.CHOOSING);
        if (index < 0 || index >= (walk != null ? walking.size() : cycling.size())) throw problem("invalidAlternative");
        lifetime.arm(timeoutMs);
        if (!emit(Stage.CALCULATING)) return;
        try {
            if (walk != null) walk.naviCalcRoute(index, new IWNaviCalcRouteListener() {
                public void onNaviCalcRouteSuccess() { onMain(Stage.CALCULATING, () -> planned(false)); }
                public void onNaviCalcRouteFail(WalkRoutePlanError error) { routeFailed(Stage.CALCULATING, error); }
            });
            else bike.naviCalcRoute(index, new IBNaviCalcRouteListener() {
                public void onNaviCalcRouteSuccess() { onMain(Stage.CALCULATING, () -> planned(false)); }
                public void onNaviCalcRouteFail(BikeRoutePlanError error) { routeFailed(Stage.CALCULATING, error); }
            });
        } catch (RuntimeException | LinkageError error) { fail("calculationFailed", error); }
    }

    /** Attach the returned view before starting. The host owns its placement and removal. */
    public View createView() {
        require(Stage.PLANNED);
        if (view == null) {
            try { view = walk != null ? walk.onCreate(activity) : bike.onCreate(activity); }
            catch (RuntimeException | LinkageError error) { fail("viewFailed", error); throw error; }
        }
        if (view == null) throw problem("missingView");
        return view;
    }

    public void setWalkingGuidance(IWRouteGuidanceListener value) {
        require(Stage.PLANNED);
        if (walk == null) throw problem("wrongMode");
        walk.setRouteGuidanceListener(activity, value);
    }
    public void setCyclingGuidance(IBRouteGuidanceListener value) {
        require(Stage.PLANNED);
        if (bike == null) throw problem("wrongMode");
        bike.setRouteGuidanceListener(activity, value);
    }

    /** Uses real foreground location. The session never asks for permission or registers a speech service. */
    public void start(Speaker player) {
        require(Stage.PLANNED);
        if (view == null || !view.isAttachedToWindow()) throw problem("missingView");
        LocationAccess access = runtime.accessState();
        if (!access.servicesEnabled || access.permission == LocationAccess.Permission.NONE) throw problem("permissionRequired");
        speaker = player;
        boolean accepted;
        try {
            if (walk != null) {
                walk.setWalkNaviStatusListener(new IWNaviStatusListener() {
                    public void onNaviExit() { lifetime.post(NavigationSession.this::exited); }
                    public void onWalkNaviModeChange(int mode, WalkNaviModeSwitchListener listener) {}
                });
                if (player != null) walk.setTTsPlayer(this::speak);
                accepted = walk.startWalkNavi(activity, WalkNavigateHelper.NaviMode.RealNavi);
            } else {
                bike.setBikeNaviStatusListener(() -> lifetime.post(this::exited));
                if (player != null) bike.setTTsPlayer(this::speak);
                accepted = bike.startBikeNavi(activity, BikeNavigateHelper.NaviMode.RealNavi);
            }
        } catch (RuntimeException | LinkageError error) { fail("startFailed", error); return; }
        if (released || stage != Stage.PLANNED) return;
        if (accepted) emit(Stage.GUIDING); else fail("startDeclined", null);
    }

    private int speak(String text, boolean interrupt) {
        Speaker current = speaker;
        return current == null ? android.speech.tts.TextToSpeech.ERROR : current.speak(text, interrupt);
    }

    public void resume() { PuntiviaLocation.requireMain(); if (view != null && !released) { if (walk != null) walk.resume(); else bike.resume(); } }
    public void pause() { PuntiviaLocation.requireMain(); if (view != null && !released) { if (walk != null) walk.pause(); else bike.pause(); } }

    /** Quit releases the Android engine synchronously. Only a native UI exit produces EXITED. */
    public void stop() {
        require(Stage.GUIDING);
        try { emit(Stage.EXIT_REQUESTED); } finally { close(); }
    }

    private void exited() {
        if (released || stage != Stage.GUIDING) return;
        try { emit(Stage.EXITED); } finally { close(); }
    }

    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (released) return;
        released = true;
        speaker = null;
        lifetime.close();
        withdrawal.close();
        try {
            if (initialized) {
                // quit tears down the view and engine together. Before onCreate there is no UI to quit.
                if (view != null) {
                    if (walk != null) walk.quit(); else bike.quit();
                } else {
                    if (walk != null) walk.unInitNaviEngine(); else bike.unInitNaviEngine();
                }
            }
        } finally {
            view = null;
            walking = null;
            cycling = null;
            owner = null;
            try { engine.close(); } finally { emit(Stage.CLOSED); }
        }
    }
}

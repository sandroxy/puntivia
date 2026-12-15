package com.sandrox.puntivia.navigation;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.sandrox.puntivia.location.LocationProblem;

/** Owns a single host's callbacks and timeout, independent of the process-wide Baidu engine. */
final class NavigationLifetime implements Application.ActivityLifecycleCallbacks {
    private final Activity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable teardown, timeout;
    private boolean closed;

    NavigationLifetime(Activity host, Runnable teardown, Runnable timeout) {
        this.host = host;
        this.teardown = teardown;
        this.timeout = timeout;
        host.getApplication().registerActivityLifecycleCallbacks(this);
    }

    void post(Runnable action) {
        main.post(() -> { if (!closed) action.run(); });
    }

    void arm(long millis) {
        if (millis <= 0 || millis > Long.MAX_VALUE - SystemClock.uptimeMillis())
            throw new LocationProblem("invalidTimeout","navigation","Invalid timeout");
        disarm();
        main.postDelayed(timeout, millis);
    }
    void disarm() { main.removeCallbacks(timeout); }

    void close() {
        if (closed) return;
        closed = true;
        main.removeCallbacksAndMessages(null);
        host.getApplication().unregisterActivityLifecycleCallbacks(this);
    }

    /** A host exception must not leave the singleton permanently leased. Preserve the original cause. */
    void notifyHost(Runnable delivery) {
        try { delivery.run(); }
        catch (RuntimeException | Error failure) {
            if (!closed) {
                try { teardown.run(); }
                catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    @Override public void onActivityDestroyed(Activity activity) {
        if (!closed && activity == host) teardown.run();
    }
    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityResumed(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
}

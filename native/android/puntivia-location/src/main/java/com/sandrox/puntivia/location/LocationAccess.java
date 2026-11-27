package com.sandrox.puntivia.location;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import java.util.Objects;
import java.util.function.Consumer;

/** System state only. Reading or observing never opens a permission prompt or starts positioning. */
public final class LocationAccess {
    public enum Permission { NONE, APPROXIMATE, PRECISE }
    public final boolean servicesEnabled;
    public final Permission permission;

    private LocationAccess(boolean enabled, Permission permission) {
        this.servicesEnabled = enabled;
        this.permission = permission;
    }

    static LocationAccess read(Context context) {
        LocationManager manager = context.getSystemService(LocationManager.class);
        boolean enabled = Build.VERSION.SDK_INT >= 28 ? manager.isLocationEnabled()
                : manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        return new LocationAccess(enabled, permission(context));
    }

    static Permission permission(Context context) {
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return fine ? Permission.PRECISE : coarse ? Permission.APPROXIMATE : Permission.NONE;
    }

    static Subscription observe(Context context, Consumer<LocationAccess> listener) {
        Observer observer = new Observer((Application) context, Objects.requireNonNull(listener));
        observer.start();
        return observer;
    }

    private static final class Observer extends BroadcastReceiver implements Application.ActivityLifecycleCallbacks, Subscription {
        final Application app;
        Consumer<LocationAccess> listener;
        LocationAccess last;

        Observer(Application app, Consumer<LocationAccess> listener) {
            this.app = app;
            this.listener = listener;
        }

        void start() {
            IntentFilter filter = new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION);
            filter.addAction(LocationManager.MODE_CHANGED_ACTION);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(this, filter);
            app.registerActivityLifecycleCallbacks(this);
            new android.os.Handler(android.os.Looper.getMainLooper()).post(this::refresh);
        }

        void refresh() {
            if (listener == null) return;
            LocationAccess next = read(app);
            if (last != null && last.permission == next.permission && last.servicesEnabled == next.servicesEnabled) return;
            last = next;
            listener.accept(next);
        }

        @Override public void onReceive(Context context, Intent intent) { refresh(); }
        @Override public void onActivityResumed(Activity activity) { refresh(); }
        @Override public void onActivityCreated(Activity activity, Bundle state) {}
        @Override public void onActivityStarted(Activity activity) {}
        @Override public void onActivityPaused(Activity activity) {}
        @Override public void onActivityStopped(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
        @Override public void onActivityDestroyed(Activity activity) {}

        @Override public void close() {
            PuntiviaLocation.requireMain();
            if (listener == null) return;
            listener = null;
            app.unregisterReceiver(this);
            app.unregisterActivityLifecycleCallbacks(this);
        }
    }
}

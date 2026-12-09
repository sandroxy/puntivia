package com.sandrox.puntivia.inspector;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.PowerManager;
import com.sandrox.puntivia.location.LocationProblem;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.sandrox.puntivia.inspector.R.string.*;

/** One-shot host and location-environment facts; display and copy use the same captured values. */
final class InspectorRuntimeInfo {
    static final class Field {
        final String id, value;
        final int title;
        final boolean stacked;
        Field(String id, int title, String value) { this(id, title, value, false); }
        Field(String id, int title, String value, boolean stacked) {
            this.id = id; this.title = title; this.value = value; this.stacked = stacked;
        }
    }
    static final class Group {
        final int title;
        final List<Field> fields;
        Group(int title, Field... fields) { this.title = title; this.fields = Arrays.asList(fields); }
    }
    final long readAt = System.currentTimeMillis();
    final boolean consent;
    final List<Group> groups;
    final List<String> errors = new ArrayList<>();
    InspectorRuntimeInfo(PuntiviaInspectorActivity host) {
        InspectorViews ui = host.ui;
        consent = host.runtime.hasConsent();
        PackageInfo app = null;
        try { app = host.getPackageManager().getPackageInfo(host.getPackageName(), PackageManager.GET_SERVICES); }
        catch (PackageManager.NameNotFoundException failure) { errors.add(failure.toString()); }
        String appName = null;
        if (app != null) appName = host.getPackageManager().getApplicationLabel(app.applicationInfo).toString();
        PowerManager power = host.getSystemService(PowerManager.class);
        String locationVersion = ui.s(pv_runtime_consent_needed);
        if (consent) {
            try { locationVersion = text(host.runtime.operations.sdkVersion(), ui); }
            catch (LocationProblem failure) { locationVersion = ui.s(pv_runtime_read_failed); errors.add(host.fmt.problem(failure)); }
        }
        boolean declared = false;
        if (app != null && app.services != null)
            for (ServiceInfo service : app.services) if ("com.baidu.location.f".equals(service.name)) declared = true;
        String model = Build.MODEL;
        if (model != null && Build.MANUFACTURER != null && !model.toLowerCase(java.util.Locale.ROOT).startsWith(Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT)))
            model = Build.MANUFACTURER + " · " + model;
        groups = Arrays.asList(
            new Group(pv_runtime_host,
                new Field("runtime.appName", pv_runtime_app_name, app == null ? ui.s(pv_runtime_read_failed) : text(appName, ui)),
                new Field("runtime.appIdentifier", pv_runtime_app_identifier, text(host.getPackageName(), ui), true),
                new Field("runtime.appVersion", pv_runtime_app_version, app == null ? ui.s(pv_runtime_read_failed) : text(app.versionName, ui)),
                new Field("runtime.appBuild", pv_runtime_app_build, app == null ? ui.s(pv_runtime_read_failed) : Long.toString(Build.VERSION.SDK_INT >= 28 ? app.getLongVersionCode() : app.versionCode))),
            new Group(pv_runtime_location_environment,
                new Field("runtime.system", pv_runtime_system, "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"),
                new Field("runtime.model", pv_runtime_model, text(model, ui)),
                new Field("runtime.targetAPI", pv_runtime_target_api, Integer.toString(host.getApplicationInfo().targetSdkVersion)),
                new Field("runtime.powerSaving", pv_runtime_power_saving, ui.s(power == null ? pv_runtime_unavailable : power.isPowerSaveMode() ? pv_runtime_power_on : pv_runtime_power_off))),
            new Group(pv_runtime_sdk,
                new Field("locationVersion", pv_runtime_location_sdk, locationVersion),
                new Field("runtime.mapVersion", pv_runtime_map_sdk, text(com.baidu.mapapi.VersionInfo.getApiVersion(), ui))),
            new Group(pv_runtime_integration,
                new Field("runtime.key", pv_ak, ui.s(host.runtime.hasAccessKey() ? pv_configured : pv_missing)),
                new Field("runtime.service", pv_runtime_location_service, ui.s(app == null ? pv_runtime_read_failed : declared ? pv_runtime_declared : pv_runtime_not_declared)))
        );
    }
    String copyText(PuntiviaInspectorActivity host) {
        StringBuilder result = new StringBuilder(host.ui.s(pv_runtime_components));
        result.append("\n").append(host.ui.s(pv_runtime_read_at)).append(": ").append(host.fmt.historyTime(readAt));
        for (Group group : groups) {
            result.append("\n\n").append(host.ui.s(group.title));
            for (Field field : group.fields) result.append("\n").append(host.ui.s(field.title)).append(": ").append(field.value);
        }
        result.append("\n\n").append(host.ui.s(pv_runtime_key_hint));
        if (!errors.isEmpty()) {
            result.append("\n\n").append(host.ui.s(pv_runtime_read_failed));
            for (String error : errors) result.append("\n").append(error);
        }
        return result.toString();
    }
    private static String text(String value, InspectorViews ui) { return value == null || value.isEmpty() ? ui.s(pv_field_absent) : value; }
}

package com.sandrox.puntivia.inspector;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.View;
import com.sandrox.puntivia.location.LocationProblem;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Actual host metadata and SDK versions; configuration presence is not an authentication result. */
final class InspectorRuntimePage {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private InspectorToolLayout.Row version, key;
    private TextView error;
    private Boolean sampledConsent;
    InspectorRuntimePage(PuntiviaInspectorActivity host, InspectorToolLayout layout) { this.host = host; this.layout = layout; }
    void show() {
        sampledConsent = null;
        layout.section(pv_runtime_host);
        LinearLayout info = layout.panel();
        row(info, "runtime.mode", pv_runtime_mode, s(host.standaloneMap() ? pv_runtime_standalone : pv_runtime_embedded));
        PackageInfo app = null;
        String metadataError = null;
        try { app = host.getPackageManager().getPackageInfo(host.getPackageName(), PackageManager.GET_SERVICES); }
        catch (PackageManager.NameNotFoundException failure) { metadataError = failure.toString(); }
        row(info, "runtime.appVersion", pv_runtime_app_version, app == null || app.versionName == null || app.versionName.isEmpty() ? s(pv_field_absent) : app.versionName);
        row(info, "runtime.appBuild", pv_runtime_app_build, app == null ? s(pv_field_absent) : Long.toString(android.os.Build.VERSION.SDK_INT >= 28 ? app.getLongVersionCode() : app.versionCode));
        if (metadataError != null) layout.note(metadataError);
        layout.section(pv_runtime_sdk);
        LinearLayout sdk = layout.panel();
        version = row(sdk, "locationVersion", pv_runtime_location_sdk, "");
        row(sdk, "runtime.mapVersion", pv_runtime_map_sdk, com.baidu.mapapi.VersionInfo.getApiVersion());
        error = layout.text("", 12, host.ui.bad, false);
        error.setPadding(0, host.ui.dp(12), 0, 0); error.setVisibility(View.GONE);
        layout.page.addView(error);
        layout.section(pv_runtime_integration);
        LinearLayout integration = layout.panel();
        key = row(integration, "runtime.key", pv_ak, "");
        boolean declared = false;
        if (app != null && app.services != null)
            for (ServiceInfo service : app.services) if ("com.baidu.location.f".equals(service.name)) declared = true;
        row(integration, "runtime.service", pv_runtime_location_service, s(app == null ? pv_unknown : declared ? pv_runtime_declared : pv_runtime_not_declared));
        layout.gap(layout.page, 8); layout.note(s(pv_runtime_key_hint));
        update();
    }
    void update() {
        if (version == null) return;
        key.value(s(host.runtime.hasAccessKey() ? pv_configured : pv_missing));
        boolean consent = host.runtime.hasConsent();
        if (sampledConsent != null && sampledConsent == consent) return;
        sampledConsent = consent;
        error.setText(""); error.setVisibility(View.GONE);
        if (!consent) { version.value(s(pv_runtime_consent_needed)); return; }
        try { version.value(host.runtime.operations.sdkVersion()); }
        catch (LocationProblem failure) {
            version.value(s(pv_runtime_read_failed)); error.setText(host.fmt.problem(failure)); error.setVisibility(View.VISIBLE);
        }
    }
    private InspectorToolLayout.Row row(LinearLayout group, String id, int title, String value) {
        InspectorToolLayout.Row row = layout.row(group, id, s(title), "", 0, null); row.value(value); return row;
    }
    private String s(int id) { return host.ui.s(id); }
}

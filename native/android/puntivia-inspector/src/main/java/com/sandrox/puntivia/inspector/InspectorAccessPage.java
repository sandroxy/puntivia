package com.sandrox.puntivia.inspector;

import android.Manifest;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Permission refreshes update existing rows without recreating controls or starting location work. */
final class InspectorAccessPage {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private InspectorToolLayout.Row consent, scope, precision, background, service;
    private TextView privacy;
    private Boolean lastConsent;
    InspectorAccessPage(PuntiviaInspectorActivity host, InspectorToolLayout layout) {
        this.host = host; this.layout = layout;
    }
    void show() {
        lastConsent = null; privacy = null;
        layout.section(pv_privacy_section);
        consent = layout.row(layout.panel(), "consent", s(pv_privacy_services), "", 0, null);
        if (host.standaloneMap()) {
            layout.gap(layout.page, 12);
            privacy = layout.button(layout.page, pv_grant, "grant", 0, this::privacy, false);
        } else {
            layout.gap(layout.page, 8); layout.note(s(pv_privacy_host_hint));
        }
        layout.section(pv_system_location);
        LinearLayout group = layout.panel();
        scope = layout.row(group, "access", s(pv_access_foreground_title), "", 0, null);
        precision = layout.row(group, "access.precision", s(pv_system_precision), "", 0, null);
        background = layout.row(group, "access.background", s(pv_access_background_title), "", 0, null);
        service = layout.row(group, "service", s(pv_service), "", 0, null);
        layout.gap(layout.page, 12);
        layout.button(layout.page, pv_open_app_settings, "settings", 0, host::settings, false);
        update();
    }
    void update() {
        if (consent == null) return;
        boolean agreed = host.runtime.hasConsent(), granted = host.runtime.hasForegroundPermission();
        consent.value(s(agreed ? pv_privacy_agreed : pv_privacy_not_agreed));
        scope.value(s(granted ? pv_access_allowed : host.requestedAuthorization() ? pv_denied : pv_not_requested));
        precision.value(s(!granted ? pv_precision_no_access : host.precise() ? pv_precise : pv_approx));
        boolean backgroundGranted = granted && (Build.VERSION.SDK_INT < 29 || host.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED);
        background.value(s(backgroundGranted ? pv_access_allowed : pv_access_not_allowed));
        service.value(s(host.runtime.servicesEnabled() ? pv_on : pv_service_off));
        if (privacy != null && (lastConsent == null || lastConsent != agreed)) {
            privacy.setText(agreed ? pv_withdraw : pv_grant);
            InspectorActionButton.style(privacy, host.ui, false, agreed, 10);
        }
        lastConsent = agreed;
    }
    private void privacy() {
        if (!host.runtime.hasConsent()) { host.askPrivacy(); return; }
        InspectorDialog dialog = new InspectorDialog(host.ui);
        dialog.setTitle(s(pv_withdraw)); dialog.setMessage(s(pv_privacy_withdraw_confirm));
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, s(pv_cancel), false, null);
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, s(pv_withdraw), true, (d, which) -> {
            host.changeConsent(false); host.refresh();
        });
        dialog.show();
    }
    private String s(int id) { return host.ui.s(id); }
}

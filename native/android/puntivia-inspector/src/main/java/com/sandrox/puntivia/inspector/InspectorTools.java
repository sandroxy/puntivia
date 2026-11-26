package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.PuntiviaGeocoder;
import com.sandrox.puntivia.map.PlaceAddress;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorTools {
    enum Page { HOME, REQUESTS, SYSTEMS, HEALTH }
    Page page = Page.HOME;
    private final PuntiviaInspectorActivity host;
    private TextView hero, area, base, overseas;
    private TextView info, history, singleButton, watchButton, deadlineButton, consentButton, coldButton;
    private Subscription single, continuous;
    private boolean gettingOne, watching;
    private PuntiviaGeocoder geocoder;
    private Subscription addressRequest;
    private TextView addressValue;
    private String referenceAddress;
    private long timeout = 90000;
    private int status = pv_idle;
    private LocationFix sample;
    private LocationProblem problem;

    InspectorTools(PuntiviaInspectorActivity host) {
        this.host = host;
    }
    void open(Page selected) {
        if (page == Page.REQUESTS && selected != Page.REQUESTS)
            stopOwned();
        if (selected != Page.SYSTEMS) stopSearch();
        page = selected;
        InspectorViews ui = host.ui;
        int title = page == Page.HOME   ? pv_tools
                : page == Page.REQUESTS ? pv_requests
                : page == Page.SYSTEMS  ? pv_systems
                                        : pv_health;
        ui.toolHeader(title, page == Page.HOME ? null : () -> open(Page.HOME));
        info = history = singleButton = watchButton = deadlineButton = consentButton = coldButton = null;
        if (page == Page.HOME) {
            hero = ui.hero(() -> open(Page.REQUESTS));
            ui.link(pv_systems, pv_systems_sub, R.drawable.pv_art_systems, "systems", () -> open(Page.SYSTEMS));
            ui.link(pv_health, pv_health_sub, R.drawable.pv_art_diagnostic, "health", () -> open(Page.HEALTH));
            if (!host.standaloneMap())
                ui.info(ui.section(), "passive").setText(pv_about);
        } else {
            LinearLayout group = ui.section();
            info = ui.info(group, "information");
            switch (page) {
                case REQUESTS:
                    singleButton = ui.action(group, pv_once, "locate", () -> run(true));
                    watchButton = ui.action(group, pv_watch, "watch", () -> run(false));
                    deadlineButton = ui.action(group, pv_deadline, "deadline", () -> {
                        timeout = timeout == 90000 ? 15000 : 90000;
                        update();
                    });
                    break;
                case SYSTEMS:
                    if (host.standaloneMap())
                        ui.action(group, pv_selected_system, "system", this::chooseSystem);
                    if (host.preferredOverseas() != null)
                        overseas = ui.action(group, pv_next_overseas, "nextOverseas", () -> {
                            host.selectOverseas(!host.preferredOverseas());
                            update();
                        });
                    ui.action(group, pv_reference, "reference", () -> host.showReference(false));
                    if (host.runtime.allowsOverseas)
                        ui.action(group, pv_tokyo, "tokyo", () -> host.showReference(true));
                    base = ui.action(group, pv_base_satellite, "basemap", () -> {
                        host.toggleBasemap();
                        update();
                    });
                    area = ui.action(group, pv_area_action, "area", () -> {
                        host.toggleArea();
                        update();
                    });
                    LinearLayout search = ui.section();
                    ui.action(search, pv_reference_address, "lookup", this::lookupReference);
                    addressValue = ui.info(search, "referenceAddress");
                    break;
                case HEALTH:
                    if (host.standaloneMap())
                        consentButton = ui.action(group, pv_grant, "grant", this::privacy);
                    ui.action(group, pv_settings, "settings", host::settings);
                    if (host.standaloneMap()) {
                        LinearLayout cold = ui.section();
                        ui.info(cold, "coldHint").setText(pv_cold_hint);
                        coldButton = ui.action(cold, pv_cold, "cold", () -> {
                            host.scheduleColdLaunch(!host.coldLaunchScheduled());
                            update();
                        });
                    }
                    history = ui.info(ui.section(), "diagnostics");
                    break;
                default:
                    break;
            }
        }
        update();
    }
    void stopSearch() {
        if (addressRequest != null) addressRequest.close();
        addressRequest = null;
        if (geocoder != null) geocoder.close();
        geocoder = null;
    }
    private void lookupReference() {
        if (!host.runtime.hasConsent()) { host.accessAction(); return; }
        stopSearch();
        boolean bd = host.runtime.coordinateSystem == CoordinateSystem.BD09LL;
        GeoPoint point = new GeoPoint(bd ? 39.91510 : 39.90882, bd ? 116.40390 : 116.39747, host.runtime.coordinateSystem);
        try {
            geocoder = new PuntiviaGeocoder(host, host.runtime);
            addressRequest = geocoder.lookup(point, new PuntiviaGeocoder.Listener() {
                public void onAddress(PlaceAddress value) { referenceAddress = value.formatted; stopSearch(); update(); }
                public void onError(LocationProblem error) { referenceAddress = host.fmt.problem(error); stopSearch(); update(); }
            });
        } catch (LocationProblem error) { referenceAddress = host.fmt.problem(error); stopSearch(); }
        update();
    }
    private void chooseSystem() {
        CoordinateSystem[] systems = { CoordinateSystem.GCJ02, CoordinateSystem.BD09LL };
        String[] names = new String[systems.length];
        for (int i = 0; i < systems.length; i++) names[i] = systems[i].identifier;
        new AlertDialog.Builder(host)
                .setTitle(pv_selected_system)
                .setSingleChoiceItems(names, host.preferredSystem().ordinal(),
                        (dialog, index) -> {
                            host.selectSystem(systems[index]);
                            dialog.dismiss();
                            update();
                        })
                .setNegativeButton(pv_later, null)
                .show();
    }
    private void privacy() {
        if (host.runtime.hasConsent()) {
            host.changeConsent(false);
            host.refresh();
        } else
            host.askPrivacy();
    }
    void update() {
        if (page == Page.HOME && hero != null) {
            DiagnosticEvent first = null;
            for (DiagnosticEvent event : host.runtime.recentDiagnostics())
                if ("fixAccepted".equals(event.stage) && (first == null || event.attempt != first.attempt))
                    first = event;
            String value = first == null
                                   ? "—"
                                   : String.format(java.util.Locale.getDefault(), "%.2f s", first.elapsedMs / 1000.0);
            hero.setText(value);
            host.ui.tools.findViewWithTag("puntivia.requests")
                    .setContentDescription(host.fmt.s(pv_requests) + ". " + host.fmt.row(pv_latest_first, value));
        }
        if (info == null)
            return;
        InspectorFormat f = host.fmt;
        PuntiviaLocation runtime = host.runtime;
        if (page == Page.REQUESTS) {
            info.setText(android.text.TextUtils.join("\n", new String[]{problem == null ? f.s(status) : f.problem(problem), f.sample(sample)}));
            singleButton.setText(gettingOne ? pv_cancel_once : pv_once);
            watchButton.setText(watching ? pv_stop : pv_watch);
            deadlineButton.setText(f.row(pv_deadline, (timeout / 1000) + " " + f.s(pv_seconds)));
        } else if (page == Page.SYSTEMS) {
            String value = f.row(pv_session, runtime.coordinateSystem.identifier);
            if (host.standaloneMap())
                value += "\n" + f.row(pv_next, host.preferredSystem().identifier);
            if (addressValue != null) {
                addressValue.setText(addressRequest == null ? referenceAddress : f.s(pv_address_loading));
                addressValue.setVisibility(addressValue.length() > 0 ? android.view.View.VISIBLE : android.view.View.GONE);
            }
            info.setText(value + "\n" + f.row(pv_overseas, f.s(runtime.allowsOverseas ? pv_on : pv_off)));
            area.setText(host.referenceArea ? pv_area_clear : pv_area_action);
            if (overseas != null && host.preferredOverseas() != null)
                overseas.setText(f.row(pv_next_overseas, f.s(host.preferredOverseas() ? pv_on : pv_off)));
            base.setText(host.satellite ? pv_base_standard : pv_base_satellite);
        } else {
            int permission = host.precise() ? pv_precise : pv_approx;
            if (!runtime.hasForegroundPermission()) permission = pv_denied;
            String[] rows = {
                f.row(pv_consent, f.s(runtime.hasConsent() ? pv_granted : pv_pending)),
                f.row(pv_access, f.s(permission)),
                f.row(pv_service, f.s(runtime.servicesEnabled() ? pv_on : pv_off)),
                f.row(pv_ak, f.s(runtime.hasAccessKey() ? pv_configured : pv_missing))
            };
            info.setText(android.text.TextUtils.join("\n", rows));
            if (consentButton != null)
                consentButton.setText(runtime.hasConsent() ? pv_withdraw : pv_grant);
            if (coldButton != null)
                coldButton.setText(host.coldLaunchScheduled() ? pv_cold_on : pv_cold);
            history.setText(f.timeline(runtime.recentDiagnostics()));
        }
    }
    private void run(boolean once) {
        if (once ? gettingOne : watching) {
            finish(once);
            status = pv_cancelled;
            update();
            return;
        }
        if (!host.ready()) {
            String code = !host.runtime.hasConsent()          ? "consentRequired"
                    : !host.runtime.hasAccessKey()            ? "missingKey"
                    : !host.runtime.hasForegroundPermission() ? "permissionDenied"
                                                              : "servicesDisabled";
            problem = new LocationProblem(code, "preflight", "");
            update();
            host.accessAction();
            return;
        }
        problem = null;
        status = pv_waiting;
        if (once)
            gettingOne = true;
        else
            watching = true;
        PuntiviaLocation.Listener listener = new PuntiviaLocation.Listener() {
            public void onFix(LocationFix fix) {
                if (once)
                    finish(true);
                sample = fix;
                status = pv_current;
                problem = null;
                update();
            }
            public void onError(LocationProblem error) {
                finish(once);
                problem = error;
                update();
            }
        };
        try {
            Subscription request =
                    once ? host.runtime.locate(timeout, listener) : host.runtime.watch(timeout, listener);
            if (once && gettingOne)
                single = request;
            else if (!once && watching)
                continuous = request;
            else
                request.close();
        } catch (LocationProblem e) {
            finish(once);
            problem = e;
        }
        update();
    }
    private void finish(boolean once) {
        if (once) {
            if (single != null)
                single.close();
            single = null;
            gettingOne = false;
        } else {
            if (continuous != null)
                continuous.close();
            continuous = null;
            watching = false;
        }
    }
    void stopOwned() {
        if (gettingOne || watching)
            status = pv_cancelled;
        finish(true);
        finish(false);
    }
    void clear() {
        stopSearch();
        referenceAddress = null;
        stopOwned();
        problem = null;
        sample = null;
        status = pv_idle;
    }
}

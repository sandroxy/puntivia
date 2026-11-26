package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorTools {
    enum Page { HOME, REQUESTS, SYSTEMS, HEALTH }
    Page page = Page.HOME;
    private final PuntiviaInspectorActivity host;
    private TextView info, history, singleButton, watchButton, deadlineButton, consentButton, coldButton;
    private Subscription single, continuous;
    private boolean gettingOne, watching;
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
        page = selected;
        InspectorViews ui = host.ui;
        int title = page == Page.HOME   ? pv_tools
                : page == Page.REQUESTS ? pv_requests
                : page == Page.SYSTEMS  ? pv_systems
                                        : pv_health;
        ui.toolHeader(title, page == Page.HOME ? null : () -> open(Page.HOME));
        info = history = singleButton = watchButton = deadlineButton = consentButton = coldButton = null;
        if (page == Page.HOME) {
            ui.link(pv_requests, pv_requests_sub, R.drawable.pv_pulse, "requests", () -> open(Page.REQUESTS));
            ui.link(pv_systems, pv_systems_sub, R.drawable.pv_pin, "systems", () -> open(Page.SYSTEMS));
            ui.link(pv_health, pv_health_sub, R.drawable.pv_history, "health", () -> open(Page.HEALTH));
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
                    ui.action(group, pv_reference, "reference", host::showReference);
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
            info.setText(value);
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
        stopOwned();
        problem = null;
        sample = null;
        status = pv_idle;
    }
}

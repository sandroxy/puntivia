package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.view.View;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class InspectorBackgroundPage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorBackgroundTask state;
    private InspectorToolLayout.Row status, started, received, count, background, ended;
    private TextView toggle, error;
    private View heading;
    private LinearLayout previous, details;
    private boolean displaysConsent;
    private String previousSignature = "";
    InspectorBackgroundPage(
        PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        state = host.backgroundTask();
    }
    private String s(int key) {
        return layout.u.s(key);
    }
    void show() {
        displaysConsent = host.runtime.hasConsent();
        status = null;
        if (!displaysConsent) {
            layout.note(s(pv_history_consent));
            layout.button(layout.page, pv_grant, "backgroundGrant", 0, host::accessAction, false);
            return;
        }
        toggle = layout.surface.toolbarActions.add(pv_open_background, "backgroundService", true, () -> {
            if (state.active())
                state.stop();
            else
                state.start();
            update();
        });
        status = layout.row(layout.panel(), "backgroundState", "", s(pv_background_lifetime), 0, null);
        layout.section(pv_background_current);
        heading = layout.page.getChildAt(layout.page.getChildCount() - 1);
        details = layout.panel();
        started = layout.row(details, "backgroundStarted", s(pv_background_started), "", 0, null);
        received = layout.row(details, "backgroundLastReceived", s(pv_background_last_received), "", 0, null);
        count = layout.row(details, "backgroundCount", s(pv_background_received_count), "", 0, null);
        background =
            layout.row(details, "backgroundReceived", s(pv_background_background_count), "", 0, null);
        ended = layout.row(details, "backgroundEnded", s(pv_background_ended), "", 0, null);
        layout.row(details, "backgroundRecords", s(pv_background_records), "", R.drawable.pv_chevron, () -> {
            if (!state.runs.isEmpty())
                tools.openBackgroundHistory(state.runs.get(0));
        });
        error = layout.note("");
        error.setTextColor(layout.u.bad);
        layout.note(s(pv_background_observation_hint));
        previous = layout.u.column();
        layout.page.addView(previous);
        previousSignature = "";
        update();
    }
    void update() {
        if (tools.page != InspectorTools.Page.SERVICES || !host.isInspectorForeground()
            || !layout.surface.isShown())
            return;
        if (displaysConsent != host.runtime.hasConsent()) {
            tools.open(InspectorTools.Page.SERVICES);
            return;
        }
        if (status == null)
            return;
        InspectorBackgroundTask.Run run = state.runs.isEmpty() ? null : state.runs.get(0);
        toggle.setText(s(state.active() ? pv_stop_background : pv_open_background));
        status.name.setText(s(run == null ? pv_background_idle : label(run.state)));
        status.hint(state.active() ? s(pv_background_lifetime) : "");
        heading.setVisibility(run == null ? View.GONE : View.VISIBLE);
        details.setVisibility(run == null ? View.GONE : View.VISIBLE);
        if (run != null) {
            started.value(clock(run.started));
            received.value(
                run.lastReceived == null ? s(pv_background_no_observation) : clock(run.lastReceived));
            count.value(Integer.toString(run.total()));
            count.hint(counts(run));
            background.value(Integer.toString(run.background));
            ended.value(run.ended == null ? s(pv_unknown) : clock(run.ended));
            // Keep the row and its divider together when the completion time is absent.
            int index = details.indexOfChild(ended.view);
            ended.view.setVisibility(run.ended == null ? View.GONE : View.VISIBLE);
            if (index > 0)
                details.getChildAt(index - 1).setVisibility(run.ended == null ? View.GONE : View.VISIBLE);
        }
        String problem = state.storageError != null
            ? s(pv_history_storage_failed) + " · " + state.storageError
            : run == null ? null
                          : run.problem;
        error.setText(problem);
        error.setVisibility(problem == null ? View.GONE : View.VISIBLE);
        String signature = "";
        for (int i = 1; i < state.runs.size(); i++)
            signature += state.runs.get(i).id;
        if (!signature.equals(previousSignature)) {
            previousSignature = signature;
            previous.removeAllViews();
            if (state.runs.size() > 1) {
                TextView title = layout.text(s(pv_background_previous), 13, layout.u.sub, true);
                title.setPadding(0, layout.u.dp(22), 0, layout.u.dp(8));
                previous.addView(title);
                LinearLayout rows = layout.panel(previous);
                for (int i = 1; i < state.runs.size(); i++) {
                    InspectorBackgroundTask.Run item = state.runs.get(i);
                    layout
                        .row(rows, "backgroundRun." + item.id, clock(item.started), counts(item),
                            R.drawable.pv_chevron, () -> tools.openBackgroundHistory(item))
                        .value(s(label(item.state)));
                }
            }
        }
    }
    private String counts(InspectorBackgroundTask.Run run) {
        return s(pv_history_accepted) + " " + run.accepted + " · " + s(pv_history_discarded) + " "
            + run.discarded + " · " + s(pv_history_error) + " " + run.errors;
    }
    private String clock(long ms) {
        return new SimpleDateFormat(
            "MM-dd HH:mm:ss", host.getResources().getConfiguration().getLocales().get(0))
            .format(new Date(ms));
    }
    static int label(String state) {
        switch (state) {
            case "background_preparing":
                return pv_background_preparing;
            case "background_running":
                return pv_background_running;
            case "background_finished":
                return pv_background_finished;
            case "background_failed":
                return pv_background_failed;
            case "background_access_ended":
                return pv_background_access_ended;
            case "background_host_ended":
                return pv_background_host_ended;
            default:
                return pv_background_process_ended;
        }
    }
}

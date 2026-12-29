package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class InspectorBackgroundPage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorBackgroundTask state;
    private final java.text.DateFormat date;
    private InspectorToolLayout.Row started, count, background, ended;
    private TextView toggle, error, status, lastDate, lastTime, waiting, lifetime, accepted, discarded, errors;
    private LinearLayout latest, metrics;
    private final List<View> keys = new ArrayList<>();
    private InspectorBackgroundStrip strip;
    private InspectorHistoryText clock;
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
        Locale locale = host.getResources().getConfiguration().getLocales().get(0);
        date = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale);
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
        createReadout();
        LinearLayout title = layout.u.row();
        title.setGravity(android.view.Gravity.CENTER_VERTICAL);
        title.setPadding(0, layout.u.dp(21), 0, layout.u.dp(6));
        layout.flexible(title, layout.u.sectionHeading(
                InspectorOptics.title(layout.u, s(pv_background_current), 22), true));
        layout.button(title, pv_background_detail, "backgroundDetail", R.drawable.pv_pulse, () -> {
            if (!state.runs.isEmpty()) tools.openBackgroundDetail(state.runs.get(0));
        }, false);
        layout.page.addView(title);
        heading = title;
        details = layout.panel();
        started = layout.row(details, "backgroundStarted", s(pv_background_started), "", 0, null);
        count = layout.row(details, "backgroundCount", s(pv_background_received_count), "", 0, null);
        count.value.setTag("puntivia.backgroundTotal");
        background =
            layout.row(details, "backgroundReceived", s(pv_background_background_count), "", 0, null);
        background.value.setTag("puntivia.backgroundReceivedCount");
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
    private void createReadout() {
        LinearLayout face = layout.panel();
        layout.readingFace(face);
        clock = new InspectorHistoryText(host);
        status = layout.text("", 15, layout.u.ink, true);
        status.setTag("puntivia.backgroundState");
        face.addView(status);
        latest = layout.u.column();
        face.addView(latest);
        layout.gap(latest, 10);
        lastDate = layout.text("", 12, layout.u.sub, false);
        latest.addView(lastDate);
        lastTime = layout.text("", 34, layout.u.ink, false);
        lastTime.setTypeface(layout.u.numericSerif);
        lastTime.setMaxLines(1);
        lastTime.setTag("puntivia.backgroundLastReceived");
        // Fit once per width. Reapplying auto-size on each receipt also measures the previous line height.
        float normal = lastTime.getTextSize();
        float required = lastTime.getPaint().measureText("00:00:00")
            + lastTime.getPaint().measureText(".000") * .62f + layout.u.dp(5);
        lastTime.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r > l && r - l != or - ol) {
                float size = normal * Math.min(1f, (r - l) / required);
                lastTime.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            }
        });
        latest.addView(lastTime, layout.lp(-1, -2));
        waiting = layout.text(s(pv_background_no_observation), 15, layout.u.ink, false);
        latest.addView(waiting);
        lifetime = layout.text(s(pv_background_lifetime), 13, layout.u.sub, false);
        lifetime.setPadding(0, layout.u.dp(10), 0, 0);
        latest.addView(lifetime);
        layout.gap(face, 16);
        strip = new InspectorBackgroundStrip(layout, clock);
        face.addView(strip.view, layout.lp(-1, -2));
        metrics = layout.u.column();
        face.addView(metrics);
        layout.gap(metrics, 13);
        layout.line(metrics, 0);
        layout.gap(metrics, 11);
        keys.clear();
        LinearLayout cells = layout.u.row();
        cells.setGravity(android.view.Gravity.TOP);
        metrics.addView(cells);
        accepted = metric(cells, pv_history_accepted, "history_accepted");
        discarded = metric(cells, pv_history_discarded, "history_discarded");
        errors = metric(cells, pv_history_error, "history_error");
    }
    private TextView metric(LinearLayout parent, int label, String id) {
        LinearLayout cell = layout.u.column();
        layout.flexible(parent, cell);
        TextView value = layout.text("", 21, layout.u.ink, false);
        value.setTag("puntivia.background." + id);
        value.setTypeface(layout.u.numericSerif);
        value.setFontFeatureSettings("tnum");
        cell.addView(value);
        LinearLayout legend = layout.u.row();
        legend.setGravity(android.view.Gravity.CENTER_VERTICAL);
        View key = InspectorBackgroundStrip.key(layout.u, label);
        keys.add(key);
        LinearLayout.LayoutParams bounds = layout.lp(10, 14);
        bounds.setMarginEnd(layout.u.dp(4));
        legend.addView(key, bounds);
        legend.addView(layout.text(s(label), 12, layout.u.sub, false));
        cell.addView(legend);
        return value;
    }
    private void updateReadout(InspectorBackgroundTask.Run run) {
        status.setText(s(run == null ? pv_background_idle : label(run.state)));
        latest.setVisibility(run == null ? View.GONE : View.VISIBLE);
        metrics.setVisibility(run == null ? View.GONE : View.VISIBLE);
        boolean historyOnly = run != null && state.timeline == null;
        strip.view.setVisibility(historyOnly ? View.GONE : View.VISIBLE);
        for (View key : keys) key.setVisibility(historyOnly ? View.GONE : View.VISIBLE);
        strip.display(state.timeline, run);
        if (run == null) return;
        boolean observed = run.lastReceived != null;
        lastDate.setVisibility(observed ? View.VISIBLE : View.GONE);
        lastTime.setVisibility(observed ? View.VISIBLE : View.GONE);
        waiting.setVisibility(observed ? View.GONE : View.VISIBLE);
        if (observed) {
            String caption = s(pv_background_last_received) + " · " + date.format(new Date(run.lastReceived));
            if (!TextUtils.equals(lastDate.getText(), caption)) lastDate.setText(caption);
            String stamp = clock.readingTime(run.lastReceived, true);
            if (!TextUtils.equals(lastTime.getText(), stamp)) {
                SpannableString value = new SpannableString(stamp);
                value.setSpan(new RelativeSizeSpan(.62f), stamp.length() - 4, stamp.length(), 0);
                value.setSpan(new ForegroundColorSpan(layout.u.sub), stamp.length() - 4, stamp.length(), 0);
                lastTime.setText(value);
            }
        }
        lifetime.setVisibility(state.active() ? View.VISIBLE : View.GONE);
        metricValue(accepted, run.accepted);
        metricValue(discarded, run.discarded);
        metricValue(errors, run.errors);
    }
    private void metricValue(TextView field, int count) {
        String value = Integer.toString(count);
        if (!TextUtils.equals(field.getText(), value)) field.setText(value);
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
        layout.surface.toolbarActions.taskAction(toggle, state.active(), pv_open_background, pv_stop_background);
        updateReadout(run);
        heading.setVisibility(run == null ? View.GONE : View.VISIBLE);
        details.setVisibility(run == null ? View.GONE : View.VISIBLE);
        if (run != null) {
            started.value(clock(run.started));
            count.value(Integer.toString(run.total()));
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
                layout.section(previous, s(pv_background_previous), "");
                LinearLayout rows = layout.panel(previous);
                for (int i = 1; i < state.runs.size(); i++) {
                    InspectorBackgroundTask.Run item = state.runs.get(i);
                    InspectorToolLayout.Row row = layout.row(rows, "backgroundRun." + item.id,
                            clock.date(item.started, false) + " " + clock.readingTime(item.started, false),
                            counts(item), 0, () -> tools.openBackgroundHistory(item));
                    row.status(s(label(item.state)));
                    ImageView detail = layout.u.icon(R.drawable.pv_pulse, layout.u.ink);
                    detail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    detail.setContentDescription(s(pv_background_detail) + " · " + clock(item.started));
                    layout.tap(detail, "backgroundPast." + item.id, () -> tools.openBackgroundDetail(item));
                    InspectorActionButton.style(detail, layout.u, false, false, 10, InspectorActionButton.Elevation.EMBEDDED);
                    layout.pad(detail, 14, 14);
                    row.view.addView(detail, layout.lp(48, 48));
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
